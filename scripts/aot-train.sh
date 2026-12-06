#!/usr/bin/env bash
# Records a JDK 25 AOT cache for the packaged app, into the image it was built from (Pauta REL-10).
#
# The cache archives the classes a run loads, so the next start skips most of the loading and the
# verifying. The training run must paint the window: the JavaFX scene, control and CSS classes worth
# archiving are only touched then. It is the image's own runtime with the launcher's own options,
# read from its .cfg file, so the cache matches what the launcher runs; it quits after its first
# frame through -Dtorrenta.startupMarks, on a fresh config folder that reaches nothing outside.
#
# Failure-tolerant: the launcher runs with -XX:AOTCache under AOTMode=auto, which starts normally
# when the cache is missing or stale. TORRENTA_REQUIRE_AOT=1 (the release) fails instead.
#
# Usage: aot-train.sh <app-image-dir> [cache-file-name]
set -uo pipefail

image="${1:?app image directory required}"
cache_name="${2:-torrenta.aot}"

# jpackage lays an image out differently per platform; Linux keeps runtime and app under lib/.
case "$(uname -s)" in
    Darwin) java="$image/Contents/runtime/Contents/Home/bin/java"; appdir="$image/Contents/app" ;;
    Linux)  java="$image/lib/runtime/bin/java"; appdir="$image/lib/app" ;;
    *)      java="$image/runtime/bin/java.exe"; appdir="$image/app" ;;
esac
cfg="$appdir/Torrenta.cfg"
if [ ! -x "$java" ] || [ ! -f "$cfg" ]; then
    echo "[aot] no runtime or launcher config in $image, skipping" >&2
    [ "${TORRENTA_REQUIRE_AOT:-0}" = 1 ] && exit 1
    exit 0
fi
cache="$appdir/$cache_name"
rm -f "$cache"

# The launcher's own options, $APPDIR filled in, without the cache it is about to make; then the module.
opts=()
while IFS= read -r line; do
    line="${line%$'\r'}"
    case "$line" in
        java-options=-XX:AOTCache=*) ;;
        java-options=*) opts+=("${line#java-options=}") ;;
    esac
done < "$cfg"
opts=("${opts[@]//\$APPDIR/$appdir}")
module="$(sed -n 's/^app.mainmodule=//p' "$cfg" | tr -d '\r')"
[ -n "$module" ] || module="com.torrenta/com.torrenta.Launcher"

work="$(mktemp -d "${TMPDIR:-/tmp}/torrenta-aot.XXXXXX")"
trap 'rm -rf "$work"' EXIT

# A hung trainer must not hang the build: GNU timeout where there is one (not on stock macOS).
bounded() {
    if command -v timeout >/dev/null 2>&1; then timeout 180 "$@"; else "$@"; fi
}

# One run, on a config folder of its own: 0 when it left a cache. -Xlog:aot says what the JDK did,
# including the second JVM it starts at exit to assemble the cache (JEP 514), which is where the one
# Windows failure seen so far (exit 127, the 0.5.1 release) ended with nothing written.
train() {
    local config="$work/config-$1"
    mkdir -p "$config"
    printf '{"schema": 2, "settings": {"os.handler": false, "os.badge": false, "ui.tray": false, "updates.check": false, "os.autostart": false}}\n' \
        > "$config/settings.json"
    local config_arg="$config"
    command -v cygpath >/dev/null 2>&1 && config_arg="$(cygpath -w "$config")"
    local run=("$java" "-XX:AOTCacheOutput=$cache" -Xlog:aot "${opts[@]}"
        "-Dtorrenta.startupMarks=$config_arg/marks.txt" -m "$module" --new-instance --config-dir "$config_arg")
    rm -f "$cache"
    if [ "$(uname -s)" = Linux ] && [ -z "${DISPLAY:-}" ] && command -v xvfb-run >/dev/null 2>&1; then
        bounded xvfb-run -a "${run[@]}" > "$work/train-$1.log" 2>&1
    else
        bounded "${run[@]}" > "$work/train-$1.log" 2>&1
    fi
    status=$?
    [ -s "$cache" ]
}

echo "[aot] training -> $cache"
# A second try before giving up: the failure seen so far was once in about twenty-five runs.
for attempt in 1 2; do
    if train "$attempt"; then
        echo "[aot] cache written: $(du -h "$cache" | cut -f1) (trainer exit $status, attempt $attempt)"
        exit 0
    fi
    echo "::warning::[aot] attempt $attempt left no cache (trainer exit $status)" >&2
    tail -60 "$work/train-$attempt.log" >&2
done
echo "::warning::[aot] no cache produced; the app will start uncached" >&2
if [ "${TORRENTA_REQUIRE_AOT:-0}" = 1 ]; then
    echo "[aot] TORRENTA_REQUIRE_AOT=1: failing the build" >&2
    exit 1
fi
exit 0
