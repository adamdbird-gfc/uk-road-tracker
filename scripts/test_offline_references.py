import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

from scripts import offline_references as refs


def pin(data):
    return len(data), hashlib.sha256(data).hexdigest()


class ReferenceRecovery(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.db = Path(tmp.name) / "catalogue.db"
        self.county = self.db.with_name("boundaries.bin")
        self.targets = {self.db: pin(b"database"), self.county: pin(b"county")}

    def recover(self, county=b"county", corrupt=False):
        bundle = self.db.with_suffix(".zip")
        with zipfile.ZipFile(bundle, "w") as archive:
            archive.writestr(self.db.name, b"database")
            if county is not None:
                archive.writestr(self.county.name, county)
        data = bundle.read_bytes()
        with patch.object(refs, "BUNDLE", pin(data)):
            refs.restore(self.targets, lambda dest: dest.write_bytes(
                b"!" + data[1:] if corrupt else data))

    def test_cold_partial_corrupt_and_warm(self):
        self.recover()
        self.county.unlink()
        self.recover()
        self.db.write_bytes(b"xxxxxxxx")
        self.recover()
        refs.restore(self.targets, lambda _: self.fail("Cache hit used network"))

    def test_bad_zip_or_second_member_never_installs_first(self):
        self.db.write_bytes(b"old")
        for kwargs in (dict(corrupt=True), dict(county=None),
                       dict(county=b"wrong!"), dict(county=b"short")):
            with self.subTest(kwargs=kwargs), self.assertRaises(ValueError):
                self.recover(**kwargs)
            self.assertEqual(self.db.read_bytes(), b"old")
            self.assertFalse(self.county.exists())
