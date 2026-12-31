# Roadprints 353 station recognition

Owner test branch `owner/rail-stations-353` builds on signed 352 source `412b50c48be79b248653ae4a324ffbc4993f4323`. The Android changes are in `60c100f19c11432cdb64b2661ca5e9f7aca5480d`. The [package workflow](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/52985669791) pins that source. The acceptance driver and audit changes after packaging do not enter the APK. Integration into main remains separate from owner testing. Keep the app changes with the Rail Explorer work in #528 when reconciling that work with #527. Do not promote the owner workflows.

## Expected behaviour

The archive reader now retains each qualifying station near the first or last recorded point. It honours a confirmation tied to the same journey, time, coordinate and CRS code before checking connected platforms. One supported station wins. No unique match means the surviving candidates appear under Awaiting confirmation. Removing one candidate does not establish a visit to another. Multiple exclusions can coexist for an endpoint. Confirming a different station replaces the decision for that endpoint. Reopening Progress or Achievements after upgrade uses the existing on-demand archive scan. Raw tracks and mileage calculations are unchanged.

The original train classification and endpoint distance requirements still apply. A line on the map can extend beyond the recorded points. Neither a purple line nor a destination name alone can prove boarding or alighting. A missing endpoint outside every station's search area will not create a suggestion.

## Catalogue review on 31 December 2026

[Audit run](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/52986032829) checked 2,609 distinct codes against [ORR table 1410](https://dataportal.orr.gov.uk/statistics/usage/estimates-of-station-usage/table-1410-passenger-entries-and-exits-and-interchanges-by-station-1/), [DfT NaPTAN area 910](https://naptan.api.dft.gov.uk/v1/access-nodes?dataFormat=csv&atcoAreaCodes=910) and the national rail graph from the verified 352 APK. ORR statistics are a cross-check, not a complete live National Rail directory. The audit uses live sources. Their SHA-256 digests on this run were `29f43e98930897e3c9bbfc12a3894e9fe0b7e20052e8a0eaf217ac56e5916fe3` and `ef0feeb1421b818c7bfa296fd166b44054f78a0381426099a8a1944cc480f8f4` respectively.

- ORR matched 2,595 codes. SWM, NFL and LAG were corrected to Swanscombe, Northfleet and Langwith-Whaley Thorns. The 204 remaining literal differences include punctuation, regional qualifiers and alternate names. Retain these pending individual review. The 14 codes absent from the table were BGY, BRT, BNR, CMS, EBL, KIH, MUF, MOV, OKI, PIR, SEB, STQ, STZ and WED.
- Of 2,609 points, 2,601 were within their search radius of an active DfT rail station point. The eight exceptions below need review. A nearby point is a proximity check only. Never move a station to the nearest node without confirming identity.
- 262 catalogue points had no nearby station with an attachment in the bundled graph. Of those, 61 also lacked a track segment inside the radius. This can limit automatic evidence. No graph or coordinate changes were made.

| CRS | Catalogue label | Nearest active DfT rail point, metres |
| --- | --- | ---: |
| ABA | Aberdare | 287 |
| ELT | East Linton | 353 |
| HMY | Hairmyres | 620 |
| HWV | Heathrow Terminal 5 Rail | 313 |
| KLF | Kirkstall Forge | 350 |
| NCO | Newcourt | 266 |
| NEG | Newtongrange | 261 |
| STQ | Southampton Town Quay | 1,486 |

## Owner acceptance

Check the London Kings Cross (KGX) history against the original outward and return dates. Where the app requests confirmation, inspect the journey before selecting the station. The individual architectural icon needs only one visit. The Scotland challenge is separate. Also check the neighbouring station for false credit. Keep the installed data intact. Recovery on a signed installation would require a newer signed build.

## Geographical overlap inventory

The catalogue contains 41 distinct CRS pairs whose centre distance is smaller than their combined radii. Distances below use a 6,371,000 metre sphere and are rounded to metres. The calculation used unrounded values. This list is for regression review and does not drive the matching code.

| Station A | Station B | Distance (m) |
| --- | --- | ---: |
| AGS | GLC | 496 |
| BAK | QRB | 281 |
| BET | ZLW | 460 |
| BCG | TGS | 371 |
| BHM | BMO | 449 |
| CTO | NET | 407 |
| CFB | CTF | 55 |
| DLJ | DLK | 332 |
| DEP | NWX | 499 |
| DCH | DCW | 431 |
| DKG | DPD | 250 |
| EBD | NFL | 369 |
| FLF | HYT | 472 |
| FOG | WNP | 339 |
| HAC | HKC | 290 |
| HGY | HRY | 484 |
| HHL | HLL | 90 |
| LVJ | MRF | 460 |
| KNL | KNR | 496 |
| LIV | LVC | 362 |
| BFR | CTK | 488 |
| EUS | STP | 657 |
| KGX | STP | 278 |
| WAE | WAT | 373 |
| MDB | MDE | 402 |
| MNP | WGR | 350 |
| OPK | RIL | 499 |
| PNE | PNW | 495 |
| PUO | SNR | 447 |
| RIL | WAO | 220 |
| ROE | ZCW | 354 |
| ROE | WPE | 490 |
| STO | SVS | 320 |
| SBF | SBV | 131 |
| UWL | WHY | 269 |
| WHC | WMW | 359 |
| WHD | WHP | 152 |
| WGN | WGW | 224 |
| WNC | WNR | 472 |
| WWA | WWC | 243 |
| WRX | WXC | 487 |

## Upgrade evidence

[Run 52985669791](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/52985669791) passed 249 focused tests, verified the signing certificate and APK identity, installed over the checksum-verified 352 package and compared journey and filter files. The offline API 35 emulator also passed service, road, walking, train and national map controls. Package SHA-256 is `559b29bdb8316672aed38482016961423b4fcc6c9b3de3cb32b452bcc97fd719`. The first screenshot collection preceded the historical screen test. Use the subsequent instrumented run for screenshots.

No real device data, production service revisions or live Firebase state were read. There are no backend or Firebase changes in this delivery.

[Run 52986136521](https://github.com/adamdbird-gfc/uk-road-tracker/actions/runs/52986136521) verified the staged APK again. On a disposable API 35 emulator it checked the four Rail Explorer screens and replayed connected two-edge examples from the installed rail graph for KGX, STP, WAT, WAE, EBD and NFL in both directions. For each station the test sought one supported connection with an ambiguous recorded endpoint, checked exactly one automatic award of station credit, excluded the neighbour and checked the KGX icon collectively. These examples establish reachability, not success for every platform or the private York journeys.
