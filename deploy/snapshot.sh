#!/usr/bin/env bash
set -euo pipefail
umask 077

usage() {
  printf '%s\n' '用法：deploy/snapshot.sh {create|verify|restore} <备份批次目录>' >&2
  exit 2
}

fail() {
  printf '%s\n' "$1" >&2
  exit 1
}

db_name() {
  [[ "$1" =~ ^[A-Za-z0-9_]{1,64}$ ]] || fail '数据库名须由字母、数字或下划线组成'
}

verify_batch() {
  (
    cd "$batch"
    local expected=$'db.sql\nprivate-files.tar.gz\nsource-db'
    [[ "$(awk '{print $2}' checksums.sha256)" == "$expected" ]] || fail '备份清单缺少批次文件'
    sha256 -c checksums.sha256
    grep -Eq '^-- CHANGE (REPLICATION SOURCE|MASTER) TO ' db.sql ||
      fail '备份缺少二进制日志位置'
  )
}

sha256() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$@"
  else
    shasum -a 256 "$@"
  fi
}

create_batch() {
  local database="${PRD_DB_NAME:-prdmanage}"
  db_name "$database"
  : "${PRD_FILES_ROOT:?请配置源私有文件目录}"
  : "${PRD_SNAPSHOT_USER:?请配置备份账号}"
  : "${PRD_SNAPSHOT_PASSWORD:?请配置备份账号密码}"
  [[ -d "$PRD_FILES_ROOT" ]] || fail '源私有文件目录不存在'
  [[ ! -e "$batch" ]] || fail '备份批次目录已经存在'
  local source_directory batch_parent
  source_directory=$(cd "$PRD_FILES_ROOT" && pwd -P)
  batch_parent=$(cd "$(dirname "$batch")" && pwd -P)
  [[ "$batch_parent/" != "$source_directory/"* ]] || fail '备份批次目录须位于私有文件目录之外'
  mkdir -- "$batch"
  trap 'rm -f -- "$batch/db.sql" "$batch/private-files.tar.gz" "$batch/source-db" "$batch/checksums.sha256"; rmdir -- "$batch" || true' EXIT
  MYSQL_PWD="$PRD_SNAPSHOT_PASSWORD" "${PRD_MYSQLDUMP_BIN:-mysqldump}" --no-defaults "${connection[@]}" \
    --user="$PRD_SNAPSHOT_USER" --single-transaction --master-data=2 --set-gtid-purged=OFF \
    --hex-blob --no-tablespaces --skip-triggers --skip-add-locks --skip-add-drop-table "$database" > "$batch/db.sql"
  tar -czf "$batch/private-files.tar.gz" -C "$PRD_FILES_ROOT" .
  printf '%s\n' "$database" > "$batch/source-db"
  (cd "$batch" && sha256 db.sql private-files.tar.gz source-db > checksums.sha256)
  verify_batch
  trap - EXIT
}

mysql_restore() {
  MYSQL_PWD="$PRD_RESTORE_PASSWORD" mysql --no-defaults "${connection[@]}" \
    --user="$PRD_RESTORE_USER" --database="$PRD_RESTORE_DB_NAME" "$@"
}

restore_batch() {
  : "${PRD_RESTORE_DB_NAME:?请配置独立且为空的恢复数据库}"
  : "${PRD_RESTORE_FILES_ROOT:?请配置新的恢复文件目录}"
  : "${PRD_RESTORE_USER:?请配置目标库恢复账号}"
  : "${PRD_RESTORE_PASSWORD:?请配置目标库恢复账号密码}"
  db_name "$PRD_RESTORE_DB_NAME"
  verify_batch
  [[ "$PRD_RESTORE_DB_NAME" != "$(cat "$batch/source-db")" ]] || fail '请使用独立的恢复数据库名'
  local tables
  tables=$(mysql_restore --batch --skip-column-names --execute \
    'SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()')
  [[ "$tables" == 0 ]] || fail '恢复数据库已有表'
  tar -tzf "$batch/private-files.tar.gz" | awk '
    $0 !~ /^\.\// || $0 ~ /(^|\/)\.\.(\/|$)/ { exit 1 }' || fail '文件归档包含非法路径'
  tar -tvzf "$batch/private-files.tar.gz" | awk '
    substr($0, 1, 1) !~ /^[-d]$/ { exit 1 }' || fail '文件归档包含非普通文件'
  mkdir -- "$PRD_RESTORE_FILES_ROOT"
  tar --no-same-owner --no-same-permissions -xzf "$batch/private-files.tar.gz" -C "$PRD_RESTORE_FILES_ROOT"
  mysql_restore < "$batch/db.sql"
}

[[ $# -eq 2 ]] || usage
batch="$2"
connection=(--protocol=TCP "--host=${PRD_DB_HOST:-127.0.0.1}" "--port=${PRD_DB_PORT:-13327}")
case "$1" in
  create) create_batch ;;
  verify) verify_batch ;;
  restore) restore_batch ;;
  *) usage ;;
esac
