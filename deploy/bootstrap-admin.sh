#!/usr/bin/env bash
set +x
set -euo pipefail

if [[ $# -ne 1 || ! -f "$1" ]]; then
    printf '%s\n' 'Usage: bootstrap-admin.sh <path-to-migrated-backend.jar>' >&2
    exit 2
fi

exec java -jar "$1" --bootstrap-admin
