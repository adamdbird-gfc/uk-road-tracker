# Railway journeys in the Map Laboratory

## Evidence audit

The November 23 owner diagnostics ZIP contains 1,714 records, including 203
train journeys. Each train record includes a route geometry. Twenty-six
device captures also include raw samples and capture-route samples with
timestamps and accuracy. The 177 Timeline imports carry the imported
coordinates. There are 24 train records with suggested station evidence and
six with a committed railway mileage receipt. The archive contains no train
record with a saved processing-result path.

Android's railway reassessment matches eligible raw capture fixes against
pinned railway references. The mileage receipt includes the matcher and
catalogue revisions, a path digest, inferred endpoint information and the
effective distance. The digest identifies the inference but cannot
reconstruct its sequence of track edges. The train distance shown in Android
Progress sums effective journey distances, including repeat travel. The
station catalogue supplies station IDs and nearby endpoint suggestions.
A station suggestion carries no visit credit. Existing Achievements have
unique surface-distance goals. This Lab increment does not change Android
Progress or add a railway collection.

The diagnostics writer exports the full saved journey object. Existing ZIPs
therefore supply the available evidence, including historical records without
a receipt. The Lab never invokes Android or a remote matcher. It compares
saved geometry, when present, with the original capture or import and
derives provisional rail coverage strictly from the selected journey's own
evidence.

## Reference and alignment

The Lab uses the existing regional Android reference and the checksum-pinned UK
passenger railway catalogue packaged by Android validation.
The national database pin is recorded in the
[Android validation workflow](../.github/workflows/stage4-7-railway-validation.yml).
The regional gzip and national 1° tiles are generated with
[`build_lab_rail_reference.py`](../scripts/build_lab_rail_reference.py).
The regional input is the checked-in Android asset. For the national input,
extract and decompress `src/main/assets/railway/national.sqlite.gzip` from
workflow artifact `14059854393`. The builder checks both uncompressed
source hashes.

The graph preserves shared OSM nodes, rail tunnels and branch geometry.
The regional source includes National Rail, Underground and light railway
tracks. The UK reference reflects mapped passenger coverage in its pinned
snapshot. The Lab uses immutable versioned assets from its own origin and
holds up to eight decoded national cells in its cache. Where both databases
describe the same track edge, the regional edge is preferred. A junction
between snapshots needs the same OSM node and compatible positions.
The underlying data is © OpenStreetMap contributors, ODbL 1.0.
See [OpenStreetMap copyright](https://www.openstreetmap.org/copyright).

For a sparse Timeline import, the Lab first looks for a connected railway
path that fits the start, finish and intermediate observations in order.
The search uses only that journey's observations and public track. A long
gap can be filled when the route fits the evidence on both sides. Search
limits, implausible timing and missing reference data can prevent a
whole-route fit. The Lab falls back to matching local sections in those
cases, and for other rail evidence.

The Lab looks for plausible competing corridors before awarding coverage.
Both searches reject junction movements that would require the train to
reverse. This filters out false alternatives at shared track nodes.
It shows disputed stretches with purple dashes and leaves them out of the
coverage ledger. The original import stays available in the source view.
Slow movement at suggested captured station endpoints stays separate from
track coverage. Disconnected source components are assessed individually.

The regional reference includes pinned assessment axes. A parallel physical
edge can use the same axis interval where the source proves a full, close,
same-grade, same-corridor correspondence. Other sections keep their
physical track identity. UK-wide correspondence between parallel tracks is
limited by the national catalogue's available data.

## Coverage records and Collections

The selected journey retains the corrected physical route, the reference
revision, its unresolved source sections and supported reference spans.
Each span records the traversed physical track ID, canonical edge and covered
fraction, line reference, source route-relation IDs where present, and
inference classification. National tiles retain OSM track and station IDs.
The regional reference adds its assessed corridor axes and known CRS
attachments. A production collection should use a catalogue crosswalk
before combining station namespaces or comparing different reference revisions.

The shared route-led interval union produces new and repeated coverage from
these rail spans. Reversals within one journey do not earn repeated credit.
The cumulative map draws the physical track selected by the matcher, with
new and repeated colours assigned using its canonical intervals.
Use the union of canonical intervals for unique railway distance. A future
line-completion denominator must come from the same catalogue revision.
Station events carry separate evidence for graph traversal and capture
suggestions of departure, alighting or transfer. Neither proves a visit.
A visit requires evidence that meets the applicable collection's rules.

## Automated reconciliation

Run the private archive using the mode-independent reconciliation pass in
[archive validation](archive-validation.md). For rail, it reports the
source distance classified as supported, unresolved or excluded, with reason
counts and distances. It also reports physical and canonical component
counts and breaks inside source components. Whole-route inferences report
disputed track distance separately from unresolved source distance, since
the source chords and inferred track have different lengths. For surface modes, it reports
held geometry, segments beyond the existing route-led length limits and a
sampled comparison of each source route with displayed geometry. The
mode-specific fingerprints compare source and cumulative geometry, including
access links and holds, against the baseline without disclosing the journey
coordinates. Coverage flags measure discrepancies for investigation and
do not establish that a historical source trace is accurate.

The Lab uses its existing ZIP storage and navigation. Choose **Rail** in the
transport filter and **Aligned rail route** under **Compare other views** to
see an individual inference. **Cumulative map** distinguishes new and repeated
coverage. National tile requests disclose the approximate one-degree
reference cell to the Lab host. Journey records, diagnostics and ZIP files
stay on the device.

## Android readiness

The common interval and provenance contract is available for Android
integration. The native map still needs an adapter and regression replay
against the same rail and surface evidence. Gaps and competing branches
remain visible in the Lab, and the rail engine does not supply production
collection credit. APK readiness requires parity checks for geometry,
stable identities and archive preservation, plus cold/warm timings and
device heap measurements. Surface migration can proceed against its existing
validation gates independently of the rail pilot.
