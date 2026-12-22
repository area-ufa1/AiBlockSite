#!/usr/bin/env bash
# Build pc/windows/build.ps1 first. Stage in a fresh directory so old files never ship.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$ROOT/pc/dist"
mkdir -p "$OUT"
DIST="$(mktemp -d "$OUT/package.XXXXXXXX")"
mkdir -p "$DIST/TabGuard/blocklists"
cp -r "$ROOT/pc/extension/." "$DIST/TabGuard/"
cp "$ROOT/app/src/main/assets/blocklists/adult.txt" "$DIST/TabGuard/blocklists/adult.txt"
cp "$ROOT"/app/src/main/assets/blocklists/*-keywords.txt "$DIST/TabGuard/blocklists/"
cp "$ROOT/pc/blocklists/games.txt" "$DIST/TabGuard/blocklists/games.txt"
for f in install.bat УСТАНОВКА.txt; do
  if [ -f "$ROOT/pc/$f" ]; then cp "$ROOT/pc/$f" "$DIST/$f"; fi
done
VERSION="${TABGUARD_VERSION:-}"
VERSION="${VERSION#v}"
if [ -n "$VERSION" ]; then
  node -e 'const f=process.argv[1],m=JSON.parse(require("fs").readFileSync(f));m.version=process.argv[2];require("fs").writeFileSync(f,JSON.stringify(m,null,2)+"\n")' \
    "$DIST/TabGuard/manifest.json" "$VERSION"
fi
mode=""
if [[ -z "$VERSION" && ! -f "$ROOT/.superpowers/rbx-build/TabGuardRoblox.exe" ]]; then
  mode="--extension-only"
fi
node "$ROOT/pc/scripts/bundle-roblox.mjs" "$DIST" "$mode"
# Browser smoke tests and the site use the unpacked extension on non-Windows hosts.
cp -R "$DIST/TabGuard" "$OUT/"
if [[ "$mode" == "--extension-only" ]]; then exit 0; fi
pwsh -NoProfile -NonInteractive -File "$ROOT/pc/intent/build.ps1" -Target "$DIST/Intent"
if command -v zip >/dev/null 2>&1; then
  (cd "$DIST" && zip -qr TabGuard-PC.zip TabGuard Roblox Intent install.bat УСТАНОВКА.txt)
elif command -v powershell.exe >/dev/null 2>&1 && command -v cygpath >/dev/null 2>&1; then
  DIST_WIN="$(cygpath -w "$DIST")"
  powershell.exe -NoProfile -NonInteractive -Command \
    '$root = "'"$DIST_WIN"'"; $paths = Get-ChildItem -LiteralPath $root | Where-Object { $_.Name -ne "TabGuard-PC.zip" } | Select-Object -ExpandProperty FullName; Compress-Archive -Path $paths -DestinationPath (Join-Path $root "TabGuard-PC.zip") -Force'
else
  echo "zip or PowerShell is required to create TabGuard-PC.zip" >&2
  exit 1
fi
cp "$DIST/TabGuard-PC.zip" "$OUT/TabGuard-PC.zip"
echo "packaged into $OUT/TabGuard-PC.zip"
