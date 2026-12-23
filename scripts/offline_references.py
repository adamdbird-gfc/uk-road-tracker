"""Restore the two offline test inputs from a pinned GitHub release if needed."""
import hashlib
import json
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path

ASSETS = Path("android-prototype/app/src/main/assets")
DATABASE = Path(".cache/ncn/catalogue.db")
COUNTY = ASSETS / "historic-counties/boundaries.bin"
URL = ("https://github.com/adamdbird-gfc/uk-road-tracker/releases/download/"
       "reference-pins-2026-10-27-bootstrap/roadprints-reference-pins-2026-10-27.zip")
BUNDLE = (157393480, "d547847572e574cecd16cdb8e08077bf2e0a1014507c7f876c94c7c88b97853c")


def pins():
    ncn = json.loads((ASSETS / "ncn-national/manifest.json").read_text())
    county = json.loads((COUNTY.parent / "catalogue.json").read_text())
    size = max(c["offset"] + c["length"] for c in county["counties"])
    return {DATABASE: (ncn["database_bytes"], ncn["sha256"]),
            COUNTY: (size, county["data_sha256"])}


def matches(path, pin):
    size, digest = pin
    if path.is_symlink() or not path.is_file() or path.stat().st_size != size:
        return False
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest() == digest


def download(path):
    subprocess.run(["curl", "--fail", "--silent", "--show-error", "--location",
                    "--proto", "=https", "--proto-redir", "=https", "--retry", "2",
                    "--connect-timeout", "15", "--max-time", "180",
                    "--max-filesize", str(BUNDLE[0]), "--output", str(path), URL],
                   check=True)


def restore(targets, fetch=download):
    if all(matches(path, pin) for path, pin in targets.items()):
        print("Verified both local references without downloading")
        return
    # Stage on the workspace filesystem. Never extract arbitrary archive paths.
    with tempfile.TemporaryDirectory(dir=".") as work:
        bundle = Path(work) / "bundle.zip"
        fetch(bundle)
        if not matches(bundle, BUNDLE):
            raise ValueError("Unrecognised reference ZIP size or digest")
        with zipfile.ZipFile(bundle) as archive:
            for path, pin in targets.items():
                if archive.namelist().count(path.name) != 1:
                    raise ValueError(f"Missing or duplicate {path.name}")
                member = archive.getinfo(path.name)
                if member.file_size != pin[0]:
                    raise ValueError(f"Wrong length for {path.name}")
                staged = Path(work) / path.name
                with archive.open(member) as src, staged.open("wb") as dst:
                    shutil.copyfileobj(src, dst)
                if not matches(staged, pin):
                    raise ValueError(f"Wrong digest for {path.name}")
        # Neither file is installed until both have passed verification.
        for path in targets:
            path.parent.mkdir(parents=True, exist_ok=True)
            (Path(work) / path.name).replace(path)
    print("Restored and verified both references from the pinned GitHub release")


if __name__ == "__main__":
    restore(pins())
