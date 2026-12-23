#!/usr/bin/env bash
# Run from a clean checkout after restoring the verified UK road reference.
# Argument: independent sparse checkout of the immutable offline source.
set -euo pipefail
pin=$(realpath "${1:?supply the pinned checkout}")
root=$(git rev-parse --show-toplevel)
cd "$root"
test "$(git -C "$pin" rev-parse HEAD)" = 57930373ebf7bbb6268f1161262d386c4d3f870b
test -z "$(git -C "$pin" status --porcelain --untracked-files=all -- map-laboratory)"
test -s android-prototype/app/src/main/assets/uk-road-reference-v1.bin
dest="$PWD/android-prototype/app/src/main/assets/lab511"
test ! -e "$dest/reference-network"
test ! -e "$dest/physical"
test ! -e "$dest/classified.bin"
test ! -e "$dest/route-first.js"
cd "$pin/map-laboratory"
cp route-first.js logical-corridors.js exploration-first.js reference-confidence.js independent-road-network.js road-mileage.js rail-transition.js roadside-centreline.js canonical-coverage.js route-led-coverage.js unified-coverage.js rail-transport.js "$dest/"
cp --parents reference-network/logical-corridors-v1.json.gz reference-network/{v1/r9-index.json,confidence-v1/index.json} reference-network/v1/station-*.json "$dest/"
for index in reference-network/{v1/r9-index.json,confidence-v1/index.json}; do
  jq -er '.tiles[]' "$index" | while read -r tile; do
    [[ "$tile" =~ ^-?[0-9]+_-?[0-9]+$ ]]
    cp --parents "$(dirname "$index")/$tile.json.gz" "$dest/"
  done
done
find "$dest/reference-network" -name '*.gz' -print0 | while IFS= read -r -d '' part; do
  gzip -dc "$part" > "$part.bin"
  rm "$part"
done
cd "$root"
python3 android-prototype/tools/pack_classified.py
test -s "$dest/physical/A226.bin"
test -s "$dest/classified.bin"
