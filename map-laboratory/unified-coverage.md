# Unified coverage settlement

The integration starts at draft PR #508. The protected production source
remains LAB r504. The prior #506 reference-confidence and #507 public
corridor catalogue are retained. The unified comparison is opt-in at
`/map-laboratory/?referencePack=expanded&exploration=1`. Install the versioned
public reference assets from #507 beneath `map-laboratory/reference-network/`.

The direct adapter uses #508 to propose fractions. The fallback and redraw
adapters use the existing route-led attribution to emit reference fractions
without settling against a physical history. A single fractional union
classifies verified new and repeated coverage. Axis identity uses the
catalogue where coordinates agree, otherwise a physical reference key.
Rail uses the same settlement with novelty displayed on the traversed
track. Its matching, eligibility and subtype are unchanged. The existing
classified A-road and motorway audit remains a regression control with its
own measurement semantics and is not added to unified totals.

Unkeyed geometry remains as provisional evidence. The clean map keeps
evidence-only journeys visible as a dashed trace. Neither an uncertainty
layer nor its visibility changes verified mileage. Reference data is
versioned and a reference change requires a fresh replay. Archive replacement
and owner changes invalidate the chronological prefix. Previous coverage
only classifies settled fractions. It never supplies journey evidence. A
replayed contribution replaces its old provisional representation after
reference or archive invalidation. Unrelated journeys retain their source
evidence in the diagnostic overlay.

The replacement path requires complete supported extent apart from an
independently withheld terminal. When direct attribution leaves unverified
interior intervals, reuse the confidence-led physical fallback. This also
removes the older experimental canonical accumulator from the unified
browser loop. Save evidence before a full archive replay.

## Bounded reproducer

```sh
node map-laboratory/tools/exploration-proof.cjs PRIVATE.zip \
  PUBLIC_PACK/reference-network PRIVATE_OUTPUT unified
node --test map-laboratory/tests/unified-coverage.test.cjs
```

The proof defaults to the Stage A checkpoint. To replay a pinned older owner
redraw, pass its local diagnostics JSON as the optional fifth argument and the
checkpoint as the sixth. Keep archive files, private evidence and fixture
provenance out of source control.
