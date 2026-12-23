# Branch review · 23 December 2026

Snapshot of 248 branches at `ed3000857ec280aaa069c7ca56eaf5e77afc0cb5`, before opening the housekeeping PR. See [#512](https://github.com/adamdbird-gfc/uk-road-tracker/issues/512) for actual execution. The administrative audit branch advances during checks.

## Recovery for 129 proposed removals

Each branch is recoverable from main or a published tag, or is the exact head of a merged PR whose merge is retained in main or its original, separately retained integration branch. Stacked integration does not establish that every change shipped. Verify the surviving ref, fetch its history, check the original commit exists and recreate the named branch at that SHA only if the name is free. Never force an existing branch.

| Branch | Tip | Recovery ref | Merge retained by |
|---|---|---|---|
| `chore/retire-hosted-map-lab` | `8e173ac21f900bfcf24686989b25e3272e2a023f` | `refs/pull/522/head` | main |
| `codex/android-achievements-preview` | `95f0f6eef8d2ebc6ec838707bb21a585259a316b` | `refs/tags/android-0.25.176` | - |
| `codex/android-growing` | `2fa2ff2e5870f53127a9982272602d42f70a27b1` | `refs/tags/android-0.25.176` | - |
| `codex/journey-intelligence-stage1` | `31e6bdd64c1aaa3393d959bcfccdf7772c6b0b32` | `main` | - |
| `codex/ui-loading-global-status` | `dca3eab12767f834f24493c752a01ae4b51c12f2` | `refs/tags/android-0.25.176` | - |
| `data/all-ni-inventory-candidates` | `408afcfc516ab0bb580d9c3d704fa05c8b912e90` | `refs/pull/150/head` | main |
| `data/bulk-settlement-trial` | `ab5abbc934a5f5da6a1829ffdfba66b451589367` | `refs/pull/135/head` | main |
| `data/gb-boundary-snapshot` | `7928fecfb700ef6bbaf7f60868c356dcdccd9c41` | `refs/pull/137/head` | main |
| `data/gb-publication-preparation` | `7017adaec0f9ffee752d60759fecacfdbba3e047` | `refs/pull/141/head` | main |
| `data/gb-reviewed-preview` | `9017f050979a372af9c7a2f69dde1426cf62057f` | `refs/pull/142/head` | main |
| `data/gb-road-inventories` | `7595032e16932b34655731bde847c0d0d09d059c` | `refs/pull/139/head` | main |
| `data/integrated-ni-preview` | `ecb16f44426743cd7f35d5d015c71a3e70bbcfb8` | `refs/pull/152/head` | main |
| `data/ni-offline-county-index` | `7f370874a846ff1f7ce2744c2804cba323e5162e` | `refs/pull/151/head` | fix/onboarding-start-tracking |
| `data/northern-ireland-settlement-trial` | `f1ecc9b8f9b87285a6ca5b51cc219011ed44e148` | `refs/pull/149/head` | main |
| `data/promote-verified-gb-release` | `ee530ad61033c5e2ccd72c9b82c1cb92bde03d0e` | `refs/pull/147/head` | main |
| `data/publish-reviewed-ni` | `7d3cfd994a5101c76fd781c6b2219c9334981a2c` | `refs/pull/155/head` | main |
| `data/retire-settlement-queue-polling` | `ff262ed06e970b97c20ee45ac58d5effa8ca6877` | `refs/pull/148/head` | main |
| `data/settlement-coverage-audit` | `f8a310008e7584a820ebd7b2920ef3aa2e596f4f` | `refs/pull/136/head` | main |
| `data/spoons-east-midlands-review` | `c2c24c53e2dc15de9324451e738da30bbc7863e6` | `refs/pull/100/head` | fix/onboarding-start-tracking |
| `data/spoons-east-of-england-review` | `bb01697e5793e55cc5ed387000ff2489b55ff1a3` | `refs/pull/102/head` | fix/onboarding-start-tracking |
| `data/spoons-location-reconciliation` | `0b054e6b160b1b9062dcd89377f0740f25f8d213` | `refs/pull/107/head` | fix/onboarding-start-tracking |
| `data/spoons-london-review` | `1e44a55564464107fe6914303054494468191829` | `refs/pull/105/head` | fix/onboarding-start-tracking |
| `data/spoons-national-review` | `f4823ff03be562f5ca444cc0f14e2826d321ccf1` | `refs/pull/93/head` | fix/onboarding-start-tracking |
| `data/spoons-north-east-review` | `bb48df3b27219d3ff4618edfdfc5d7047f14b92b` | `refs/pull/97/head` | fix/onboarding-start-tracking |
| `data/spoons-north-west-review` | `e62180bb420588e52ef9f8f6e5ce1a3e5820d702` | `refs/pull/98/head` | fix/onboarding-start-tracking |
| `data/spoons-northern-ireland-review` | `da64bab184da65c7e9753658bde650b62c4b6f8b` | `refs/pull/96/head` | fix/onboarding-start-tracking |
| `data/spoons-scotland-review` | `9672bc59c81221a0c56d8ffe2124248df0571631` | `refs/pull/95/head` | fix/onboarding-start-tracking |
| `data/spoons-south-east-review` | `b957f6475be85439720963cf95c9aacd54ee1c5d` | `refs/pull/104/head` | fix/onboarding-start-tracking |
| `data/spoons-south-west-review` | `16433130c71bf73c2e2c92abbff53c6ab52cd8af` | `refs/pull/103/head` | fix/onboarding-start-tracking |
| `data/spoons-wales-review` | `1490dd3ea7bd9b939695d5ab8ac033e3b715cd2d` | `refs/pull/94/head` | fix/onboarding-start-tracking |
| `data/spoons-west-midlands-review` | `99339ed3344bc5818461a1e45a3045b1c046e19a` | `refs/pull/101/head` | fix/onboarding-start-tracking |
| `data/spoons-yorkshire-humber-review` | `ce223b4cdab5bf88e1ceb7a8d5ab3d7ed360518c` | `refs/pull/99/head` | fix/onboarding-start-tracking |
| `docs/national-mapping-source-investigation-20261030` | `ef4d229368ad517ddac2ebbe2c7b6621a65e8991` | `main` | - |
| `feat/animated-roadprints-welcome` | `5ad677f11d26b092b67cdf2c8653f539735f0952` | `refs/pull/29/head` | feat/station-journey-boundaries |
| `feat/collection-install-map-selector` | `b2c407418972b863ff45941a54bf38451cf938ac` | `refs/pull/89/head` | fix/onboarding-start-tracking |
| `feat/collection-search-layout` | `5271741b81acce54030a1b6d86946b32f567e314` | `refs/pull/120/head` | fix/onboarding-start-tracking |
| `feat/final-achievements-and-jump-menu` | `8d492059b9f796f923b22324164e40784ff7b699` | `refs/tags/android-0.25.176` | - |
| `feat/firebase-beta-measurement` | `3468b4dedde1b054cc1cc1baae40c31415a87c21` | `refs/tags/android-0.25.172` | - |
| `feat/focused-journey-replay` | `044eacb7b7978fb4bdc1eddbc9252ece0f2d5a10` | `refs/pull/34/head` | feat/station-journey-boundaries |
| `feat/instant-replay-playback` | `eff843978758b70899ae6c843c0a402c03f03de0` | `refs/pull/35/head` | feat/station-journey-boundaries |
| `feat/journey-filter-polish` | `59cc8f5ebfa10d1b59a89a5b8cd6f630abfea663` | `refs/pull/39/head` | feat/station-journey-boundaries |
| `feat/journey-filters-branded-icons` | `dec77d031caa323d40be8b8638a6df64e3e6702c` | `refs/pull/38/head` | feat/station-journey-boundaries |
| `feat/lab-multimodal-rail` | `338cc1bfff333375c186d246ae412b2f54eb18a8` | `refs/pull/500/head` | main |
| `feat/legend-readability-polish` | `b373c47d5f2ab2e323c7fe1bbc617713ba54d91a` | `refs/pull/119/head` | fix/onboarding-start-tracking |
| `feat/map-archive-validation` | `21c59e0086896be993625c9e869f17deeb26129a` | `refs/pull/489/head` | main |
| `feat/map-home-discovery-replay` | `757eeddf5bdde09cd5e464dba7ac2c5305b3c70c` | `refs/pull/32/head` | feat/station-journey-boundaries |
| `feat/map-journey-filters` | `7c413b18b8352d47d073f62e74e9e9802b42bbad` | `refs/pull/166/head` | fix/onboarding-start-tracking |
| `feat/map-legend-and-timeline-help` | `17034762046e5326d8814e3ed7c9efe6c584c5c1` | `refs/pull/118/head` | fix/onboarding-start-tracking |
| `feat/milepost-archive-reconciliation-20261106` | `95af57f7eba10df22ea8571ccbb6b18ed5c583ad` | `main` | - |
| `feat/progress-availability-calendar` | `edaf988da76b191fd1f41b4e0caadaa53344d8bd` | `refs/pull/40/head` | feat/station-journey-boundaries |
| `feat/railway-stage4-3` | `672b8b8fd43a3429fd4264c357cdd68533bdd8fc` | `main` | - |
| `feat/railway-stage4-7` | `3e8a436fc7379bb6bba9c1c19f38f461e8a457c5` | `main` | - |
| `feat/reviewed-spoons-map` | `5f397c696fb49d3cf5fc2c1ab9dced61134b44d1` | `refs/pull/90/head` | fix/onboarding-start-tracking |
| `feat/shared-venue-collections` | `378c55c15f069e3a3473d55702e5f4fcdab4b8e4` | `refs/pull/115/head` | fix/onboarding-start-tracking |
| `feat/spoons-achievements-ui` | `408e8f5f8a980fecf9d7ccc03ac7614dbd15bb81` | `refs/pull/113/head` | fix/onboarding-start-tracking |
| `feat/spoons-confirmed-visits` | `588e79a818259c4d474009e5d7ff3c51d5fb5e86` | `refs/pull/111/head` | fix/onboarding-start-tracking |
| `feat/spoons-kent-map-review` | `1f7d1acc9258cefb837fe12b217354a5b8ff8f0c` | `refs/pull/92/head` | fix/onboarding-start-tracking |
| `feat/spoons-progress-ui` | `b4ab1d5c9c457a40796020ff9514f964f8c3edfa` | `refs/pull/112/head` | fix/onboarding-start-tracking |
| `feat/spoons-silent-catalogue-updates` | `b62a1d549c64e36ef131c5cfb018365a76763d46` | `refs/pull/110/head` | fix/onboarding-start-tracking |
| `feat/spoons-uk-bundled-map` | `71583679d4e112b82b616bc7e6e5eaa22dd4812f` | `refs/pull/108/head` | fix/onboarding-start-tracking |
| `feature/import-coordinator` | `e783b4f3b97639f34718494c219786ea4f08a72c` | `main` | - |
| `feature/recent-first-progressive-import` | `15d1e26e8fa93e793b04453a7b9ae29ec138bef3` | `main` | - |
| `feature/unified-import-status` | `271e3b9243ecca247d18125cac566914dcaf86e3` | `main` | - |
| `fix/achievement-celebration-delivery` | `e7f7d29c1dd4e55a5bd39edb0e8dfbcee1cf2067` | `refs/pull/114/head` | fix/onboarding-start-tracking |
| `fix/achievement-memory-20261104` | `b83717193ff686347795fdc6492d61baf6df462d` | `main` | - |
| `fix/android-316-overseas` | `04d4302491e27dc48f2d8cbbd58d49944fb93f36` | `refs/tags/roadprints-0.25.291-337` | - |
| `fix/arrival-evidence-025181` | `cb16200060a0ac56b6d957db46b785e32271500a` | `refs/pull/84/head` | fix/onboarding-start-tracking |
| `fix/beta1-201-stabilisation` | `720d49921936c3ba590917ac4e5ae41dae444907` | `refs/pull/202/head` | fix/onboarding-start-tracking |
| `fix/beta1-corrective-206` | `452258f655e23a1cdd3dcddebcd037b0cdb5ac28` | `refs/pull/205/head` | fix/onboarding-start-tracking |
| `fix/capture-reliability-and-dialogs` | `4e49b1f4dd42a4887530780036d48aed8b7b0b68` | `refs/pull/60/head` | fix/onboarding-start-tracking |
| `fix/context-and-walking-release` | `48d0732f563cf1d0e7cb5bd774b119840b5c9b65` | `refs/pull/70/head` | fix/onboarding-start-tracking |
| `fix/delete-archive-without-parsing` | `f4f1688ac36806f346035d118876744a25b3262e` | `refs/pull/28/head` | feat/station-journey-boundaries |
| `fix/discovery-road-segments` | `8bfbf457ba31217a669ff276ee3bc5e62c62a666` | `refs/pull/36/head` | feat/station-journey-boundaries |
| `fix/driving-transition-gate-20261104` | `6f4b7891a72bf0e51e51aa5a037f2dcc683c96e7` | `main` | - |
| `fix/firebase-bandwidth-offline` | `485feacae1a58f1bd459d241f95774052abb7014` | `refs/pull/222/head` | fix/navigation-progress-responsiveness |
| `fix/footer-icon-consistency` | `589083a99228101c54da1c185d17093a87c68daa` | `refs/pull/138/head` | fix/onboarding-start-tracking |
| `fix/growing-screen-consistency` | `daf39fb0ee8bebfd3417c208aa54f82184a9e822` | `refs/pull/31/head` | feat/station-journey-boundaries |
| `fix/import-readiness-truth` | `3f0e7b6542293854f3feb143a98b4a192f92628c` | `main` | - |
| `fix/import-state-regressions` | `4302f5c4e6db1bebf9647d7292f709da40bc64c7` | `main` | - |
| `fix/import-status-navigation` | `39fed08ff4ad9a8fea0e2087f4cde1e0e492fc3d` | `main` | - |
| `fix/journey-details-and-growing` | `f1695e39453c64c7fbd7b43b4174f8d914ad2cf9` | `main` | - |
| `fix/journey-matched-preview` | `8aa78cc3d6aceda8226fb992adc2a2f8ae76cf31` | `refs/pull/27/head` | feat/station-journey-boundaries |
| `fix/late-saved-journey-recap` | `57fdb2e7df2751411e13bf57a3f360aa68d73052` | `refs/pull/167/head` | fix/onboarding-start-tracking |
| `fix/modal-header-and-actions` | `881f4da9c502ab0c989d7b967fb8ce59f110a1c7` | `refs/pull/63/head` | fix/onboarding-start-tracking |
| `fix/native-335-coverage` | `d4e5c556f05c541909ae9814c31e454fe09fc0ef` | `refs/tags/roadprints-0.25.291-337` | - |
| `fix/native-intermediate-visits` | `6e3a4ad7c1e3764fec3918f1ea25e4a059f1da54` | `refs/tags/roadprints-0.25.291-337` | - |
| `fix/navigation-cache-refresh` | `7909731d0a04c216be3fe1c1d22c704d9ee236c3` | `main` | - |
| `fix/navigation-startup-regression` | `981394e165e9f2f02696c57e147c5fc38c712330` | `main` | - |
| `fix/ncn-mileposts-20261111` | `9d8d36fb5ef4f5c0c11296e93ab08c2caab00af7` | `main` | - |
| `fix/on-foot-fragmentation-20261104` | `78ef06f36e41e36226ff415f878aa99449d8d75a` | `main` | - |
| `fix/pedestrian-place-stays` | `707fa749c10128f18e875b7dbefb1ee915ad93f8` | `refs/pull/170/head` | fix/onboarding-start-tracking |
| `fix/persistent-place-boundaries` | `96b4a4cd0f2f886cab396cc0a18fae6dddfb8557` | `refs/pull/85/head` | fix/onboarding-start-tracking |
| `fix/phantom-train-capture-20261030` | `a71f70700553d107d44c014942b3d4cc17f3a16c` | `main` | - |
| `fix/pins-only-map-crash` | `d7a271576c38f2f95a11837ac740c2bd61a3b699` | `refs/pull/91/head` | fix/onboarding-start-tracking |
| `fix/progressive-live-map-status` | `43988869dd3484f4fe9bdfe5426fff706de62df7` | `main` | - |
| `fix/railway-reassessment-stability` | `724e69c7b33e60b45befecfa09d784373754fef5` | `main` | - |
| `fix/replay-preview-and-focus` | `ecf70a03d3bd0d1b927cd31e6d8bb6b2d7f8fc8e` | `refs/pull/33/head` | feat/station-journey-boundaries |
| `fix/road-endpoint-partials` | `27e8aa59eb1fa0d9ff81bb32c0cb83c28c8d2d18` | `refs/pull/25/head` | feat/station-journey-boundaries |
| `fix/samsung-background-sampling` | `867c65a33d23c6595508d2f93fab57fe8bee3b57` | `refs/pull/121/head` | fix/onboarding-start-tracking |
| `fix/service-site-visit-boundaries` | `34a96fbf7434f3a76c04cddc3dcdc42017b0392d` | `refs/pull/169/head` | fix/onboarding-start-tracking |
| `fix/solid-gold-discoveries` | `6be67a2ac346ef19deb05bd431932566b17dc803` | `refs/pull/37/head` | feat/station-journey-boundaries |
| `fix/splash-active-import` | `0cee4be39ce352ffd0d4ec1706d27d1faa19d03e` | `main` | - |
| `fix/splash-and-status-states` | `00965bf6d296958eb45b3a3828be3cf0fd001fe5` | `main` | - |
| `fix/stage11-1-stability-20261106` | `8f519b385cd05d818bd16aecabd58f62c17dc11b` | `main` | - |
| `fix/station-place-review` | `83ef71ac2eb2b5709b1dcde59472499986ac7298` | `refs/pull/106/head` | fix/onboarding-start-tracking |
| `fix/timeline-partial-capture-quality` | `f2e08e0d177203e08aa21197f0c1ad948228f880` | `refs/pull/26/head` | feat/station-journey-boundaries |
| `fix/timeline-styling-progress-memory` | `ad5331533729f528e4894c7b1029ce85c8bbc7f6` | `refs/pull/20/head` | feat/station-journey-boundaries |
| `fix/unified-import-layout` | `310865cbf7fcb609af8d13d51de691fea303b409` | `main` | - |
| `fix/walking-gps-validation` | `f275d44086018bd7d39de0e0f3877ee39f71bd35` | `refs/pull/19/head` | feat/station-journey-boundaries |
| `fix/welcome-system-insets` | `8c157513007637ce7e43d7aec6d94e687992a0bb` | `refs/pull/30/head` | feat/station-journey-boundaries |
| `infra/android-firebase-data` | `1d70eae583006c369613bcf86561401027cc64fe` | `refs/pull/132/head` | fix/onboarding-start-tracking |
| `infra/firebase-build-reference` | `7d5553ef70fa8640aa5a776a31e3e71d7ea1083d` | `refs/pull/161/head` | fix/onboarding-start-tracking |
| `infra/firebase-data-and-build-cadence` | `a5bdcef0584d9a78c0e289a1cd37a1cfb266f782` | `refs/pull/127/head` | fix/onboarding-start-tracking |
| `infra/hosting-preview-verification` | `65f17c492a91cd6db594d840f242f0f04672bff5` | `refs/pull/128/head` | fix/onboarding-start-tracking |
| `infra/live-reference-publication` | `a611154522910007fd65a842327b8e7bab27d57f` | `refs/pull/130/head` | fix/onboarding-start-tracking |
| `infra/protect-full-reference-coverage` | `b6379f353a66b877ad9473800fc5f7888701f338` | `refs/pull/143/head` | fix/onboarding-start-tracking |
| `infra/reference-maintenance` | `7d6b05408f2ca4e69682fc627841d1cb76d82dbc` | `refs/pull/162/head` | main |
| `infra/register-live-data` | `1aab4305a4ba3cff046a2090afde7f3b61e218c8` | `main` | - |
| `infra/register-manual-delivery` | `de844b3709f2585327c664631369784cd5fecf7f` | `main` | - |
| `infra/release-request-trigger` | `b5181ca56a5221aee9f3fcc78574fd1c5dd7f6dc` | `refs/pull/133/head` | fix/onboarding-start-tracking |
| `infra/retire-settlement-builders` | `be1c610926d15dc8de259ed199cb63ae0fbe6ef0` | `refs/pull/157/head` | main |
| `infra/retire-settlement-builders-app` | `1f0dc212d5123c559063a3bf169ff44bca5b2fc3` | `refs/pull/158/head` | fix/onboarding-start-tracking |
| `infra/retire-web-prototype` | `dfd654f01b6347eb29212198e175f0c75148356f` | `refs/pull/159/head` | main |
| `infra/retire-web-prototype-app` | `9150302cc403e71d8a7bfcb464ea75b8389b60d1` | `refs/pull/160/head` | fix/onboarding-start-tracking |
| `integration/android-025220-candidate` | `7f5f3b6fb41f17b8f64a7e5c2af306714beca3ea` | `main` | - |
| `integration/beta-1-core` | `ca9d6385494eebf754b623efa615d113f43a94ad` | `refs/pull/198/head` | fix/onboarding-start-tracking |
| `test/historical-pr-reconciliation` | `33e80e639ac40c6257826b688c20226fe0206c54` | `main` | - |
| `ui/beta1-refinement` | `bed7ef24bacb0d57b5caed676fde492563372510` | `refs/pull/203/head` | fix/onboarding-start-tracking |
| `ui/whats-new` | `51ecf341e16a53876865dac05aacf8e9ad990730` | `refs/pull/156/head` | fix/onboarding-start-tracking |

## Retained at review

| Branch | Reason |
|---|---|
| `audit/512-verified-retention-20261223` | Retention receipts and restoration register |
| `chore/durable-reference-recovery-512` | Source, recovery or packaging checkpoint |
| `codex/all-road-coverage-stage1-2c-current-osm` | Independent tip without verified retained equivalent |
| `codex/lab-canonical-corridor` | Unmerged history at PR 507 requires content comparison |
| `codex/lab-exploration-first` | Unmerged history at PR 508 requires content comparison |
| `codex/lab-r500-collective` | Historical LAB checkpoint or independent experiment |
| `codex/lab-r502-recovery` | Historical LAB checkpoint or independent experiment |
| `codex/lab-r503-surface` | Historical LAB checkpoint or independent experiment |
| `codex/lab-r504-network-attribution` | Unmerged history at PR 505 requires content comparison |
| `codex/lab-r510-qa` | Historical LAB checkpoint or independent experiment |
| `codex/lab-reference-confidence` | Unmerged history at PR 506 requires content comparison |
| `codex/lab-unified-ledger` | Historical LAB checkpoint or independent experiment |
| `codex/pedestrian-topology-acceptance-review` | Dependency of PR 511 |
| `data/ncn99-open-scope-review` | Unmerged history at PR 181 requires content comparison |
| `data/ncn601-open-sections` | Unmerged history at PR 179 requires content comparison |
| `data/ncn725-open-sections` | Unmerged history at PR 183 requires content comparison |
| `data/ncn-completion-checkpoint` | Unmerged history at PR 187 requires content comparison |
| `data/ncn-inventory-determination` | Unmerged history at PR 177 requires content comparison |
| `data/ncn-membership-review` | Unmerged history at PR 176 requires content comparison |
| `data/ncn-numbered-alternative-review` | Unmerged history at PR 178 requires content comparison |
| `data/ncn-open-completion` | Unmerged history at PR 186 requires content comparison |
| `data/ncn-partial-geometry-batch1` | Unmerged history at PR 180 requires content comparison |
| `data/ncn-partial-geometry-batch2` | Unmerged history at PR 184 requires content comparison |
| `data/ncn-reconciliation` | Unmerged history at PR 175 requires content comparison |
| `data/ncn-remainder-54-review` | Unmerged history at PR 185 requires content comparison |
| `delivery/railway-stage4-1` | Source, recovery or packaging checkpoint |
| `delivery/railway-stage4-2` | Source, recovery or packaging checkpoint |
| `delivery/railway-stage4-3` | Source, recovery or packaging checkpoint |
| `delivery/roadprints-278-release` | Source, recovery or packaging checkpoint |
| `dev/ncn-visual-viewer-20261030` | Dependency of PR 249 |
| `diagnostics/ncn-parallel-corridors-20261104` | Evidence retention review |
| `diagnostics/ncn-source-compatibility-20261030` | Evidence retention review |
| `diagnostics/work-github-connectivity-20261029` | Evidence retention review |
| `docs/controlled-baseline-20261104` | Source, recovery or packaging checkpoint |
| `docs/cumulative-map-product-contract` | Dependency of PR 368 |
| `docs/ncn-completion-register-20261029` | Dependency of PR 238 |
| `docs/ncn-mobile-access-20261030` | Dependency of PR 251 |
| `docs/ncn-national-return-audit-20261105` | Dependency of PR 277 |
| `docs/ncn-remaining-gap-classification` | Dependency of PR 240 |
| `docs/ncn-shared-matching-feasibility` | Dependency of PR 241 |
| `docs/railway-intelligence-architecture-20261112` | Dependency of PR 308 |
| `feat/bulk-journey-diagnostics` | Privacy review 435. Do not publish evidence. |
| `feat/map-lab-cross-way-junction-recovery-411` | Source, recovery or packaging checkpoint |
| `feat/map-lab-experimental-canonical-recovery-409` | Source, recovery or packaging checkpoint |
| `feat/map-lab-promotion-ab-diagnostics` | Evidence retention review |
| `feat/map-lab-r454-real-journey-alignment-evidence` | Evidence retention review |
| `feat/map-loading-continuity` | Independent tip without verified retained equivalent |
| `feat/ncn-android-integration` | Unmerged history at PR 172 requires content comparison |
| `feat/ncn-consistent-diagnostics-20261030` | Dependency of PR 248 |
| `feat/place-aware-visits` | Unmerged history at PR 163 requires content comparison |
| `feat/progress-road-details` | Unmerged history at PR 171 requires content comparison |
| `feat/railway-stage4-5` | Automation, publication or package dependency |
| `feat/railway-stage4-6` | Automation, publication or package dependency |
| `feat/railway-stage4` | Automation, publication or package dependency |
| `feat/station-journey-boundaries` | Retained base for merged work |
| `feat/timeline-rail-subtype-evidence` | Dependency of PR 501 |
| `feature/progressive-import-onboarding` | Independent tip without verified retained equivalent |
| `fix/android-canonical-display-322` | Independent tip without verified retained equivalent |
| `fix/android-history-stabilisation` | Unmerged history at PR 211 requires content comparison |
| `fix/android-map-contributions` | Unmerged history at PR 212 requires content comparison |
| `fix/android-ncn-responsiveness` | Unmerged history at PR 210 requires content comparison |
| `fix/android-road-recovery-backend` | Source, recovery or packaging checkpoint |
| `fix/beta1-filter-recovery` | Source, recovery or packaging checkpoint |
| `fix/capture-mode-transition-evidence` | Unmerged history at PR 196 requires content comparison |
| `fix/contextual-journey-actions` | Unmerged history at PR 219 requires content comparison |
| `fix/diagnostic-clipboard-size` | Evidence retention review |
| `fix/diagnostic-notification-lifecycle` | Unmerged history at PR 220 requires content comparison |
| `fix/disneyland-gps-integrity` | Unmerged history at PR 215 requires content comparison |
| `fix/generalised-journey-intelligence` | Unmerged history at PR 218 requires content comparison |
| `fix/journey-origin-recovery` | Unmerged history at PR 306 requires content comparison |
| `fix/map-313-local-assembly-capacity` | Dependency of PR 365 |
| `fix/map-lab-multileg-visual-continuity-429` | Unmerged history at PR 429 requires content comparison |
| `fix/map-lab-pinned-corridor-replay` | Source, recovery or packaging checkpoint |
| `fix/map-lab-restore-pedestrian-preview-baseline` | Source, recovery or packaging checkpoint |
| `fix/movement-log-txt-export` | Evidence retention review |
| `fix/multimodal-ferry-stabilisation` | Unmerged history at PR 213 requires content comparison |
| `fix/native-327-owner-intervals` | Source, recovery or packaging checkpoint |
| `fix/native-329-continuity` | Source, recovery or packaging checkpoint |
| `fix/native-331-unified` | Source, recovery or packaging checkpoint |
| `fix/native-333-authoritative` | Source, recovery or packaging checkpoint |
| `fix/native-337-centrelines` | Source, recovery or packaging checkpoint |
| `fix/native-339-transitions` | Source, recovery or packaging checkpoint |
| `fix/native-partial-match-recovery` | Source, recovery or packaging checkpoint |
| `fix/native-r511-integration-322` | Source, recovery or packaging checkpoint |
| `fix/navigation-progress-responsiveness` | Retained base for merged work |
| `fix/ncn-r4-artifact-recovery-20261104` | Source, recovery or packaging checkpoint |
| `fix/ncn-ui-private-development` | Unmerged history at PR 209 requires content comparison |
| `fix/ni-preview-coverage-diagnostics` | Evidence retention review |
| `fix/onboarding-start-tracking` | Automation, publication or package dependency |
| `fix/pedestrian-backend-deployment` | Engineering evidence or dependency held for review |
| `fix/pedestrian-route-accuracy` | Unmerged history at PR 223 requires content comparison |
| `fix/pedestrian-visual-rendering` | Unmerged history at PR 225 requires content comparison |
| `fix/persistent-local-road-contributions-309` | Dependency of PR 353 |
| `fix/place-visit-reliability-integration` | Unmerged history at PR 197 requires content comparison |
| `fix/retain-partial-map-tabs-310` | Independent tip without verified retained equivalent |
| `fix/route-continuity-and-arrival` | Unmerged history at PR 174 requires content comparison |
| `fix/timeline-road-recovery` | Source, recovery or packaging checkpoint |
| `fix/walking-arrival-duration` | Unmerged history at PR 182 requires content comparison |
| `fix/walking-candidate-recovery` | Source, recovery or packaging checkpoint |
| `fix/walking-router-429-handling` | Unmerged history at PR 8 requires content comparison |
| `fix/walking-sampling-gap-recovery` | Source, recovery or packaging checkpoint |
| `infra/ncn-publication` | Automation, publication or package dependency |
| `integration/android-025220-reconciliation` | Unmerged history at PR 232 requires content comparison |
| `integration/native-337` | Source, recovery or packaging checkpoint |
| `integration/ncn-firebase-beta` | Unmerged history at PR 207 requires content comparison |
| `integration/ncn-national-beta` | Independent tip without verified retained equivalent |
| `main` | Default integration and Pages source |
| `perf/primary-screen-caches` | Retained base for merged work |
| `release/android-stability-025222-packaging-pin` | Source, recovery or packaging checkpoint |
| `release/android-stability-025222` | Source, recovery or packaging checkpoint |
| `release/durable-road-cache-309` | Dependency of PR 353 |
| `release/map-recovery-313` | Dependency of PR 365 |
| `release/map-tab-retention-310` | Source, recovery or packaging checkpoint |
| `release/mileposts-stage11-20261106` | Source, recovery or packaging checkpoint |
| `release/on-foot-025223-20261104` | Source, recovery or packaging checkpoint |
| `release/phantom-capture-025221` | Unmerged history at PR 252 requires content comparison |
| `stable/2026-09-14-working-app` | Source, recovery or packaging checkpoint |
| `trial/ncn-route-coverage` | Unmerged history at PR 165 requires content comparison |
| `validation/map-fragment-recovery-314` | Source, recovery or packaging checkpoint |
