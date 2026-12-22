#!/usr/bin/env bash
# Runs ./gradlew with the given arguments and runs it again (at most 3 attempts) when it failed on
# a known transient network error while downloading from Maven Central or the plugin portal.
# Any other failure (compile error, failing test, lint) fails at once, so real problems are not hidden.
#
# Usage: bash scripts/gradle-retry.sh <gradle arguments>
set -u

max_attempts=3
# Patterns of transient download errors seen in CI (rate limiting, plugin resolution, timeouts).
transient='Received status code 429|Could not resolve plugin artifact|Could not GET .*(Read timed out|Connection reset|Received status code 5[0-9][0-9])|Could not HEAD .*(Read timed out|Connection reset|Received status code 5[0-9][0-9])|Premature end of Content-Length'

log="$(mktemp)"
trap 'rm -f "$log"' EXIT

attempt=1
while true; do
  ./gradlew "$@" 2>&1 | tee "$log"
  status="${PIPESTATUS[0]}"
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  if [ "$attempt" -ge "$max_attempts" ] || ! grep -Eqi "$transient" "$log"; then
    exit "$status"
  fi
  wait_seconds=$((attempt * 30))
  echo "::warning::Gradle failed on a transient download error (attempt $attempt of $max_attempts). Retrying in ${wait_seconds}s."
  sleep "$wait_seconds"
  attempt=$((attempt + 1))
done
