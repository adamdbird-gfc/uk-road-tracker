# Roadprints development handover

## 23 December 2026

Start from the latest validated main. At the housekeeping review, main was `ed3000857ec280aaa069c7ca56eaf5e77afc0cb5`. Android **0.25.297 (343)** matches the signed release source tree `ed5111db077d20f992d0c90335d82ead10317ba8` through #521. The owner validated the service station display. The installed version, live backend revision and active Firebase data versions were not remeasured in this repository-only exercise.

- Follow [governance](DEVELOPMENT_GOVERNANCE.md) and the [workflow and retention register](repository-retention.md). Preserve separate approvals for release, tester distribution, production changes and visibility.
- #522 retired the hosted LAB. Keep r511 sources, the regression workflow, reference pins and all recovery assets. Keep Pages available pending #125.
- #523 verified [offline reference recovery](offline-reference-recovery.md) on main. Preserve the October release ZIP. The temporary artifact may expire.
- #511 remains on hold for independent review and national recovery acceptance. No database change or production deployment is authorised by this handover.
- Use [#512](https://github.com/adamdbird-gfc/uk-road-tracker/issues/512) for triage. Priorities include stability and capture (#300, #256, #255), geographic accuracy (#513–519) and device acceptance (#294). A successful CI run does not establish field acceptance.

## Historical entries

The original dated instructions below are evidence of earlier work. Their proposed branches, deployment plans and review states are historical.

## Millennium Mileposts Stage 10 — 6 November 2026

PR [#297](https://github.com/adamdbird-gfc/uk-road-tracker/pull/297) is validated and unmerged for owner review. Stage 9 #296 merged, with deployment suppressed, at `14d3042d25af7cc91dac9ea62d83015c8ed99358`, which remains main. Tested Stage 10 code/data is `c5fc85de73302555070ccf8b383db1b3d27d2bb4`; final handover changes Markdown only. [Complete delivery and Stage 11 handover](millennium-mileposts/stage-10-production.md).

The owner-approved OSM source policy replaces Stage 9's blanket independent-survey/date gate: revision 3 approves 887 posts, holds two explicit location anomalies, rejects none; all approved posts have supported explicit OSM design tags. Six movement/location-correction records restrict historical matching to the source snapshot; other records use the documented stable-source retrospective assumption. Do not restore the earlier blanket hold. Original candidate/source receipts remain unchanged.

The branch enables the pinned normal production path, integrates 23 original line vectors and the seven-stage native animated cipher, and preserves anonymous question-mark cards and acceptance-package isolation. 326 Android JVM/acceptance tests, compilation/lint, memory, capture and isolation guards pass; CI Python 35 and local Python 36 pass. No APK, live deployment/publication or physical-device acceptance. Stage 11 owns authorised integration, actual installed/catalogue provenance, Pixel/Samsung acceptance and one installable signed private APK. #283/#286 remain deferred; #294 device gaps remain open. Resume from PR #297's latest head; preserve its implementation and final validation receipts.

## Exact NCN artifact recovery — 4 November 2026

The previous quota/entrypoint checkpoints below are historical. PR #270 is merged
at `b103af36fb165dac1820915138f619d522042b2a`; publication run 41890999302
failed safely on exact candidate pins. PR #271 recovers the original exact archive
using the pinned original writer and reuses it without publication-time regeneration.
See [artifact cause, original pins, provenance and bounded recovery](ncn-artifact-recovery-20261104.md).
Use the latest issue #194 publication receipt for final live state. Never reuse the
consumed original authorisation or rerun a failed publication.

## Quota preflight follow-up — 4 November 2026

Run 41864030136 has **failed**, superseding the queued checkpoint below. Hosting
access was verified but the first Cloud Monitoring quota request returned 403;
0 catalogue bytes downloaded, no Hosting writes. HTTP 403 alone is not evidence
of exhausted bandwidth. See [bounded diagnosis, correction and execution rules](ncn-quota-preflight-20261104.md)
and the implementing PR/issue #194 discussion for the final authenticated result.
The read-only quota diagnostic uses the existing identity and publication lock;
it cannot publish. Unavailable quota must continue to block revision 4. Do not
repeat the failed publication until that exact blocker is resolved. No Android,
backend, geometry or automatic user-completion changes are part of this follow-up.

## Firebase publication recovery — 4 November 2026

The historical NCN workflow is recovered and merged in [#267](https://github.com/adamdbird-gfc/uk-road-tracker/pull/267), implementation main `e51a95660b8f29cc368ae7d237f488fd3e8927cb`. It reuses the existing Hosting identity, secret, site and publication lock. The earlier missing-workflow blocker is superseded. [Main request run 41864030136](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/41864030136) is queued at this checkpoint; current credentials/quota and publication remain unverified. No Firebase payload transfer or Hosting write occurred in this recovery session. Monitor that existing run; do not start a duplicate. Its offline tests and quota/access checks must pass before any catalogue transfer. See [recovery details](ncn-publication-path-recovery-20261104.md) and [completion receipt](data-trials/ncn-publication-path-recovery-20261104.json).

## Latest NCN publication checkpoint — 4 November 2026

The combined ordinary-seam + Deal candidate was reproduced from checksum-verified
live revision 1 and packaged as proposed revision 4. Exact prior canonical and
SQLite hashes match; capacity is +46.396 km / 92.6082% assessability. **Not published**:
the current execution environment has no Hosting credentials and no current NCN
workflow invokes the existing publisher. The next task is a bounded credentialed
publication entrypoint, preview/live verification and retained rollback receipt.
See [readiness decision, exact manifests and reproduction](ncn-publication-readiness-20261104.md).
Owner-authorised parallel-way corridor equivalence is separately preserved in
[#265](https://github.com/adamdbird-gfc/uk-road-tracker/issues/265); not implemented.
Android 269 needs no demonstrated NCN compatibility correction or new APK.

## Current development baseline — 4 November 2026

Use latest validated main with integrated #262 on-foot continuity, #263 Android
0.25.223 (269) release, and #254 reviewed Deal correspondence. See the
[controlled integration, release receipt, acceptance and precise next NCN task](controlled-integration-20261104.md).
Source integration, signed owner APK, reference publication and physical acceptance
remain separate states. The Deal/seam corrections are offline candidates; no new
NCN catalogue or user credit has been published. Do not restart settled capture or
projection investigations. Follow the current record above older delivery states.

## Prior development instructions — 29 October 2026

The authoritative source integration baseline is the **latest validated main**.
The completed reconciliation commit is
`d62b9e40c6095f93c82efe95e1686d0a0f73d01e` (#236), preserved as provenance;
new approved development continues from current main rather than obsolete stacks.
Create short-lived feature/fix branches directly from main and target main with
PRs unless an explicitly approved exception applies. Avoid stacked PRs; document
any necessary dependencies, integration order and plan to return to main.
Follow the [approved development governance](DEVELOPMENT_GOVERNANCE.md) and
[coding-agent instructions](../AGENTS.md), including regression validation and
owner approval before merging. Verify actual installed APK, live backend and
active Firebase reference-data versions for relevant work; none is inferred from
source integration. APK packaging, backend deployment, Firebase publication and
real-device acceptance each retain their separate controls.

Android **0.25.220 (266)** is integrated through #233 (`51d693f2`); #234's
four router regressions are merged at `89ae65dc` with deployment skipped.
NCN maintenance tools, fixtures, regression tests and provenance are integrated
through #235 at `8c1e50ca` (333 tests passed, no catalogue/runtime changes).
#236 completes the permanent record; resume normal feature work from current main.
The Android subtree is byte-identical to packaged `67e74e7d`, and main's later
backend/Dover corrections are preserved. The fresh #234 gate passed 810 Android
and 130 backend/PostgreSQL tests with zero failures/errors/skips. Start from
current main for new work; do not restart the old stacked-branch integration.
See [permanent baseline, complete tree comparison and validation record](android-025220-integrated-baseline.md).
The corrective-slice records below retain their original deployment/acceptance
history. No new APK or backend/Firebase release accompanied this reconciliation.

## Historical technical handover records

All sections below describe earlier development and delivery states at their
recorded dates. Labels such as “current”, pending merge/deployment statements and
historical branch recommendations apply to those earlier slices, not today's
starting instructions. Preserve their technical evidence and acceptance limits;
use the current development instructions above for new work.

## Current corrective slice — pedestrian workload correction

Additional acceptance: normal walking journeys must match within existing20s
reference /48srequest budgets. The reported188-saved /133-submitted fixture
exhausted reference matching at97sampled fixes, then fallback returned503.
Its reconstructed9515-byte request agrees with the failed log. Selection6/7
search work is identical; the larger trace had inadequate CPU headroom.
Exact state-dominance bounds, per-pair score reuse and tighter spatial queries
reduce work while preserving selection7 geometry/evidence. Private failed-trip
replay remains320coordinates/2103.9m; original Charing Cross remains262/1860.0m
and passes all5region gates. No deadline/limit increases or APK changes.
See [workload correction and acceptance](pedestrian-workload-correction.md).
Backend-only PR228 is deployed as **3c95e253586301aa28287795858d77d0b765d345**, Render **dep-dbh2ll95efls73ankppg** live **17:04:36 UTC** on28October. CI40731670205 passed all118backend/PostgreSQL tests with zero skips. Three live133-point requests completed HTTP200 in15.248/13.988/14.137s reference work, zero router calls, identical320-coordinate/2103.9m geometry and evidence. Live original117-point Charing Cross completed in12.224s, preserving exactly262coordinates/1860.0m and all5region checks. Selection policy7 remains; pedestrian_search_version2 identifies the optimised execution. Worst observed reference headroom4.75s under unchanged20sdeadline. Controlled8×clock replay fails before and passes after;40seeded urban cases preserve candidates, optimal cost and route. Normal walking completion within existing work limits is now an explicit acceptance criterion. No APK required.

## Previous corrective slice — selection7 continuity correction

Backend-only PR227 corrects accuracy-centre attraction and per-transition travel
discounts in the existing global pedestrian selector. The original private
fixture reproduces live selection6 exactly; proposed selection7 is 1860.0m,
262coordinates, zero immediate reversals/revisited vertices. Local median
three-run matching 2.780→2.839s; candidate/search work and deadlines unchanged.
Eight new movement/evidence tests include genuine returns and NCN spur exclusion.
Android220 already sends retained accuracy and can explicitly rematch existing
journeys; no APK is needed. See [policy and regression details](pedestrian-continuity-selection7.md).
PR227 squash commit **7033c05bb5f1abe34a7bcb96e7c33a51a3ba6924** is live in Render **dep-dbh1on942hec739hlb9g**, finished **16:02:58 UTC** on28October. CI40721549322 passed all114backend/PostgreSQL tests with zero skips, including driving/cycling and walkingNCN evidence. Two production replays returned selection7 and identical1860.0m/262-coordinate geometry and evidence, equal to the offline regression. All261returned edges lie on their cited source segments;5private defect-region checks pass. Reported matcher work17.090s and17.362s versus same-session selection6 16.398s; candidate/search counts unchanged. No timeout increases. Fixed-bound full/region plots and detailed candidate evidence were delivered privately. Small real network connectors and an uncertain29.4m endpoint offset remain; exact pavement and phone-side appearance are not claimed verified. Android220 explicit Rematch is supported; no APK was built.

## Previous corrective slice — selection6 live and private Android220 delivered

Backend-only [PR226](https://github.com/adamdbird-gfc/uk-road-tracker/pull/226) merged as **d7f07060ebf15cee1d32fd3f948248d59f454cb2**; Render **dep-dbgun1ivcj2c73dslg60** is live. Actual live117-position replay with retained accuracy:279coordinates/1986.7m/6immediate reversals versus409/2486.5m/22 before. Confirmation returned identical geometry/evidence. Three original22 flagged terminal edges remain retraced. Larger detours reduced; six small returns, Strand/Charing hooks and indoor endpoint remain uncertain. Full visual/device acceptance is not claimed. CPU matcher16.766–17.003s versus7.868s before, reflecting broader evidence-supported search.

Private **0.25.220 (266)** built once from **67e74e7d9e9873552ae98b23397cd9e265fc3517**, [PR225](https://github.com/adamdbird-gfc/uk-road-tracker/pull/225) targeting the existing Android branch. [Packaging40690390058](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/40690390058): **810tests/109suites,0failures/errors/skips**, lint0errors, pinned references/national NCN/signing passed. APK36,623,557bytes, SHA256`5eb4485327a9646bc95d4f57e3959a9acc944e8feb14b3fe9605e1aa359ae265`, same established signing certificate. No Firebase distribution. Backend106/PostgreSQL tests and driving recovery passed. Android code preserves navigation/ref caching work; no Android work merged into main.

Identity cache test:25,000coordinates/30frames/0structural hash calls;43.714ms aggregate warm Robolectric frames. This removes the reported nested-JSON-hash mechanism, without claiming a Pixel stall measurement. Existing navigation/NCN fixtures passed. Exact production selectors on actual persisted/reopened live responses choose returned coordinates; raw333/saved148 preserved. Details use matched geometry minus removals; editor full matched edges permits restoration. Exact-edge correction reconciliation preserves manual changes; incompatible rematches retain old complete evidence and show explicit review status. Existing journeys rematch without recapture;220 is needed for accuracy forwarding and Android cache fix.

See [full corrective findings and limits](pedestrian-visual-correction.md). Private equivalent-zoom visuals,22flag audit, actual coordinate/timing evidence and APK are delivered to owner. Older pending statements below are historical and superseded by this section.

## Pedestrian backend — deployed and verified 28 October 2026

Backend-only PR224 merged to main as **610a8011a26e8c13077660b02bc98408156de435**; Render **dep-dbgtg329lscs7393fiv0** is live. HTTP200 health/database ready; /match-walking returns **pedestrian_selection_version=5**, compatible matcher family v4. All100 backend/PostgreSQL tests and driving recovery passed. No Android development merge, migration, APK build or NCN reference change.

Actual identical117-point Charing Cross live replay:416→409 coordinates;2422.7→2486.5 m; immediate reversals23→22; repeated exact-edge distance225.37→219.80 m. Both post-deploy responses match the tested revision exactly. Live matcher work11.285→8.090 s (confirmation8.179 s); these are development replay measurements, not phone timings. **Visual improvement remains modest; remaining hooks/retraces are not claimed fixed.**

Installed private Android **0.25.219 (265)** can explicitly rematch saved journeys and display the new GeoJSON without another release. Reopening alone does not refresh old matches; Debug Journey should show pedestrian_selection_version5 after rematching. Android code remains on PR223's separate development lineage; main's older Android source was intentionally not merged. See [live deployment, geometry comparison and remaining limits](pedestrian-backend-deployment.md).

## Current Android and backend entrypoint — 25 October 2026

Latest private Android: **0.25.218 (264), PR #221**. Continue from
`fix/navigation-progress-responsiveness`, stacked on delivered #220/#219/#218.
Main's older Android application is not the latest private APK.
See the [current Android handover](https://github.com/adamdbird-gfc/uk-road-tracker/blob/fix/navigation-progress-responsiveness/docs/development-handover.md)
and [navigation performance evidence and limits](https://github.com/adamdbird-gfc/uk-road-tracker/blob/fix/navigation-progress-responsiveness/docs/navigation-progress-performance.md).

Journeys publishes 12 reliable recent-saved summaries before full chronological
preparation, retains unchanged cards and separates summary work. Progress uses
per-source compact contributions, paged lists and lazy county towns. Focused
maps reuse prepared Progress geometry before contributors. Main-map immutable
paths are worker-prepared, reused, bounded and culled. Hidden NCN drawing is
not blamed for the supplied road-drawing slow frame. Necessary assessments,
historical evidence, coverage and notification lifecycle fixes are preserved.

Exact signed source `60fe5e5408b4ca03f04dff03e9926d9ea225bd71`.
[Private packaging 40209370261](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/40209370261),
[APK artifact 12604584815](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/40209370261/artifacts/12604584815),
[reports 12604879417](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/40209370261/artifacts/12604879417).
**797 tests / 106 suites, zero failures/errors/skips**; lint, pinned references,
established signing certificate and independent checks 40209376378 passed.
Downloaded XML and ZIP/APK hashes verified. APK 36,606,773 bytes, SHA-256
`a514e61d1a7fb6bcec3eedcfc44b237fd452c3b5a9ec6b96e5ac2ae89ffd8863`.

1,577-journey simulated display workload: 40→12 journey cards bind/draw
235.94→69.23 ms; full→30 road rows 1,649.00→20.40 ms; focused full ready
1,168.48 ms versus prepared geometry first draw 7.49 ms. 3,565-section road
projection/draw 1,621.50→135.30 ms first /112.56 ms warm, zero UI Path builds.
One source update rebuilds one compact contribution and reuses 1,576.
These are Robolectric workload comparisons, not physical phone before/after
timings. Actual cold/warm/back navigation-to-draw diagnostics support natural
future use. See linked report for scope and limits. Install over 217 without
clearing data. No Firebase distribution, cache purge, historical rewrite or
backend change. Later documentation-only commits leave this binary unchanged.

**Production walking backend deployed and verified:** #217 merged as
`7dd2c58c628ec819ace2b645d18aa296ddb238b4`, Render deploy
`dep-dbegppdg1s2s739dhv30`, uk-road-tracker-api in the owner-selected workspace.
Health confirms walking_work_version=2/database ready. Live public UK traces
matched 6/6 and 8/8 points; overseas upstream fallback retained genuine 3/4-point
partial geometry, with runtime counters corroborating the work. Original logs
prove the 55-second application deadline, not the exact upstream cause.
See [backend delivery details](walking-backend-completion.md). Later metadata-only
commits are intentionally not redeployed; the above is the exact live code.

## Latest delivery — Urgent Beta 1 corrective release (#201)

**Released 0.25.206 (252)** on 19 October 2026. [Install corrective 206](https://appdistribution.firebase.google.com/testerapps/1:138967660563:android:d6ff13ee7ab7b7353ba7e6/releases/0hi0t0j0s2d18). PR [#205](https://github.com/adamdbird-gfc/uk-road-tracker/pull/205), based directly on 205's application/release ancestry `04c4287a8a20b1cb9a40ce2993bd7e4a15df4fb9`. **205 failed real-device acceptance** (repeated initial-map timeout, incorrect chart track, B2008 UK-wide view); its prior automated green result did not prove those behaviours. This corrective slice supersedes the broader refinement brief. No NCN or unrelated UI development.

### Exact defects and minimal corrections

- **Initial-map timeout/recovery:** `8bc3d2b207fbf761fbf0b87cac57b963698c4202` added a hard 30-second budget over the whole cold load. Existing optional map-cache JSON serialization/fsync also occurred before geometry publication. A valid rebuild could therefore be cancelled before it became usable, and Retry restarted the same work. Preparation now has a **120-second bounded budget**; usable geometry is published before optional cache work, which runs on the existing background screen queue. Successful publication no longer cancels/interrupts its worker. Retry and failure-Reset force fresh preparation and bypass derived caches; malformed cache data falls back to archive preparation. Existing selected-filter persistence, retained geometry/Cancel/Reset and generation protection remain.
- **Contradictory Ready footer:** the bottom control reflected matching activity independently of the map. A map-local status override now displays **Loading map / Map needs retry / Map ready** from the actual map transition. Active matching detail remains available; other screens retain their previous matching status behaviour.
- **Progress charts:** `086435977337dfd77b3777be484aa37645ebd355` introduced a themed Android ProgressBar for focused cards, and 205 merely tinted its background white. That did not reproduce the Progress screen's actual white weighted track. Both screens now share **RoadCompletionBar**, extracted from the existing Progress implementation: opaque rounded white track, **#005EB8 motorway blue / #25834A A-road green**, same percentage weights. Percentages and travelled/reference distance calculations are untouched; map red/blue/green strokes are untouched.
- **Camera fit:** the older `5a2c43651` setRouteData path marked fitting pending without applying a fit if layout had already happened. The asynchronous focused-road UI exposed that path for B/local sections. Focused screens now explicitly fit **covered plus remaining geometry** once per geometry publication, immediately or at the first valid layout. B/local roads supply recorded sections only. Finite short/single-point results receive useful bounded zoom; malformed/empty bounds do not replace a valid camera. Secondary journey metadata and later redraw/layout do not repeatedly overwrite manual zoom.

The exact original phone runtime/stack was not available. The 30-second cancellation boundary and late-geometry fit defect are deterministically reproduced in regressions; the cold-load runtime on the full device archive still needs acceptance timing.

### Provenance and checks

Production implementation `a63263c311f5202f8c975afcf6221c5b2f2e29fc`; exact final tested/packaged source **`452258f655e23a1cdd3dcddebcd037b0cdb5ac28`** (adds retained evidence to trigger the actual lazily loaded A12 reference in its test). PR #205 merged as `44781c8902e44c413c4a47559477dababe698dee`; immutable release request `1a4d5bcc5edc8c2078df8d8803148dd5eb25126b` pins that exact source. One signed APK request/build; the merge commit skips redundant push checks after successful PR checks..

[Android checks 39306947451](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39306947451) passed unit tests/lint. [Signed packaging/Firebase 39307530852](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39307530852) passed **656 tests; zero failures/errors/skips**, lint and stable-key APK signature verification, then uploaded and distributed Firebase release **`0hi0t0j0s2d18`** successfully to existing testers. [APK artifact](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39307530852/artifacts/12213684912); [verification reports](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39307530852/artifacts/12215275175)..

Ten new focused regressions: valid cold All loading beyond the old cutoff; footer/error/retry consistency; failure-Reset clearing filters; publication while optional cache work is blocked; forced warm Retry even when the displayed revision matches; **native rendered white/blue/green pixels**; late B2008-style geometry; local geometry before layout; short/single/malformed geometry; actual bundled **M20/A12** complete reference fitting. Existing main-map cold/warm/filter/reset/retry/cancel/tab/restart, data-preservation, road/achievement/collection/capture tests remain. Old tint-only assertions now check the shared component and unchanged numerical progress.

### Device acceptance and limits

Install over 205 without clearing data. Verify cold All map loading (allow a large cold rebuild to finish), warm return/restart, foot/date/combined filters, no-result filters, Reset, Retry after error and tab switching. The footer must follow the same map state. Record RoadprintsTiming queue/prepare/render/outcome durations; cache serialization no longer gates readiness. Check **M20 and A12** chart track/colours/values and full-route initial fit; **B2008 and one local road** recorded-section fit, zoom/pan, journey navigation and manual camera retention while metadata arrives. Check the prepared-map welcome overlay still dismisses without reload.

**Ready for real-device acceptance, not yet device-accepted.** There is no attached phone/emulator; native JVM rendering and actual bundled-reference tests do not prove Android 16/17 behaviour on the original archive. A truly stalled or exceptionally slow request still errors after 120 seconds with recovery controls; uninterruptible work cannot be forcibly terminated. Existing B/local full-road metrics and section-tap limitations and the documented legacy settlement-return recomputation limitation are unchanged. No journey archive, tracking state, matching/rematching, collection, achievement or permanent coverage data is migrated/deleted. A1 and A1(M) remain separate.

NCN remains paused. After this APK passes acceptance, use this released application lineage and the existing #79/#190–#194/PR #172 and catalogue-data handover below; no NCN audit, implementation or publication occurred here.


## Previous delivery — 205 failed device acceptance (#201)

**Released 0.25.205 (251)** on 19 October 2026. [Install 205](https://appdistribution.firebase.google.com/testerapps/1:138967660563:android:d6ff13ee7ab7b7353ba7e6/releases/0gmijfgpa0mgo). Based directly on the delivered 0.25.204 app/release ancestry (`f17f2f171b584931e56e5c4a0208b839f15561af`); PR [#204](https://github.com/adamdbird-gfc/uk-road-tracker/pull/204). No NCN implementation, unrelated PR merge, tracking/matching/rematching change, collection change, coverage-calculator change or data migration.

### Filter failure mechanism and repairs

The old in-session refresh submitted map preparation to the unbounded serial archive screen worker used by history, recap and Progress. Applying filters invalidated ready state and hid every recovery control, without cancellation or a finite deadline. Revision observation could supersede pending scans while those scans continued in the queue. Startup restoration used the same date/mode predicates but began with a new queue. The blocked-history regression reproduces this queue-starvation mechanism; the precise backlog and timing on the user's phone remain device evidence to collect, rather than a remotely observed thread trace.

- Main-map preparation now uses one separate cancellable serial worker, preserving the streamed evidence projection and existing geometry budgets/calculators. A pending request is not superseded by background revision observation. Filter changes cancel the old request; generation checks reject stale results. The captured request revision is published, allowing a later relevant-data refresh instead of marking stale results current.
- The last rendered map and camera remain visible and pannable while filtering. Filter-dependent road-summary taps wait for committed results. Normal filter/legend controls stay hidden until ready; a separate **Cancel/Reset** row remains available during an update. Cancel restores the last successfully displayed filter selection and its saved preferences; Reset can immediately reuse the already displayed All view.
- A **30-second deadline** resolves slow/blocked loads to an explicit error with **Retry/Reset**, including initial restored-filter loading. Failure retains the requested selection for Retry and suppresses the automatic observer retry loop. Rendering exceptions use the same recovery path. Pause/resume retains the request; destruction cancels it.
- Retained-map identity includes the filter selection as well as journey/day revision. Queue, preparation, rendering and total success/cancel/failure times are logged under `RoadprintsTiming`, with filter choices but no coordinates. No date-window/mode matching rule or permanent progress value changed.

### Focused UI and preserved welcome overlay

- Motorway/A-road completion cards use a **white untravelled graph track**, blue/green completion, prominent percentage and travelled/total distances. Map strokes remain blue/red and green/red. A1 and A1(M) remain independently attributed and measured.
- Edge-to-edge safe-area handling replaces double top insets; header width and balanced padding keep Close at the content edge. Existing spinners, skeletons, zoom, fit, cancellation/deadline and progressive geometry remain. The counted contributing-journeys action is prominent and retains shared Journey card formatting/navigation/pagination.
- B/local screens omit unsupported statistics cards and show **Recorded sections** with the map, zoom and counted whole-road journey action. **B/local section tapping is deferred and disabled in this release**: instructions/accessibility no longer promise it. Motorway/A-road section selection remains.
- The existing eligible Welcome back overlay, counts/status/actions and prepared-map dismissal remain. During a background refresh it still blocks map touches and hides map controls/recovery controls beneath it; dismissal exposes the current recovery row without reloading geometry.

### Exact provenance and validation

Implementation `8bc3d2b207fbf761fbf0b87cac57b963698c4202`; overlay/evidence refinement `ca3600775fa8c2b0d39cf26543b865b57ed82536`; exact final tested/packaged source **`e85a74ec9c9e6221223986d0a9ae3465a0de4a1c`**. PR #204 merged as `d9a3473175735c1440a037bdeac8335903100ca0`; one immutable pinned release request `a41d253a119c23ec5ccf71d167cf9749dacd142c`. The merge commit skips a redundant push check after successful exact-source PR checks; packaging repeats the required checks before assembly/distribution..

[Android checks 39301868730](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39301868730) passed unit tests and lint. [Signed packaging/Firebase 39302469538](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39302469538) passed **646 tests; zero failures/errors/skips**, lint and stable-key APK signature verification, then uploaded release **`0gmijfgpa0mgo`** and distributed it to existing testers. [Signed APK artifact](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39302469538/artifacts/12211894019); [verification reports](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39302469538/artifacts/12212318780). Only one APK request/build was made..

Sixteen targeted regressions added: eleven filter lifecycle/recovery/summary-gating tests; repeated real route assembly for foot/date/combined/empty/All with unchanged saved-journey evidence; white-track/unchanged-values, A-road colour/selection and B/local map/action tests; and welcome-overlay touch/recovery gating while updating. Existing actual M2 geometry, A1/A1(M) identity, archive projection, navigation, achievement, collection and capture tests remain in the complete suite. One obsolete loading-copy assertion now checks the displayed recovery guidance.

### Device acceptance and limits

Beta 1 is **ready for device acceptance**, not claimed accepted from JVM tests. Install over 204 without clearing data. Verify On foot, Last 7 days, combined On foot + Last 7 days, no results, repeated Reset/Apply, Cancel, tab switches/return, saved-filter restart and failure/timeout Retry/Reset. Capture `RoadprintsTiming` queue/prepare/render/total lines on Pixel and Samsung, especially the original archive. Check M2/A-road card legibility/gestures/section journeys, B/local recorded maps/count/actions, saved-journey navigation, Welcome back dismissal, safe areas/small screens and retained scroll/camera; smoke-test capture, rematching, achievements and collections on the upgrade.

No connected device/emulator was available for this task. For performance comparison, use queue/prepare/total times for uncached filter loads and render/revisit logs for retained views; the cache-hit path has no preparation stage. B/local full reference distances/completion and section tapping remain unavailable. Existing two-road derived cache limits/local-boundary five-minute TTL and Android process-reclamation limits remain. The UI deadline bounds user waiting but cannot forcibly terminate an uninterruptible underlying operation; stale publication is blocked and recovery stays available. This does not erase or rematch any journey.

Code-review follow-up outside the focused road-detail path: a legacy settlement-overview child may recompute on return when the saved main-map selection is non-All, because its retained-selection field is not published by the separate settlement renderer. No journey/coverage loss is involved; verify and align that identity in a later small state-preservation follow-up. Main Map tab retention and the focused RoadDetail cache are covered here.

### NCN resumption handover — implementation remains paused

After this APK passes device acceptance, start app integration from this released source and the latest `fix/onboarding-start-tracking` descendant, preserving the filter recovery and shared UI. Read epic **#79**, implementation/geometry issues **#190–#194** and the existing catalogue/data PRs **#175–#187**; reuse their existing work instead of regenerating/auditing it in this slice. Reconcile the deferred **#172** trial adapter against already-integrated road-detail code; do not blindly restore its older #171 UI base. Next NCN work is the national open-way/source-provenance adapter, shared-way union, alternatives and mode filters described in those issues. Confirm current NCN issue/PR state at that future session; this release has not approved or published NCN data.


## Previous delivery — Beta 1 UI refinement (#201)

**Released 0.25.204 (250)** on 19 October 2026. [Install the UI update](https://appdistribution.firebase.google.com/testerapps/1:138967660563:android:d6ff13ee7ab7b7353ba7e6/releases/6g411l4k07r7o). Built directly above the real-device-tested 0.25.203 stabilisation release. PR [#203](https://github.com/adamdbird-gfc/uk-road-tracker/pull/203) is limited to the six requested UI refinements. Existing map-filter, celebration, road-geometry and retained-tab fixes are preserved. No NCN, tracking, rematching, collection or coverage-calculation change was included; A1 and A1(M) retain independent identities and mileage.

### Exact changes

- **Welcome back:** the eligible discovery recap now overlays the prepared map with part of the map visible. Map controls and touch interactions remain unavailable until both map readiness and recap dismissal. Close, Back and navigation actions acknowledge only the displayed journey IDs, reveal the same prepared map and retain existing eligibility/count/distance/matching/action rules.
- **Close controls:** the shared Close control aligns visible text with the right content inset, retains a minimum 48dp touch height and is used in focused roads and shared dialogs. Focused-road safe-area padding and the achievement Close row are handled explicitly.
- **Progressive focused maps:** the map container appears immediately, with a spinner over the map and skeleton road statistics. Geometry and whole-road statistics appear before final contributing-journey metadata; the map stays visible during section lookups. Existing 30-second deadline, explicit failure/retry, generation checks and cancellation remain. A two-road bounded derived cache reuses unchanged journey revisions without any network I/O during cache lookup.
- **Zoom:** main and focused maps share the existing-style plus/minus controls, retaining initial road fitting, pinch, pan and section selection.
- **Road statistics:** a whole-road completion graph displays travelled/total distance and percentage using existing motorway blue/red and A-road green/red conventions. Selected mapped-section distance, travelled/remaining status and saved-journey frequency are separately labelled. B/local roads without a complete reference explicitly say whole-road completion is unavailable; no inferred coverage is awarded.
- **Contributing journeys:** the main Journeys and focused-road lists share date/time, mode badge and available distance/duration/GPS metadata formatting. Whole-road and section lists open the corresponding saved journey and load 30 visible cards per page without changing attribution.

### Commits and verification

Implementation commits: `086435977337dfd77b3777be484aa37645ebd355`, `ea0600e16a25010459fbdc11d6a7990e221794bd`, and the final cache-freshness correction below. Exact tested/packaged source **`bed7ef24bacb0d57b5caed676fde492563372510`**; PR #203 merged as `1a4dc2ceca87dc607c1a744bd32283bd96f2aa73`. One immutable release request `5804c64d4ad6895c06afa5dc6a08ffeef42357c0` pins that source and requests existing-tester distribution.

[Android checks 39280220062](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39280220062) passed unit tests and lint. [Packaging/distribution 39292861263](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39292861263) passed **630 tests; zero failures/errors/skips**, lint and stable-key APK signature verification, then uploaded and distributed Firebase release **`6g411l4k07r7o`** to existing testers successfully. Signed APK artifact [12206082307](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39292861263/artifacts/12206082307); verification reports [12207465039](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39292861263/artifacts/12207465039). GitHub previously reported the run queued during its Actions/Pages service incident; after recovery it exposes successful execution. The old queued checkpoint is superseded.

Thirteen new regression tests exercise recap dismissal/Back/navigation and captured IDs; map readiness and prepared-map reuse; shared Close positioning/action; immediate loading/skeleton/error-compatible UI; progressive geometry ahead of metadata; completion graph; shared contribution cards and saved-journey navigation; zoom; bounded pagination; separate section details; road/revision cache invalidation, eviction and unchanged reopening. Existing stabilisation regressions remain in the full suite.

### Acceptance and known limits

Keep #201 open for real-device UI acceptance. Install over 0.25.203 without clearing data; check recap dismissal/navigation and readiness, close alignment/safe areas, M2/A-road fit/zoom/section details, contribution navigation/long lists, small-screen layout and Map/Progress revisit state. JVM tests do not substitute for Pixel/Samsung rendering and gesture acceptance.

Numbered-road cache entries depend on exact road identity and saved-journey revision; local-road snapshots expire after five minutes because public boundary responses expose no revision token. At most two derived snapshots are retained; unusually large models are not cached (50,000 map points or 5,000 journeys). Android process reclamation can rebuild derived state. Selected-section distance describes the nearest rendered edge; frequency is explicitly the number of contributing saved journeys near it, not a count of passes within a journey. Existing B/local reference limitations and unavailable-router behaviour remain unchanged. The Work execution/usage timer is not exposed to the agent; reported elapsed time is wall clock.

## Previous delivery — Beta 1 stabilisation (#201)

**Released 0.25.203 (249)** on 19 October 2026. [Install update](https://appdistribution.firebase.google.com/testerapps/1:138967660563:android:d6ff13ee7ab7b7353ba7e6/releases/6odqoda2eki6g). PR [#202](https://github.com/adamdbird-gfc/uk-road-tracker/pull/202) contains only the five reported Beta 1 repairs and targeted tests. Its code starts directly at installed source `5c8deea0a6237f484a865994e7148d51af4f1627`; no NCN or unrelated backlog feature was integrated. Existing journey archives, tracking state, collection ledgers, application ID and signing identity are preserved; no destructive migration or rematch was added.

### Exact changes

- **Map filter/readiness:** filter opening previously queued summary I/O behind archive-heavy screen work with no immediate UI response. It now opens synchronously with the complete set of filter choices, without an archive scan. Filter/reset, legend, zoom and recap controls stay hidden until road geometry is ready; map touch actions are blocked while loading. Failures retain retry and keep dependent controls hidden.
- **Celebrations:** the explicit action was silently gated by unrelated snapshot revision checks. It now reads the durable pending queue even while evidence refresh is queued. Repeated taps reuse the existing dialog; Next/explicit Close acknowledges only the presented milestone. Pause/system cancellation retains unacknowledged events. Automatic presentation retains its freshness gates.
- **Focused roads:** road detail previously shared the long-running background screen queue and had no finite deadline. A separate single interactive lane now loads streamed retained road evidence, with cancellation, generation checks, explicit errors/retry and a **30-second deadline**, including section-to-journey lookup. Revision changes yield retry rather than an endless reload loop. Existing canonical covered/remaining geometry and contributing journeys remain; the actual bundled GB M2 reference is exercised in regression tests.
- **Map loading:** `JourneyStore.forEachMapEvidence` streams displayed matched GeoJSON, motorway/A-road/cycling features, titles, filters and corrections without materialising raw capture arrays or upgrading every archive record. Legacy edge corrections retain their full-evidence fallback. Long summary scans no longer hold the global store monitor during disk I/O. Collection visits refresh pins independently instead of invalidating unchanged road geometry. Existing display budgets are unchanged. Location-free `RoadprintsTiming` logs separate queue, preparation, rendering and reused revisits.
- **Tab persistence:** `RoadprintsNavigation` reorders existing primary activities instead of finishing tabs or clearing those above Map. Child screens still close appropriately. Loaded views, map camera, Progress scroll and expensive process results survive ordinary tab switches; unchanged Progress avoids repeated enrichment setup and resumes its status ticker. Progress jump intents still reach retained screens.

### Commits and verification

- Repair commits: `585651dbceaf81390f3da27aff4b8a3163f4d3ae`, `d6834a76212c1172b526b990d3c9ccda6795fbc0`, and final exact tested/packaged source **`720d49921936c3ba590917ac4e5ae41dae444907`**. The middle commit reconciles only already-released documentation/request ancestry and navigation/deadline tests; no additional app features were imported.
- PR #202 merged to `fix/onboarding-start-tracking` as `200ece081a1df48c16d784bc455dc31cf54d804b`. Immutable release request **`709ecda50d2ed481531f41ca27915013881626e7`** pins the exact tested source and explicitly shares with existing Firebase testers.
- [Android checks 39272662958](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39272662958): complete unit suite and lint passed. [Packaging/distribution 39273170015](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39273170015) repeated **617 tests; zero failures/errors/skips**, lint and stable-key APK signature verification, then uploaded and distributed Firebase release **`6odqoda2eki6g`** successfully. One APK request only.
- Ten new regressions cover actual View clicks, stale-snapshot celebrations, cancellation/duplicate retention, blocked-worker isolation, finite timeout/failure/retry, real M2 covered/remaining geometry and contributing journeys, retained navigation, and exact displayed-geometry/correction fidelity. The synthetic raw-heavy record test verifies more than tenfold smaller projected JSON while retaining the original archive and all displayed geometry. Four inherited UI assertions were updated to the requested readiness/navigation behaviour; no production guard was removed to satisfy them.
- Local release-request tests: 9 passed; existing-tester discovery tests: 3 passed. Workspace has no Android SDK/Gradle/JDK compiler; full Android validation ran in Actions. Signed APK artifact [12196930985](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39273170015/artifacts/12196930985), verification reports [12196780946](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39273170015/artifacts/12196780946).

### Remaining acceptance and limits

Keep **#201 open for device acceptance**, along with #188/#194. No connected Pixel/Samsung was available: actual phone taps and before/after first-load/revisit timings are not claimed from JVM tests. Check filter readiness/apply/reset, both pending celebrations, M2 travelled/remaining strokes and section journeys, then Map → Progress → other tabs → return with camera/scroll retained. Verify upgrade over the existing installation without clearing data. Android may reclaim stopped activities/processes under memory pressure; recreation can rebuild derived results using existing caches/snapshots. B/local full-reference limitations and router availability are unchanged. Exceptionally slow/continually changing archives now offer retry after the bounded road deadline.

The coding and one-APK delivery slice is complete; the next step is testing this build, not another backlog/NCN integration session. The Work app's displayed execution/usage timer is not exposed to the agent; only wall-clock elapsed time can be reported.

## Previous delivery — Beta 1 / Beta 2 split

The user has authorised **Beta 1: core reliability, existing collection fixes and interactive Progress**, followed by **Beta 2: NCN collection and subsequent fixes**. This supersedes the earlier no-build hold, but packaging/distribution must wait for green integrated checks.

Active integration: `integration/beta-1-core`, based on PR #197 at `3dcf99b55925800c4e1417b90f932d3d56c8da11`. See [exact PR disposition, integration work, validation and device checklist](beta-1-integration.md). #163 is already reconciled in #197; no duplicate merge. #164/#168/#173, #169, #166/#171 and #167 are included. #172 and all NCN research/data PRs #165/#175–#187 are deferred. Original branches remain intact.

The combined slice adds independent post-arrival dwell observations for venue collections, replayable interrupted save/leg handoffs, armed checkpoint recovery, null-intent tracking resumption and atomic journey replacement. Existing saved rematching and raw evidence are preserved. Integrated Android unit tests and lint passed at `5c8deea0` ([run 39259997616](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39259997616)); PostgreSQL backend checks passed. Backend-only PR #199 is merged as `b1926f00`, verified live at API 0.12.0 with database ready. Original saved Warwick replay recovers Northbound only. Version 0.25.202 (248) and explicit existing-tester sharing are prepared. **Released Beta 1 0.25.202 (248):** exact source `5c8deea0a6237f484a865994e7148d51af4f1627`, immutable request `7738692e`, app integration merge `6a215c90`. [Packaging and Firebase run 39261229063](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39261229063) passed 607 tests (zero failures/errors/skips), lint and signature verification, then uploaded release `3ln17lg2bp3v8` and shared it with existing testers. [Install Beta 1](https://appdistribution.firebase.google.com/testerapps/1:138967660563:android:d6ff13ee7ab7b7353ba7e6/releases/3ln17lg2bp3v8). No NCN collection or reference-data publication. A private live driving replay was blocked by automatic approval review; offline production preparation and deterministic complete-geometry regressions passed, with device acceptance still outstanding. No NCN data publication is authorised as part of Beta 1.

Next smallest core follow-up: skip linked-archive reads once the bounded arrival-observation window closes, then gather overnight/screen-off Pixel/Samsung evidence. Keep #188/#194 open. For Beta 2, reconcile #172 with the now-integrated road Progress, then implement national open-way/overlap/alternative coverage from #175–#187.

Prior #197 verification: full Android tests/lint passed at `ad3db3e8` in [run 39256415474](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39256415474). That branch-level result does not validate the new combined integration. Keep #188/#194 open for device acceptance.

## Start every ChatGPT / Work development session here

1. Read this document and [release integration issue #194](https://github.com/adamdbird-gfc/uk-road-tracker/issues/194) before modifying code or proposing a build.
2. Review current GitHub branch/PR state, CI, merge bases and changes since this document was last updated. Do not assume open PRs are merged, published or deployed.
3. For NCN work, read [epic #79](https://github.com/adamdbird-gfc/uk-road-tracker/issues/79) and child issues [#190](https://github.com/adamdbird-gfc/uk-road-tracker/issues/190), [#191](https://github.com/adamdbird-gfc/uk-road-tracker/issues/191), [#192](https://github.com/adamdbird-gfc/uk-road-tracker/issues/192), [#193](https://github.com/adamdbird-gfc/uk-road-tracker/issues/193) and [#194](https://github.com/adamdbird-gfc/uk-road-tracker/issues/194).
4. Check existing components and stacked PRs before implementing. Reuse established Progress, route-detail, journey-list, collection and navigation behaviours. Record decisions, findings, blockers and tests in the appropriate GitHub issue.
5. Classify outstanding PRs **include / defer / superseded** after reviewing their dependencies and overlaps. Do not blindly merge stacked or divergent branches.
6. Complete coherent feature slices and verify integrated tests before preparing **one coordinated beta APK / Firebase release**. No build or deployment merely to demonstrate a small UI decision. Obtain the user's approval for release when appropriate.

## Release scope and dependencies to assess

- **Service-station visit recognition:** [PR #169](https://github.com/adamdbird-gfc/uk-road-tracker/pull/169), mapped service-site footprints, genuine dwell versus passing traffic, saved Warwick Northbound visit recovery, older hosted catalogue compatibility. Real-device verification remains.
- **Place-aware capture:** [#163](https://github.com/adamdbird-gfc/uk-road-tracker/pull/163), [#164](https://github.com/adamdbird-gfc/uk-road-tracker/pull/164), [#170](https://github.com/adamdbird-gfc/uk-road-tracker/pull/170), [#182](https://github.com/adamdbird-gfc/uk-road-tracker/pull/182): stops at schools/businesses/residences versus continuing running/walking, stationary drift and validated arrival duration.
- **Driving geometry and journey quality:** [#173](https://github.com/adamdbird-gfc/uk-road-tracker/pull/173), [#174](https://github.com/adamdbird-gfc/uk-road-tracker/pull/174): correct routing, continuous map strokes and accurate travel mode.
- **Map/history/provenance:** [#166](https://github.com/adamdbird-gfc/uk-road-tracker/pull/166), [#167](https://github.com/adamdbird-gfc/uk-road-tracker/pull/167), [#168](https://github.com/adamdbird-gfc/uk-road-tracker/pull/168).
- **Shared interactive Progress:** [PR #171](https://github.com/adamdbird-gfc/uk-road-tracker/pull/171) contains focused motorway/A-road maps and contributing journey lists. It is open/unmerged as of this review.
- **NCN Android trial:** [PR #172](https://github.com/adamdbird-gfc/uk-road-tracker/pull/172) is an opt-in eight-route trial stacked on #171, **not** the final collection. It already reuses shared route-detail plumbing.
- **NCN national data:** draft stacked [PRs #175–#187](https://github.com/adamdbird-gfc/uk-road-tracker/pulls) culminate in 219 supported route identities, 34 evidence holds and shared physical ways. A production adapter must handle overlaps and alternatives rather than assuming the trial compiler supports them.
- Triage old open PRs #1, #6–#8 as potentially stale; do not auto-merge.

## Agreed NCN product direction (details in #192)

- Only verified **open** route sections count; preserve route identities; hold unsupported or planned sections.
- Walking/running and cycling contribute; driving does not. Combined completion is a **unique physical union**, not the sum of mode totals.
- Collection map: purple completed sections; muted grey dashed remaining eligible sections; temporarily subdue ordinary Roadprints road overlays, restoring prior state on exit.
- Route taps: verified identity, eligible distance, verified endpoints, mode-filtered completion and road-style contributing journeys. For shared geometry, offer every verified numbered route identity.
- Progress: National, Regional and Named route groups, collapsible like existing lists; numerical sort for numbered routes; search, Jump-to entry, route-focused maps and interactive charts.
- **NCN charts use signpost red**, distinct from **purple completed map strokes**. Motorway and A-road charts retain their existing blue/green conventions.
- Retrospective history assessment should be resumable, correction/deletion aware, and not flood users with review prompts. Purchases/paywall remain deferred for beta.

## Release readiness gates

- Review merge dependency graph and overlapping files; explicitly choose include/defer/superseded for each PR.
- For Beta 2 only: integrate and validate the full NCN source-way/provenance adapter, open-only exclusions, shared physical coverage, route alternatives and bounded memory/storage.
- Test service-station genuine visits vs drive-through; place-aware trip end/start; walking duration; continuous motorway geometry; saved journey edits/deletions; road maps and contributing journeys. NCN mode filtering/charts/route maps are Beta 2 gates.
- Check CI, licences/source provenance, versioned catalogue delivery, migrations, rollback and Firebase staging.
- Distribute Beta 1 only after green integrated automated checks, with explicit outstanding device scenarios. Real-device acceptance is a separate gate; do not claim it from automated tests.

## Session handover discipline

At the end of substantial work, update issue #194 with: branch/commit or PR, what changed, test evidence, what remains, blockers, dependencies and the next recommended slice. Update the relevant feature issue as well. Prefer links and verifiable state over claims based only on conversation history. Ordinary Chat and Work can both read GitHub, but new sessions should be explicitly directed to this file.

## Historical reliability checkpoint — superseded by the Beta 1 integration above

PR [#196](https://github.com/adamdbird-gfc/uk-road-tracker/pull/196), branch `fix/capture-mode-transition-evidence`, stacked on #182 (`13084738`). Code checkpoint: `726339649c824d1a69812cbf2f17ca54ffe282a7`. See [the reliability audit](tracking-reliability-audit-2026-10-19.md) for reviewed heads, include/defer decisions, file overlaps and outstanding work.

The new slice fixes early activity callbacks splitting at their timestamp instead of the start of GPS-supported mode movement. Stops/gaps cannot pool stale movement votes; the existing handoff preserves every measured edge with one shared endpoint. It does not resolve all of #188 or repair existing saved geometry.

Validation: 34 local JVM tests passed, including 11 new mode-boundary cases. Full Android unit tests and lint, including the new service-handoff regression, passed for code checkpoint `72633964` in [Actions run 39249993064](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39249993064). No version bump, APK build, Firebase deployment, merge or live-data publication.

Next recommended slice: reconcile #163 place-visit behaviour onto #170 → #174 → #182 plus this mode-boundary fix, with overnight home drift/morning departure and genuine venue-exercise service tests. Integrate #164/#173 backend changes separately and verify full-route geometry; retain #168 source evidence when NCN joins. #169 visits, #167 late saves and the map/Progress/NCN stacks remain release dependencies, not implemented again here. Keep #188/#194 open pending integrated tests and real-device acceptance.

Saved-journey requirement confirmed: completed journeys must remain explicitly rematchable with current preparation/matching, excluding supported drift from derived walking maps/distance while retaining raw evidence. See [saved-journey remapping](saved-journey-remapping.md) and the completed-old-match/failure-retention regressions in WalkingMatchingIntegrationTest. Automatic bulk migration and historical journey re-segmentation are not implemented; original route/user-edit and leg boundaries must be respected.

Saved-remapping follow-up validation: all Android unit tests and lint passed at `e3a752fd` in [Actions run 39252410302](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/39252410302), including three new completed-walk/drift, failure-retention and completed-drive regressions. This verifies existing remapping behaviour; no additional runtime change, APK build or deployment.
