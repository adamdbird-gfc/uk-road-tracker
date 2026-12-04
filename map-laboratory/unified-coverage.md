# Unified coverage settlement

LAB r510 opens the unified ledger with its pinned public reference pack.
Use `/map-laboratory/?exploration=0` for the r504 comparison, or
`/map-laboratory/?v=510&journey=271` to resume at archive ordinal 271 after
loading or restoring a private ZIP. The ZIP stays in the browser.

The direct, fallback and redraw adapters submit supported fractions to one
ledger. Road mileage uses pinned directional axes where available. The pack
includes the public ODbL OpenStreetMap catalogue and confidence tiles used for
acceptance. The r504 comparison retains its original measurement behavior.

Rail reconstruction preserves the aligned track, subtype and station exclusions.
Strong same-line, same-grade parallel correspondence shares a ledger key. The
public graph identifies competing intervals. Existing settlement can withhold
a conflicting novel fraction as unresolved evidence, while any change in its
identity still needs public proof. Existing coverage never chooses a track.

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
