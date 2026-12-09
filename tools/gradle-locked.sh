#!/usr/bin/env bash
# Runs ./gradlew while holding a project-wide lock, so only one Gradle run is active at a time
# (docs/architektur.md 2.8). Usage: NCK_PACKAGE=AP-12 bash tools/gradle-locked.sh :core:test
#
# Lock: the directory .gradle-lock/ in the project root. mkdir is atomic, so whoever creates it
# owns the lock. The owner writes .gradle-lock/owner (PID, start time in seconds, package label).
# Exit codes: the exit code of Gradle, or 75 when the lock could not be taken within 60 minutes.

set -u

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOCK_DIR="$ROOT/.gradle-lock"
OWNER_FILE="$LOCK_DIR/owner"
LABEL="${NCK_PACKAGE:-unknown}"

STALE_AFTER_SECONDS=$((45 * 60))
GIVE_UP_AFTER_SECONDS=$((60 * 60))
RETRY_SECONDS=5
REPORT_EVERY_SECONDS=60

HAVE_LOCK=0

now() { date +%s; }

# Reads the owner file into OWNER_PID, OWNER_START and OWNER_LABEL (empty when unreadable).
read_owner() {
    OWNER_PID=""
    OWNER_START=""
    OWNER_LABEL=""
    if [ -f "$OWNER_FILE" ]; then
        read -r OWNER_PID OWNER_START OWNER_LABEL < "$OWNER_FILE" || true
    fi
}

release_lock() {
    if [ "$HAVE_LOCK" -eq 1 ]; then
        HAVE_LOCK=0
        rm -rf "$LOCK_DIR"
    fi
}

GRADLE_PID=""

# On INT and TERM the signal is passed on to Gradle and the lock is kept until Gradle has ended,
# so a second run can never overlap with a Gradle that is still shutting down. The EXIT trap then
# removes the lock (normal end, exit calls and the two signals).
forward_signal() {
    local code="$1"
    if [ -n "$GRADLE_PID" ]; then
        kill -TERM "$GRADLE_PID" 2>/dev/null
        wait "$GRADLE_PID" 2>/dev/null
    fi
    exit "$code"
}

trap release_lock EXIT
trap 'forward_signal 130' INT
trap 'forward_signal 143' TERM

# True when the current lock has no live owner or is older than STALE_AFTER_SECONDS.
lock_is_stale() {
    read_owner
    if [ -z "$OWNER_PID" ] || [ -z "$OWNER_START" ]; then
        # The owner file is written right after mkdir. Give a starting owner a moment, then judge
        # by the age of the directory itself.
        sleep 1
        read_owner
        if [ -z "$OWNER_PID" ] || [ -z "$OWNER_START" ]; then
            local dir_time
            dir_time="$(stat -c %Y "$LOCK_DIR" 2>/dev/null || echo 0)"
            [ $(( $(now) - dir_time )) -gt 60 ]
            return
        fi
    fi
    if ! kill -0 "$OWNER_PID" 2>/dev/null; then
        return 0
    fi
    [ $(( $(now) - OWNER_START )) -gt "$STALE_AFTER_SECONDS" ]
}

# Removes an orphaned lock. The directory is renamed first (atomic), so only one waiter wins.
remove_stale_lock() {
    local before="$OWNER_PID $OWNER_START $OWNER_LABEL"
    local trash="$ROOT/.gradle-lock.stale.$$"
    if mv "$LOCK_DIR" "$trash" 2>/dev/null; then
        # If the lock was replaced by a live owner between the check and the rename, put it back.
        local after=""
        [ -f "$trash/owner" ] && after="$(cat "$trash/owner")"
        if [ -n "$after" ] && [ "$after" != "$before" ]; then
            mv "$trash" "$LOCK_DIR" 2>/dev/null || rm -rf "$trash"
        else
            rm -rf "$trash"
            echo "gradle-locked: removed orphaned lock of '${before}'" >&2
        fi
    fi
}

start="$(now)"
last_report="$start"
while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    if lock_is_stale; then
        remove_stale_lock
        continue
    fi
    current="$(now)"
    if [ $((current - start)) -ge "$GIVE_UP_AFTER_SECONDS" ]; then
        read_owner
        echo "gradle-locked: gave up after 60 minutes, lock still held by '${OWNER_LABEL:-unknown}' (pid ${OWNER_PID:-?}). Not starting Gradle." >&2
        exit 75
    fi
    if [ $((current - last_report)) -ge "$REPORT_EVERY_SECONDS" ]; then
        read_owner
        echo "gradle-locked: '$LABEL' waits for '${OWNER_LABEL:-unknown}' (pid ${OWNER_PID:-?}), waited $(( (current - start) / 60 )) min" >&2
        last_report="$current"
    fi
    sleep "$RETRY_SECONDS"
done

HAVE_LOCK=1
printf '%s %s %s\n' "$$" "$(now)" "$LABEL" > "$OWNER_FILE"

cd "$ROOT" || exit 1
# The existing daemon is reused: no --no-daemon, same gradle.properties.
./gradlew "$@" &
GRADLE_PID=$!
wait "$GRADLE_PID"
status=$?
GRADLE_PID=""
exit "$status"
