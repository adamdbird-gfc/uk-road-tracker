# Rail Explorer draft catalogue

Recreate the collection asset from the existing national rail database with Python 3 from the repository root.

```
python3 tools/rail/collection_routes.py national.sqlite android-prototype/app/src/main/assets/railway/collection-v1.txt
```

Source © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under ODbL 1.0. The derivative edge lists are under the same licence. The generator checks the source digest. The app checks both the source and output digests. Reassess every route after changing either network. Asset IDs are one-based edge IDs, converted to zero-based indices on read.

## Draft choices for review

* Architectural Icons uses the proposed twelve CRS entries from the original requirements. No heritage attribution is implied. The London to Scotland card uses neutral wording. The two city groups are conservative station lists. Separate records are never joined by guessing a change.
* Forth accepts either ECN2 bridge way. Ribblehead uses SAC, Glenfinnan uses MLG2, and Royal Albert requires three successive MLN2 ways. All seven ways have the bridge flag in rail-grade-v1. One continuous run must include the entire designated span in order, in either direction.
* Scenic paths use shortest connected station attachments on the pinned graph. Highland Wanderer uses Glasgow Queen Street High Level via Fort William to Mallaig. The Oban branch is excluded pending owner review. All required canonical intervals must be present before unlocking. The corridor ledger adjusts the distance for unresolved overlaps.
* Record Breaker and Where It All Began are absent until independent historical mapping identifies qualifying operational sections. RailServiceHistory takes effective-dated service periods and an explicit eligible roster. No production mapping is installed. Trainspotter and operator percentages remain outside totals until this input is reviewed.
* Awards are recomputed from eligible evidence. Corrections can revoke them. Dates on new award cards represent the earliest supporting evidence, or the last required contribution. Rail coverage uses journey dates and does not claim exact time of bridge passage.

## Owner acceptance

Rehearse upgrading without clearing data. Inspect short and long station histories with larger text. Review several dates at one station, undo a decision, close, reopen and compare station and event counts. Confirm filters still work between list and map. Check green visited pins against black passes and verify the main journey layer stays purple. Remaining routes load at zoom 11 or closer. Review route definitions, station groups, performance and card wording before publication.
