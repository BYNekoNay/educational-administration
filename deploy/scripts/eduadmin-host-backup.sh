#!/usr/bin/env bash
# Host（systemd + 宿主机 MySQL）部署的每日备份脚本。
#
# 适用：后端以 systemd 服务 eduadmin 运行、MySQL 直接装在主机上（非 Docker Compose）。
# 产物：/opt/eduadmin/backup/eduadmin-db-<UTC时间>.sql.gz（含 sha256），
#       若存在上传目录则同时归档 eduadmin-uploads-<UTC时间>.tar.gz。
# 日志：默认 /var/log/eduadmin/backup.log；失败时写 ALERT 日志并可选回调 webhook。
#
# 可通过环境变量覆盖：
#   EDUADMIN_BACKUP_DIR / EDUADMIN_DB_NAME / EDUADMIN_BACKUP_RETENTION
#   EDUADMIN_ENV_FILE / EDUADMIN_UPLOADS_DIR / EDUADMIN_BACKUP_LOG
#   EDUADMIN_ALERT_WEBHOOK（接收 POST JSON {"text": "..."} 的告警地址）
set -euo pipefail
umask 077

BACKUP_DIR="${EDUADMIN_BACKUP_DIR:-/opt/eduadmin/backup}"
DB_NAME="${EDUADMIN_DB_NAME:-edu_admin}"
RETENTION="${EDUADMIN_BACKUP_RETENTION:-14}"
ENV_FILE="${EDUADMIN_ENV_FILE:-/etc/eduadmin/eduadmin.env}"
UPLOADS_DIR="${EDUADMIN_UPLOADS_DIR:-/opt/eduadmin/uploads}"
LOG_FILE="${EDUADMIN_BACKUP_LOG:-/var/log/eduadmin/backup.log}"
ALERT_WEBHOOK="${EDUADMIN_ALERT_WEBHOOK:-}"

mkdir -p -- "$BACKUP_DIR" "$(dirname -- "$LOG_FILE")"
chmod 700 "$BACKUP_DIR"

log() {
  printf '%s [%s] %s\n' "$(date '+%F %T')" "$1" "$2" | tee -a "$LOG_FILE" >&2
}

alert() {
  log ALERT "$1"
  logger -t eduadmin-backup "ALERT: $1" 2>/dev/null || true
  if [[ -n "$ALERT_WEBHOOK" ]]; then
    curl -fsS -m 10 -H 'Content-Type: application/json' \
      -d "{\"text\":\"[eduadmin-backup] $1\"}" "$ALERT_WEBHOOK" >/dev/null 2>&1 \
      || log ALERT "告警 webhook 发送失败"
  fi
}

die() {
  alert "$1"
  exit 1
}

trap 'alert "备份异常退出（line $LINENO）"' ERR

command -v mysqldump >/dev/null 2>&1 || die "未找到 mysqldump，请先安装 mysql-client"
command -v gzip >/dev/null 2>&1 || die "未找到 gzip"

# 复用 systemd 环境文件中的数据库账号；没有密码时回退本机 root（auth_socket）。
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

timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
db_file="$BACKUP_DIR/eduadmin-db-$timestamp.sql.gz"
db_tmp="$db_file.tmp.$$"

log INFO "开始备份数据库 $DB_NAME → $db_file"
set +e
mysqldump "${MYSQL_ARGS[@]}" \
  --single-transaction --quick --no-tablespaces --set-gtid-purged=OFF \
  --routines --events --triggers --hex-blob \
  --default-character-set=utf8mb4 \
  "$DB_NAME" | gzip -9 > "$db_tmp"
pipe_status=("${PIPESTATUS[@]}")
set -e
if (( pipe_status[0] != 0 || pipe_status[1] != 0 )); then
  rm -f -- "$db_tmp"
  die "mysqldump 执行失败（mysqldump=${pipe_status[0]}, gzip=${pipe_status[1]}）"
fi
gzip -t "$db_tmp" || { rm -f -- "$db_tmp"; die "备份文件 gzip 完整性校验失败"; }
mv -- "$db_tmp" "$db_file"
(cd "$BACKUP_DIR" && sha256sum "$(basename -- "$db_file")" > "$(basename -- "$db_file").sha256")
log INFO "数据库备份完成：$db_file ($(du -h -- "$db_file" | cut -f1))"

if [[ -d "$UPLOADS_DIR" ]]; then
  uploads_file="$BACKUP_DIR/eduadmin-uploads-$timestamp.tar.gz"
  log INFO "开始备份上传目录 $UPLOADS_DIR"
  tar -czf "$uploads_file" -C "$UPLOADS_DIR" . || die "上传目录归档失败"
  (cd "$BACKUP_DIR" && sha256sum "$(basename -- "$uploads_file")" > "$(basename -- "$uploads_file").sha256")
  log INFO "上传文件备份完成：$uploads_file"
else
  log INFO "上传目录不存在，跳过文件备份：$UPLOADS_DIR"
fi

# 只保留最近 N 份（按修改时间倒序），同时清理对应 .sha256
prune() {
  local pattern="$1" keep="$2" file
  local -a files=()
  while IFS= read -r file; do
    files+=("$file")
  done < <(ls -1t "$BACKUP_DIR"/$pattern 2>/dev/null || true)
  local i
  for ((i = keep; i < ${#files[@]}; i++)); do
    rm -f -- "${files[$i]}" "${files[$i]}.sha256"
    log INFO "清理过期备份：${files[$i]}"
  done
}
prune 'eduadmin-db-*.sql.gz' "$RETENTION"
prune 'eduadmin-uploads-*.tar.gz' "$RETENTION"

log INFO "备份任务完成（保留最近 $RETENTION 份）"
