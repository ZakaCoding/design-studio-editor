#!/usr/bin/env bash
# Downloads the Clojure dependencies of the frontend and tries again when a
# repository refuses. On 20 Dec 2026 three runs failed on Maven Central: one
# with "429 Too Many Requests", two because a list of versions did not arrive.
# The clojure command gives up at the first failure.
#
# Run it inside the devenv image, from any directory. It also writes the
# classpath to frontend/.cpcache, so the same command later in the job needs
# no network.

set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../../frontend"

# The aliases must be the ones of `build:test` and `build:app:main`.
aliases=:dev:shadow-cljs
# Java reads the home directory from the user database, not from $HOME, and a
# GitHub container job sets $HOME to something else.
repository="$(getent passwd "$(id -u)" | cut -d: -f6)/.m2/repository"

for pause in 20 60 120 240 0; do
  if clojure -P "-M${aliases}"; then
    exit 0
  fi
  [ "$pause" -gt 0 ] || break
  # Do not let a noted refusal count as "this file does not exist".
  if [ -d "$repository" ]; then
    find "$repository" \( -name '*.lastUpdated' -o -name resolver-status.properties \) -delete
  fi
  echo "::warning::Fetching the Clojure dependencies failed, next try in ${pause} s"
  sleep "$pause"
done

echo "::error::The Clojure dependencies could not be fetched in five tries"
exit 1
