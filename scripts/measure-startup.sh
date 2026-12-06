#!/usr/bin/env bash
# Measures how long Torrenta takes to start (Pauta PERF-19): several cold launches, each on a fresh
# config folder, and the median of each phase mark the app records (StartupMarks: main, prepared,
# window, first-paint), in milliseconds from the process's start. Each run writes its marks through
# -Dtorrenta.startupMarks=<file> and quits after its first frame. Linux without a display runs under
# xvfb-run. A change to the start-up path quotes these numbers in its pull request (PERF-18).
#
# Usage: measure-startup.sh [launcher] [runs]   (runs: 5 by default)
#   scripts/measure-startup.sh target/dist/Torrenta/bin/Torrenta 7
# A packaged launcher only: scripts/dev-run.sh execs the JVM after its Maven compile, so the process,
# which the marks count from, began with the build.
set -euo pipefail

cd "$(dirname "$0")/.."
launcher="${1:-target/dist/Torrenta/bin/Torrenta}"
runs="${2:-5}"
[ -x "$launcher" ] || { echo "no launcher at $launcher; build one: ./mvnw clean -Pdist -DskipTests package" >&2; exit 1; }
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

display=()
if [ "$(uname -s)" = "Linux" ] && [ -z "${DISPLAY:-}" ] && [ -z "${WAYLAND_DISPLAY:-}" ]; then
    command -v xvfb-run >/dev/null || { echo "no display and no xvfb-run" >&2; exit 1; }
    display=(xvfb-run -a)
fi

for i in $(seq "$runs"); do
    config="$work/config-$i"
    mkdir -p "$config"
    # Nothing that reaches outside the run: no desktop handler, tray, badge, update check or autostart.
    printf '{"schema": 2, "settings": {"os.handler": false, "os.badge": false, "ui.tray": false, "updates.check": false}}\n' \
        > "$config/settings.json"
    marks="$work/marks-$i.txt"
    JAVA_TOOL_OPTIONS="-Dtorrenta.startupMarks=$marks" "${display[@]}" "$launcher" --config-dir "$config" \
        > "$work/run-$i.log" 2>&1 || true
    [ -s "$marks" ] || { echo "run $i wrote no marks; its output:" >&2; cat "$work/run-$i.log" >&2; exit 1; }
done

echo "Median of $runs cold starts (ms from the process's start):"
for phase in main prepared window first-paint; do
    cat "$work"/marks-*.txt | awk -v p="$phase" '$1 == p { print $2 }' | sort -n |
        awk -v p="$phase" '{ v[NR] = $1 } END {
            if (NR == 0) exit
            m = (NR % 2) ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2
            printf "  %-12s %6d\n", p, m
        }'
done
