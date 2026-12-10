#!/usr/bin/env bash
# Host 部署的恢复与恢复演练脚本。
#
# 用法：
#   eduadmin-host-restore.sh --drill /opt/eduadmin/backup/eduadmin-db-YYYYMMDDTHHMMSSZ.sql.gz
#       在宿主机 MySQL 上创建临时库导入并跑断言，结束后自动删库，不影响生产库。
#   RESTORE_TARGET=production eduadmin-host-restore.sh --yes /opt/.../eduadmin-db-xxx.sql.gz
#       停止 systemd 服务 → 覆盖生产库 → 重启服务；必须显式确认。
#
# 备份文件同目录存在 .sha256 时会先校验完整性。
set -euo pipefail
umask 077

ENV_FILE="${EDUADMIN_ENV_FILE:-/etc/eduadmin/eduadmin.env}"
LOG_FILE="${EDUADMIN_BACKUP_LOG:-/var/log/eduadmin/backup.log}"
DB_NAME="${EDUADMIN_DB_NAME:-edu_admin}"
SERVICE="${EDUADMIN_SERVICE:-eduadmin}"

mkdir -p -- "$(dirname -- "$LOG_FILE")"

log() {
  printf '%s [%s] %s\n' "$(date '+%F %T')" "$1" "$2" | tee -a "$LOG_FILE" >&2
}

die() {
  log ERROR "$1"
  logger -t eduadmin-restore "ERROR: $1" 2>/dev/null || true
  exit 1
}

mode="production"
assume_yes=0
dump_file=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --drill) mode="drill"; shift ;;
    --yes) assume_yes=1; shift ;;
    -h|--help) sed -n '2,15p' "$0"; exit 0 ;;
    *) dump_file="$1"; shift ;;
  esac
done

[[ -n "$dump_file" ]] || die "用法：$0 [--drill] [--yes] <eduadmin-db-*.sql.gz>"
[[ -f "$dump_file" ]] || die "备份文件不存在：$dump_file"

if [[ -f "$dump_file.sha256" ]]; then
  (cd "$(dirname -- "$dump_file")" && sha256sum -c --status "$(basename -- "$dump_file").sha256") \
    || die "备份文件 sha256 校验失败：$dump_file"
  log INFO "sha256 校验通过：$dump_file"
fi

command -v mysql >/dev/null 2>&1 || die "未找到 mysql 客户端"
command -v gzip >/dev/null 2>&1 || die "未找到 gzip"

if [[ -f "$ENV_FILE" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
fi
DB_USER="${EDUADMIN_DB_USER:-${SPRING_DATASOURCE_USERNAME:-root}}"
DB_PASSWORD="${EDUADMIN_DB_PASSWORD:-${DB_PASSWORD:-${SPRING_DATASOURCE_PASSWORD:-}}}"
DB_HOST="${EDUADMIN_DB_HOST:-127.0.0.1}"
DB_PORT="${EDUADMIN_DB_PORT:-3306}"

MYSQL_ARGS=()
if [[ -n "$DB_PASSWORD" ]]; then
  export MYSQL_PWD="$DB_PASSWORD"
  MYSQL_ARGS=(-h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER")
else
  MYSQL_ARGS=(-u "$DB_USER")
fi

# 恢复演练需要 CREATE/DROP DATABASE 权限，业务账号通常没有；
# 演练以 root 身份运行且不触碰生产库，因此改用本机 root（socket）执行。
if [[ "$mode" == "drill" && "$EUID" -eq 0 ]]; then
  unset MYSQL_PWD || true
  MYSQL_ARGS=(-u root)
fi

run_sql() {
  mysql "${MYSQL_ARGS[@]}" --batch --skip-column-names -e "$1"
}

if [[ "$mode" == "drill" ]]; then
  drill_db="edu_admin_drill_$(date +%s)"
  cleanup() { mysql "${MYSQL_ARGS[@]}" -e "DROP DATABASE IF EXISTS \`$drill_db\`" >/dev/null 2>&1 || true; }
  trap cleanup EXIT

  log INFO "恢复演练开始：$dump_file → 临时库 $drill_db"
  run_sql "CREATE DATABASE \`$drill_db\` DEFAULT CHARACTER SET utf8mb4" \
    || die "创建演练临时库失败"
  gunzip -c "$dump_file" | mysql "${MYSQL_ARGS[@]}" "$drill_db" \
    || die "导入演练临时库失败"

  assert_sql() {
    local label="$1" query="$2" result
    result="$(run_sql "$query")" || die "$label 断言查询执行失败"
    [[ "$result" == "1" ]] || die "$label 断言失败（期望 1，实际 ${result:-空}）"
    log INFO "$label 断言通过"
  }
  assert_sql "登录账号可用" \
    "SELECT IF(COUNT(*) > 0 AND COALESCE(SUM(password NOT LIKE '\$2%'), 0) = 0, 1, 0) FROM \`$drill_db\`.\`user\` WHERE status = 1 AND is_deleted = 0;"
  assert_sql "课时余额合法" \
    "SELECT IF(COALESCE(SUM(remaining_lessons < 0 OR remaining_lessons > total_lessons), 0) = 0, 1, 0) FROM \`$drill_db\`.\`lesson_account\` WHERE is_deleted = 0;"
  assert_sql "退费关联完整" \
    "SELECT IF(COALESCE(SUM(r.amount <= 0 OR r.lesson_count <= 0 OR p.id IS NULL OR e.id IS NULL), 0) = 0, 1, 0) FROM \`$drill_db\`.\`refund_record\` r LEFT JOIN \`$drill_db\`.\`payment_record\` p ON p.id = r.payment_record_id LEFT JOIN \`$drill_db\`.\`enrollment\` e ON e.id = r.enrollment_id WHERE r.is_deleted = 0;"

  log INFO "恢复演练通过（临时库已删除，生产库未受影响）"
  exit 0
fi

[[ "${RESTORE_TARGET:-deny}" == "production" ]] \
  || die "生产恢复默认禁用；请以 RESTORE_TARGET=production 显式执行"
confirmation="RESTORE $DB_NAME FROM $(basename -- "$dump_file")"
if (( ! assume_yes )); then
  printf '将覆盖生产库 %s，输入下面整句确认：\n%s\n' "$DB_NAME" "$confirmation" >&2
  IFS= read -r answer || die "未读取到确认信息"
  [[ "$answer" == "$confirmation" ]] || die "确认语句不匹配，未做任何修改"
fi

log INFO "停止服务 $SERVICE"
systemctl stop "$SERVICE" || die "停止服务失败"

log INFO "导入备份到生产库 $DB_NAME"
if ! gunzip -c "$dump_file" | mysql "${MYSQL_ARGS[@]}" "$DB_NAME"; then
  log ERROR "数据库导入失败，服务保持停止，请按 runbook 排查后手动启动"
  exit 1
fi

log INFO "启动服务 $SERVICE"
systemctl start "$SERVICE" || die "服务启动失败，请立即人工检查"
log INFO "恢复完成：$dump_file"
log INFO "提示：数据库结构不会自动回滚到旧版本，请验证关键业务后再放量"
