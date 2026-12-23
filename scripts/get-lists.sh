#!/usr/bin/env bash
# Downloads the newest filter lists and packs them into the app.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p lists build/tool
raw=https://raw.githubusercontent.com
get() { curl -fsSL --retry 4 --retry-delay 3 -o "lists/$1" "$raw/$2"; }
get domains.txt hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt
get easylist.txt uBlockOrigin/uAssetsCDN/main/thirdparties/easylist.txt
for f in filters quick-fixes unbreak; do get "$f.txt" "uBlockOrigin/uAssetsCDN/main/filters/$f.min.txt"; done
javac -d build/tool app/src/main/java/app/shoo/engine/*.java
java -cp build/tool app.shoo.engine.ListMaker app/src/main/assets/shoo.bin "$(date +%s)000" -d lists/domains.txt lists/easylist.txt lists/filters.txt lists/quick-fixes.txt lists/unbreak.txt
size=$(stat -c %s app/src/main/assets/shoo.bin)
[ "$size" -gt 2000000 ] || { echo "The packed list is too small: $size"; exit 1; }
