# Cumulative Map archive validation

The archive audit runs the Lab's existing replay logic in chronological order
against a private diagnostics ZIP and the pinned reference files in the
checkout. It reports measurements and candidate review groups. It has no
network dependency and does not edit the ZIP. Keep the JSON report private
because ZIP ordinals link back to the owner's archive.

```sh
node map-laboratory/tools/archive-audit.cjs /path/to/archive.zip map-laboratory TRUSTED_ORDINALS
```

Replace `TRUSTED_ORDINALS` with space-separated ZIP ordinals already used to
develop or check rules. Omit it to get an unfiltered review queue. To compare
revisions, use the same audit script and archive, passing each checkout's own
`map-laboratory` directory so the replay uses its pinned reference data.

## Coverage reconciliation

Run the same script with `ROADPRINTS_RECONCILE=1` to reconcile all
transport modes supported by the checkout, including rail. This pass
reports per-journey source and display metrics, reasons for holds,
fitness of the reference lookup and geometry fingerprints by mode. It also
reports per-journey elapsed time and section counts, excluded metres by reason,
promotion kinds, and repeat reads of pinned reference files. Keep raw reports
private. Browser route-cache behaviour is checked separately from this Node
replay.
For a baseline/candidate comparison, use the candidate script with each
checkout as the Lab directory. Treat the report as private.

```sh
ROADPRINTS_RECONCILE=1 node map-laboratory/tools/archive-audit.cjs /path/to/archive.zip map-laboratory
```

Surface comparison samples source geometry every 10 m, up to 512 samples
per edge, against the journey's solid and dashed display geometry. A sample
farther than 18 m is flagged, including intentionally corrected or excluded
geometry. Rail adjudication instead uses source sections and explicit
support, unresolved or excluded decisions. A rail break is counted when
supported sections resume after an unresolved or excluded section within
one source component. Component counts remain available for both aligned
and canonical geometry.

## Review signals

| Signal | What is measured |
| --- | --- |
| Detached coverage | New geometry in components separate from the largest selected-journey component, using a 2 m join tolerance. Supported dashed links count towards connectivity. Intentional breaks and connections in earlier history can still trigger this signal. |
| Parallel novelty | New geometry running 3–22 m from approximately parallel earlier geometry in the same travel mode. This can be a different path or carriageway. |
| Potential divided-road crossing | A leg going across distinct parallel ways of the same named main road without a nearby mapped crossing in the available surface references. This cannot establish legal access or detect every wrong crossing. |
| Capture agreement | Retained non-Timeline fixes more than 25 m from selected-journey geometry, for captures with at least ten fixes. GPS drift and missing network data can trigger the signal. |
| Reference support | The presence of nearby pinned references, and separately whether a lookup failed. Having references for part of a journey does not establish coverage along the whole route. |

These are triage signals. Counts measure how many lines require investigation,
not an error rate. A false merge can also hide genuine coverage, so inspect
representative unflagged controls. The review queue excludes geographic groups
containing named regressions, then retains one walking or running candidate per
group per severity and a set of unflagged controls. Groups use the saved start
position rounded to a grid. Check their geographic separation manually before
treating them as a holdout, especially where routes cross a grid boundary.

## Android acceptance

Use the latest verified owner release lineage. Compare the same archive on
the baseline and candidate, and demonstrate that the native Map correctly
renders supported street and pedestrian connections, suppresses duplicate
coverage, and preserves genuinely different paths. Check retained raw and
matched journey bytes, manual corrections and all unchanged map modes. Use the
same inputs for cold and steady-state warm map timing and peak heap comparison.

The Android cumulative Map uses the native road-reference asset and disposable
contributions. The Lab uses additional public road and pedestrian geometry with
tags such as separately mapped pedestrian crossings. Validate equivalent
evidence before transferring rules that rely on those tags. Track confirmed
unresolved gaps separately from missing evidence. Test the exact candidate
source before signing an owner APK, then verify the package ID, increasing
version code and established signer before in-place installation.

## Reference confidence comparison

The **Compare reference confidence** control replays the restored archive at
the same selected journey, transport filter and zoom. Pause stops at the next
journey boundary, and continued navigation reuses the completed prefix.
**Return to LAB r504** replays the protected attribution. The Lab retains one
set of chronological ledgers. The comparison applies to unedited saved walks
and runs without a dedicated station transition. Owner redraws, recorded-only
routes, other surface modes and rail retain r504 handling.

A route section must have all local tiles within its inspection margin
available in at least one versioned pack. This describes the extract and
cannot establish that all real-world paths were mapped. An exact fallback
fraction must match on direction, length and position, be eligible for public
walking, and have genuine neighbouring topology. An incomplete, ineligible
or ambiguous section retains its geometry as provisional display and earns no
verified fractional mileage. The prototype measures traversed uncertainty
and provisional display separately. Provisional display is not a unique
length, including across different representations of the same route.

An unnamed cycleway with an indistinguishable connected road alternative
can lose verified confidence on sparse Timeline evidence. It remains visible
as an ambiguous line. Tagged parking aisles are excluded from public credit
only when the aisle forms a single terminal run of the saved route, a station is mapped
nearby, geometry agrees closely and no competing eligible match is supported. Explicit public foot
access is preserved. The evidence view retains those movements.

### Local replay

Use Node 22+ and paired runs with identical inputs. Keep archive-derived
output private. Set the environment variable ROADPRINTS_JOURNEY_OVERRIDE in
all runs to apply a private exported diagnostics JSON for a newer revision.
Its journey ID and start timestamp must match the archive.

```sh
ROADPRINTS_RECONCILE=1 node map-laboratory/tools/archive-audit.cjs PRIVATE.zip map-laboratory > r504.json
ROADPRINTS_RECONCILE=1 ROADPRINTS_CONFIDENCE=preservation node map-laboratory/tools/archive-audit.cjs PRIVATE.zip map-laboratory > same-pins.json
ROADPRINTS_RECONCILE=1 ROADPRINTS_CONFIDENCE=competing ROADPRINTS_REFERENCE_PACK=/path/to/pack node map-laboratory/tools/archive-audit.cjs PRIVATE.zip map-laboratory > expanded.json
```

Use the preservation mode with the expanded pack to isolate the reference
effect. For the browser, serve the pack locally under
`map-laboratory/reference-network/confidence-v1/` and add
`?referencePack=expanded` to the Lab address. Requests use only public reference
asset paths. The prototype does not fall back to live lookups.

### Rebuild the experimental public pack

Use the two extracts listed in the r9 index with their pinned SHA-256 values.
These commands use two public rectangular areas and the same source snapshots
as r9. The supplement includes access and service tags and mapped station
points from those sources.

```sh
python3 scripts/build_lab_reference_tiles.py confidence-v1 --confidence \
  --region kent.osm.pbf https://download.geofabrik.de/europe/united-kingdom/england/kent-latest.osm.pbf 95f7940ab8a873441fd59e0dbc1b46118ab4c78a6dc683e357b8d6bfac3f8a56 0.36 51.38 0.45999 51.47999 \
  --region london.osm.pbf https://download.geofabrik.de/europe/united-kingdom/england/greater-london-latest.osm.pbf 38ac4610926d465a1cdedf70d7887b2d2f4bbd45d8b2d91a4bfcd4863f45885b -0.18 51.46 -0.08001 51.55999
```

Supplement index SHA-256 is
`d4f3f7eec8af5ed06ed5bdf10488d0a07bdd6c8b33e91b88ddbc92bc537adb2a`.
The isolated pack is supplied separately from the r9 and driving packs.
