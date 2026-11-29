#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 || ! -r "$1" ]]; then
  printf '%s\n' '用法：deploy/migrate.sh <后端可执行 JAR 路径>' >&2
  exit 2
fi

: "${PRD_MIGRATION_PASSWORD:?请配置独立的迁移账号密码}"
exec java -jar "$1" --migrate-only
