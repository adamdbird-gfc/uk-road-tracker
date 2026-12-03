# Logical corridor comparison

LAB r504 remains the protected default. The prototype runs the reviewed
reference confidence and preservation routines from PR #506, then
consolidates its output in a separate ledger. Recorded geometry, owner
corrections, station holds, driving mileage and rail accounting stay on
their original paths.

A checked-in builder emits a public-only, reproducible catalogue from the
pinned PR #506 Kent and London pack. It identifies named, ground-level,
non-branching roads through shared OSM nodes. The lowest ordered node pair
anchors the identity within the catalogue. A carriageway or path being close
to an established axis is insufficient. A pavement must have a mapped
sidewalk designation or linked street frontage, sustained longitudinal
alignment and a single supported street association. Forks, competing
streets, grade changes, private access and independent path portions retain
their separate geometry. Partly overlapping paths move only over supported
fractions. A short untyped geometry fragment can settle only if it agrees
closely with a certified public pavement and does not have a missing or
ineligible reference signal.

The ledger unions fractions on representative physical segments of each
logical corridor. It tracks mode and direction separately from combined unique
length. It accumulates only catalogue-covered axes. Outside those axes the
existing coverage, rail and road mileages retain their original semantics.
Equivalent, independently established carriageways or tracks could use the
same fraction union. This version deliberately applies the catalogue to
walking and running pavement/road equivalence.

## Run the isolated browser comparison

Install the files from the public asset bundle under
`map-laboratory/reference-network/`. Serve the Lab over HTTP and open
`/map-laboratory/?referencePack=expanded`. Import the private diagnostics ZIP
in the browser and use **Compare other views** to switch among LAB r504,
reference confidence and logical corridors. Switching regenerates the
chronological prefix at the same checkpoint and zoom. Pause stops at
a journey boundary. Uncertainty is visible by default and can be hidden
without changing accounted coverage. Select a visible logical corridor to
highlight all its represented segments.

The only new runtime reference download is a versioned gzip catalogue,
loaded on first use. The decoder admits at most 4,000 groups and 65,000
aliases. The chronological replay ledger is reset on mode, archive or
recovered reference changes while the public catalogue can stay in memory.
Future catalogue revisions must change the versioned asset and rebuild
attribution from unchanged journey evidence. Existing identifiers have no
cross-release persistence contract.

## Reproduce

Build the alias asset from the public `confidence-v1` pack documented in
draft PR #506. The builder also reads the included manifest to bind the
output to the pinned public tile bytes.

```sh
node map-laboratory/tools/build-logical-corridors.cjs \
  /path/to/confidence-v1 /path/to/logical-corridors-v1.json
gzip -n -9 -c /path/to/logical-corridors-v1.json > /path/to/logical-corridors-v1.json.gz
```

Use local matched replays with the same ZIP, optional newer-journey override,
and reference data. Omit the corridor option to replay the reviewed
reference-confidence layer. Omit both the confidence and supplement options
for the protected baseline.

```sh
ROADPRINTS_RECONCILE=1 ROADPRINTS_CONFIDENCE=competing \
  ROADPRINTS_REFERENCE_PACK=/path/to/confidence-v1 \
  ROADPRINTS_CORRIDOR_CATALOGUE=/path/to/logical-corridors-v1.json.gz \
  node map-laboratory/tools/archive-audit.cjs PRIVATE.zip map-laboratory
```

Keep the audit output private. It includes archive provenance and can be
generated locally without live map lookups. For browser timing, measure
fresh reference loading separately from navigating an already-built prefix.
