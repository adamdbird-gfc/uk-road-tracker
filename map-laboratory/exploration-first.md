# Exploration-first Lab prototype

This isolated experiment starts from draft PR #507 (`8ff0ebd`). Keep LAB r504
(`7caeb8d`) protected. PR #506 (`88572cf`) supplies the existing confidence
policy and bounded public reference pack. The pack from PR #507 is unchanged.

The exploration engine assesses the journey's existing saved route before the
route-led physical correction pipeline. It partitions directed observations
where reference support changes, constrains possible corridors with public access,
topological eligibility and direction, and intersects the common axis fractions
of remaining plausible movements. A named street axis, certified pavement alias
or street-attached public frontage can contribute evidence. Adjacent grades,
separate road identities and unresolved station and cycleway alternatives remain
separate. The comparison keeps actual source geometry and owner edits unchanged.

Where enough of the input is represented, the direct strategy skips the
route-led physical accumulator. Otherwise it preserves the existing #506/#507
path. In that branch a bounded observation-supported terminal clip, if available,
changes only the coverage representation and leaves its original span visible
in the uncertainty overlay. Stage A uses a 5% provisional threshold, exclusive
of confirmed terminal clipping, as an experimental conservative switch.
Legacy physical state and the direct ledger coexist in this prototype. Matching
novelty for non-catalogue corridors across the two paths remains an adoption
question. No nationwide road or rail alias changes are included.

## Reproduce Stage A

Use the public reference archive delivered with PR #507 and verify
`sha256sum -c SHA256SUMS` from its extracted directory. Use the same private
diagnostics ZIP and optional existing owner redraw for all modes. The proof
tool stops at J271 and retains all-mode chronological context. Its output
contains private journey data.

```sh
for engine in r504 corridor exploration
do
  node map-laboratory/tools/exploration-proof.cjs PRIVATE.zip \
    PUBLIC_PACK/reference-network PRIVATE_RESULTS "$engine" J224_EDIT.json
done
node --test map-laboratory/tests/exploration-first.test.cjs
```

The corridor run also captures the upstream #506 comparison without replaying
its chronological prefix separately. For the browser, install the public
assets under `map-laboratory/reference-network`, serve the checkout over HTTP
and open `/map-laboratory/?referencePack=expanded&exploration=1`. Import the ZIP
and use **Compare other views**. The private evidence stays local. In the
exploration view, diagnostic uncertainty is available from the overlay toggle.
