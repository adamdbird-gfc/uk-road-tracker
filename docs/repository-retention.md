# Repository retention · 23 December 2026

## Integration and rollback

[Original tree](https://github.com/adamdbird-gfc/uk-road-tracker/tree/ed3000857ec280aaa069c7ca56eaf5e77afc0cb5) · [Branch dispositions and recovery commits](https://github.com/adamdbird-gfc/uk-road-tracker/blob/6a40be1600177032ea8c8a30d8a1e265824af3df/docs/branch-retention-512-final.md) · [Issue register](https://github.com/adamdbird-gfc/uk-road-tracker/issues/512)

The review covered 248 branches before the housekeeping PR. The audit branch records recovery evidence. Keep the housekeeping PR history as the source of the documentation and workflow changes. Check #512 for execution receipts. Recover a retired file from the original tree through a reviewed PR. Check its triggers before enabling it. Never replay an old release request as part of recovery.

## Retained workflows

### Road, settlement, capture and collection regression or reconciliation

- [a-road-regression.yml](../.github/workflows/a-road-regression.yml) — A-road regression checks
- [bulk-settlement-trial-checks.yml](../.github/workflows/bulk-settlement-trial-checks.yml) — Bulk settlement trial checks
- [context-walking-regression.yml](../.github/workflows/context-walking-regression.yml) — Shared context and walking outcomes regression
- [gb-boundary-snapshot-checks.yml](../.github/workflows/gb-boundary-snapshot-checks.yml) — GB boundary snapshot checks
- [gb-release-preparation-checks.yml](../.github/workflows/gb-release-preparation-checks.yml) — GB additive release preparation checks
- [gb-reviewed-preview.yml](../.github/workflows/gb-reviewed-preview.yml) — Verify reviewed GB settlement preview
- [gb-road-inventory-checks.yml](../.github/workflows/gb-road-inventory-checks.yml) — GB road inventory generator checks
- [ni-reference-preview.yml](../.github/workflows/ni-reference-preview.yml) — Preview integrated UK settlement data
- [ni-settlement-trial-checks.yml](../.github/workflows/ni-settlement-trial-checks.yml) — Northern Ireland settlement trial checks
- [reconcile-settlement-inventories.yml](../.github/workflows/reconcile-settlement-inventories.yml) — Reconcile published settlement inventories
- [road-recovery-regression.yml](../.github/workflows/road-recovery-regression.yml) — Road matcher recovery regression
- [wetherspoons-catalogue.yml](../.github/workflows/wetherspoons-catalogue.yml) — Wetherspoons catalogue regression

### Reference generation or import

- [build-a-road-cache.yml](../.github/workflows/build-a-road-cache.yml) — Build A-road cache
- [build-motorway-cache.yml](../.github/workflows/build-motorway-cache.yml) — Build motorway cache
- [build-motorway-service-collection.yml](../.github/workflows/build-motorway-service-collection.yml) — Build motorway services collection
- [import-shared-local-road-catalogues.yml](../.github/workflows/import-shared-local-road-catalogues.yml) — Import shared local-road catalogues
- [load-shared-settlement-counties.yml](../.github/workflows/load-shared-settlement-counties.yml) — Load shared settlement county metadata

### Signed artifact approval, private packaging and its historical validation dependency

- [android-approved-beta.yml](../.github/workflows/android-approved-beta.yml) — Manually approve an existing signed beta artifact
- [android-development-request.yml](../.github/workflows/android-development-request.yml) — Path checked by the beta approval verifier. Preserve until the signing workflow is replaced.
- [build-android-prototype.yml](../.github/workflows/build-android-prototype.yml) — Legacy onboarding branch packaging only. Distribution is disabled.
- [stage4-6-railway-validation.yml](../.github/workflows/stage4-6-railway-validation.yml) — Validation companion referenced by the retained Stage 4.6 packaging workflow.

### Controlled reference publishing or preview

- [firebase-reference-data.yml](../.github/workflows/firebase-reference-data.yml) — Stage Firebase reference data
- [gb-reviewed-live.yml](../.github/workflows/gb-reviewed-live.yml) — Publish verified GB reference data
- [ncn-reference-publication.yml](../.github/workflows/ncn-reference-publication.yml) — Publish versioned NCN reference
- [ni-reviewed-live.yml](../.github/workflows/ni-reviewed-live.yml) — Publish verified NI reference data
- [publish-reference-data.yml](../.github/workflows/publish-reference-data.yml) — Publish Firebase reference data

### Offline evidence, recovery, quota and regression checks

- [map-laboratory-junction-tests.yml](../.github/workflows/map-laboratory-junction-tests.yml) — Archived r511 junction regression checks
- [millennium-milepost-evidence.yml](../.github/workflows/millennium-milepost-evidence.yml) — Milepost discovery evidence (no APK or deployment)
- [millennium-milepost-inventory.yml](../.github/workflows/millennium-milepost-inventory.yml) — Millennium milepost inventory
- [ncn-attainability-checks.yml](../.github/workflows/ncn-attainability-checks.yml) — NCN Stage 1 binding candidate (validation only)
- [ncn-chapel-delivery-audit.yml](../.github/workflows/ncn-chapel-delivery-audit.yml) — NCN Chapel candidate and final delivery audit (no publication)
- [ncn-corridor-policy-validation.yml](../.github/workflows/ncn-corridor-policy-validation.yml) — NCN corridor policy evidence (offline, no release)
- [ncn-deal-correspondence-validation.yml](../.github/workflows/ncn-deal-correspondence-validation.yml) — NCN Deal correspondence candidate validation (no release)
- [ncn-five-case-validation.yml](../.github/workflows/ncn-five-case-validation.yml) — NCN five-case finite candidate audit (no publication)
- [ncn-ordinary-seam-validation.yml](../.github/workflows/ncn-ordinary-seam-validation.yml) — NCN ordinary seam candidate validation (no release)
- [ncn-quota-preflight.yml](../.github/workflows/ncn-quota-preflight.yml) — Read NCN Hosting quota diagnostics
- [ncn-trial-checks.yml](../.github/workflows/ncn-trial-checks.yml) — NCN local trial checks
- [reference-recovery.yml](../.github/workflows/reference-recovery.yml) — Verify durable Android reference recovery

The legacy onboarding branch supplies reusable workflows. Preserve it and the railway Stage 4.5 and 4.6 branches. The old branch-specific packaging path cannot build the latest main by itself. Check the requested source and approval before preparing an Android release. Keep the existing deployment gates intact.

## Retired from main

The dated Android gates target completed integration branches, fixed PRs or old release requests. The temporary reference staging and PR 222 verification jobs are superseded by #523. [Dependency scan](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/51450227670) checked tracked automation and selected source files. This does not cover external clones.

- `android-candidate-validation.yml` — Validate Android 0.25.220 integration candidate (no release)
- `android-stability-validation.yml` — Android stability regression validation (no APK or deployment)
- `capture-reliability-apk.yml` — NCN and Mileposts validation and private APK
- `historical-pr-reconciliation.yml` — Historical PR reconciliation regression (no release)
- `journey-intelligence-stage1-owner.yml` — Publish verified Journey Intelligence Stage 1 owner APK
- `journey-intelligence-stage1.1-owner.yml` — Publish verified Journey Intelligence Stage 1.1 owner APK
- `journey-intelligence-stage1.yml` — Validate Journey Intelligence Stage 1
- `level1-owner-apk.yml` — Roadprints Level 1 private APK
- `milepost-stage11-apk.yml` — Millennium Mileposts final Android validation and private APK
- `phantom-capture-validation.yml` — Phantom capture regression validation (no APK or deployment)
- `private-stability-apk.yml` — Private stability APK 0.25.223 (no distribution)
- `railway-reassessment-stability.yml` — Validate railway reassessment stability
- `reference-artifact-stage.yml` — Historical reference bootstrap or verification
- `reference-pin-cache.yml` — Historical reference bootstrap or verification
- `stage11-1-corrective-apk.yml` — Stage 11.1 corrective validation and private APK
- `stage4-5-owner.yml` — Roadprints Stage 4.5 owner trial
- `stage4-7-owner.yml` — Publish verified Roadprints Stage 4.7 owner APK
- `stage4-7-railway-validation.yml` — Validate Stage 4.7 railway reassessment
- `test-reference-release-offline.yml` — Historical reference bootstrap or verification
- `verify-android-reference-cache.yml` — Historical reference bootstrap or verification

## Open pull request dispositions

| Work | Disposition |
|---|---|
| #511 | Keep separate. Require independent topology and recovery acceptance before deployment. |
| #501 | Preserve subtype changes and regression cases for Train Collection review. |
| #368 | Reconcile the map contract with #359 before adopting it. |
| #365 | Retain the allocation change and its #357 performance comparison. |
| #353 | Keep the original base until the cache behaviour is compared with build 343. |
| #308 | Reconcile the railway decision with #301 and #501. |
| #277 | Preserve the NCN national audit for #190. |
| #251 | Verify mobile viewer hosting and dependencies under #125. |
| #249 | Preserve the separate NCN evidence viewer and assess it with #251. |
| #248 | Retain distinct diagnostic tooling for #265. |
| #241 | Preserve shared matching feasibility evidence for #265. |
| #240 | Review remaining seam classifications under #190. |
| #238 | Reconcile the decision record before consolidating NCN documentation. |

## Storage and access

At review, 94 releases held 131 assets. Preserve signed APKs, recovery pairs, source pins and validation receipts. The 274 listed Actions artifacts totalled 35,246,066,176 bytes. These are inventory figures. They do not measure billing. Let temporary duplicates expire normally. Compare extracted files and receipts before deleting an artifact. Names alone are insufficient.

Keep Pages and repository visibility unchanged. Build 343 uses Firebase Hosting for public reference data. Historical clients may still use Pages. The #523 fallback uses a public release URL. Before changing visibility, test authenticated release recovery, tester access, external integrations and older client compatibility, and check the account's actual Actions allowances. Keep #435 under private review. Routine branch cleanup cannot establish erasure.
