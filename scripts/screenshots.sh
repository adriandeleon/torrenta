#!/usr/bin/env bash
# Retakes the README's screenshot from the real window, headless, at 2x, in Editora Light and
# Editora Dark (Pauta DOCS-18):
#
#   docs/images/screenshot-light.png
#   docs/images/screenshot-dark.png
#
# ScreenshotsFxTest builds the real window on a stand-in engine holding a few well-known free
# torrents, selects the first with the details' Overview beside it, and writes each theme's PNG.
# Run it after a UI change and commit the results. No display and no network are used.
#
# Usage: scripts/screenshots.sh [folder]   (default docs/images)
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
out="$(mkdir -p "${1:-$root/docs/images}" && cd "${1:-$root/docs/images}" && pwd)"
cd "$root"
./mvnw -B -q test -Dtest=ScreenshotsFxTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Djacoco.skip=true -Dtorrenta.shots="$out"
ls -l "$out"/screenshot-*.png
