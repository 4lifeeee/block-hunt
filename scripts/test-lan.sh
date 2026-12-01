#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
gradle_args=(--console=plain)
if [[ $# -gt 0 ]]; then
    gradle_args+=("-PqaRandomAllJar=$1")
fi

previous_run=$(mktemp -d)
for marker in run/qa-host/lan-port run/qa-host/first-goals run/qa-host/late-passed \
              run/qa-host/scenario-passed run/qa-host/random-all-passed run/qa-guest/guest-passed; do
    if [[ -f "$marker" ]]; then
        mv "$marker" "$previous_run/"
    fi
done

./gradlew "${gradle_args[@]}" integrationTestClasses configureClientLaunch

./gradlew "${gradle_args[@]}" runQaHost &
host_pid=$!
./gradlew "${gradle_args[@]}" runQaGuest &
guest_pid=$!
./gradlew "${gradle_args[@]}" runQaLate &
late_pid=$!
trap 'kill "$host_pid" "$guest_pid" "$late_pid" 2>/dev/null || true' INT TERM

status=0
for pid in "$host_pid" "$guest_pid" "$late_pid"; do
    wait "$pid" || status=1
done
if [[ "$status" != 0 || ! -f run/qa-host/scenario-passed || ! -f run/qa-host/late-passed || ! -f run/qa-guest/guest-passed ]]; then
    printf '%s\n' 'Block Hunt LAN test failed. See run/qa-{host,guest,late}/logs/latest.log.' >&2
    exit 1
fi
if [[ $# -gt 0 && ! -f run/qa-host/random-all-passed ]]; then
    printf '%s\n' 'Random All did not pass its test. See run/qa-host/logs/latest.log.' >&2
    exit 1
fi

printf '%s\n' 'Block Hunt LAN test passed. Captures are in run/qa-host/screenshots/ and run/qa-guest/screenshots/.'
