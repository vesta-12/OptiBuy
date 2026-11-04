#!/usr/bin/env bash
# Fails if the current branch changes, renames or deletes a Flyway migration that already exists on
# the base branch. Flyway's own validation only sees this on a database that has applied the file,
# and it does not notice a deleted newest migration at all.
#
# Usage: check-migration-immutability.sh <base-ref>   (for example origin/main)
set -euo pipefail

base="${1:?usage: check-migration-immutability.sh <base-ref>}"
dir="backend/src/main/resources/db/migration"

cd "$(git rev-parse --show-toplevel)"

# --no-renames shows a rename as delete + add, so it is caught by the D filter.
changed="$(git diff --name-status --no-renames --diff-filter=DMTU "${base}...HEAD" -- "${dir}")"

if [[ -n "${changed}" ]]; then
  echo "Merged migrations are immutable. Add a new migration instead of changing these:" >&2
  echo "${changed}" >&2
  exit 1
fi

echo "OK: no merged migration changed against ${base}."
