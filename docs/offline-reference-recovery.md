# Android offline reference recovery

Build 343 uses a pinned National Cycle Network database and historic county boundaries. The two inputs are distinct from the LAB assets and the journey archive.

Milepost and NCN trial, attainability, ordinary seam and Deal PR checks try the existing Actions cache first. Run `python3 scripts/offline_references.py` from the repository root with Python 3.11+ and curl to reproduce this step. It verifies the two local files or restores them from the [pinned release](https://github.com/adamdbird-gfc/uk-road-tracker/releases/tag/reference-pins-2026-10-27-bootstrap). Keep that release and its ZIP available. No Actions artifact ID or Firebase access is needed.

The **Verify durable Android reference recovery** workflow tests a cold start, SQLite integrity and offline reuse. On main it also seeds a missing shared cache and checks an independent cache restore. Run it manually on main to refill the cache for older cache-only workflows. An existing corrupt cache must be evicted by a maintainer before reseeding the same key.

For a future reference revision, retain the prior release for recovery. Review redistribution rights and provenance before publishing a new versioned ZIP. Update the URL, size and digest in the helper alongside the reviewed manifests. Never relax the digest checks to accommodate mismatched data. Revert the pin change as a unit if validation fails. This workflow does not publish datasets, sign apps or change device data.
