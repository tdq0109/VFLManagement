#!/usr/bin/env bash
# Triển khai một phiên bản lên VPS, kiểm sức khoẻ, tự quay lui nếu hỏng.
#
#   ./deploy.sh <tag>        triển khai ảnh có tag này (GitHub Actions gọi với commit SHA)
#   ./deploy.sh rollback     quay về phiên bản chạy trước đó
#   ./deploy.sh status       xem phiên bản đang chạy và trạng thái container
#
# Chạy trong thư mục chứa docker-compose.yml và .env (VPS: /opt/vfl production, /opt/vfl-test bản test).
# Migration: .env có MIGRATE_DB_USERNAME (production) thì trước khi khởi động bản mới, script kiểm
# migration còn thiếu → sao lưu DB → chạy migration lấy từ CHÍNH ảnh backend sắp lên. Lỗi thì dừng,
# bản đang chạy giữ nguyên. Không đặt (bản test: Flyway tự chạy khi backend khởi động) thì bỏ qua.
set -euo pipefail

cd "$(dirname "$0")"

ENV_FILE=.env
PREV_FILE=.previous_tag
KEEP_OLD_IMAGES=3

log() { printf '[deploy %s] %s\n' "$(date '+%H:%M:%S')" "$*"; }
die() { log "LỖI: $*"; exit 1; }

[ -f "$ENV_FILE" ] || die "Không thấy $PWD/$ENV_FILE — chép .env.example thành .env và điền."
command -v docker >/dev/null || die "Chưa cài Docker."
docker compose version >/dev/null 2>&1 || die "Chưa có Docker Compose v2 (lệnh 'docker compose')."

# Đọc một biến từ .env mà không source cả file (giá trị có thể chứa ký tự đặc biệt).
env_get() {
  local line
  line=$(grep -E "^[[:space:]]*$1=" "$ENV_FILE" | tail -n1 || true)
  line=${line#*=}
  line=${line%\"}; line=${line#\"}
  line=${line%\'}; line=${line#\'}
  printf '%s' "$line"
}

# Ghi IMAGE_TAG vào .env để `docker compose logs/ps` chạy tay vẫn đúng phiên bản.
set_tag() {
  if grep -qE '^[[:space:]]*IMAGE_TAG=' "$ENV_FILE"; then
    sed -i -E "s|^[[:space:]]*IMAGE_TAG=.*|IMAGE_TAG=$1|" "$ENV_FILE"
  else
    printf '\nIMAGE_TAG=%s\n' "$1" >> "$ENV_FILE"
  fi
}

FRONTEND_PORT=$(env_get FRONTEND_PORT); FRONTEND_PORT=${FRONTEND_PORT:-3000}
# Tên hai dịch vụ backend + frontend trong docker-compose.yml (bản test: vfl-test-backend vfl-test-frontend).
DEPLOY_SERVICES=$(env_get DEPLOY_SERVICES); DEPLOY_SERVICES=${DEPLOY_SERVICES:-backend frontend}
# shellcheck disable=SC2206  # cố ý tách theo khoảng trắng
SERVICES=($DEPLOY_SERVICES)
HEALTH_TIMEOUT=$(env_get HEALTH_TIMEOUT); HEALTH_TIMEOUT=${HEALTH_TIMEOUT:-240}
CURRENT_TAG=$(env_get IMAGE_TAG)

# Cả hệ thống sống khi web trả /api/suc-khoe với "backend":"ok"
# (web lên + gọi được backend + backend đã khởi động xong).
healthy() {
  curl -fsS --max-time 5 "http://127.0.0.1:${FRONTEND_PORT}/api/suc-khoe" 2>/dev/null \
    | grep -q '"backend":"ok"'
}

wait_healthy() {
  local waited=0
  while [ "$waited" -lt "$HEALTH_TIMEOUT" ]; do
    if healthy; then return 0; fi
    sleep 5; waited=$((waited + 5))
  done
  return 1
}

# Migration trước khi khởi động (production). Chạy SchemaMigrationRunner trong ảnh backend sắp lên, nên
# migration và code luôn cùng một commit. Tài khoản MIGRATE_* sở hữu schema; backend vẫn dùng CRM_DB_*.
run_migrations() {
  local url out pending backup_dir file uri
  url=$(env_get MIGRATE_DB_URL); url=${url:-$(env_get CRM_DB_URL)}
  MIGRATE_DB_URL=$url
  MIGRATE_DB_PASSWORD=$(env_get MIGRATE_DB_PASSWORD)
  PGPASSWORD=$MIGRATE_DB_PASSWORD
  export MIGRATE_DB_URL MIGRATE_DB_USERNAME MIGRATE_DB_PASSWORD PGPASSWORD

  log "Kiểm tra migration của $TARGET…"
  if ! out=$(migration_runner pending); then
    printf '%s\n' "$out" | tail -n 30
    log "Không kiểm được migration (ảnh cũ chưa có SchemaMigrationRunner? sai MIGRATE_* trong .env?)."
    return 1
  fi
  printf '%s\n' "$out" | grep '^pending:' || true
  pending=$(printf '%s\n' "$out" | tail -n 1)
  [[ $pending =~ ^[0-9]+$ ]] || { printf '%s\n' "$out" | tail -n 30; return 1; }
  if [ "$pending" -eq 0 ]; then
    log "Không có migration mới."
    return 0
  fi

  backup_dir=$(env_get BACKUP_DIR); backup_dir=${backup_dir:-$PWD/backup}
  mkdir -p "$backup_dir"
  file="pre-migrate-$(date '+%Y%m%d-%H%M%S')-${TARGET:0:7}.dump"
  uri=${url#jdbc:}; uri=${uri%%\?*}
  log "Có $pending migration mới — sao lưu DB vào $backup_dir/$file…"
  docker compose run --rm --no-deps -T -e PGUSER="$MIGRATE_DB_USERNAME" -e PGPASSWORD \
    db-tools pg_dump -Fc -d "$uri" -f "/backups/$file" || return 1
  [ -s "$backup_dir/$file" ] || { log "File sao lưu rỗng."; return 1; }
  # Giữ 10 bản sao lưu trước migration gần nhất.
  # shellcheck disable=SC2012  # tên file do script tự đặt, không có ký tự lạ
  ls -1t "$backup_dir"/pre-migrate-*.dump 2>/dev/null | tail -n +11 | xargs -r rm -f

  log "Chạy migration…"
  if ! out=$(migration_runner migrate); then
    printf '%s\n' "$out" | tail -n 40
    log "Migration lỗi. Sao lưu ngay trước đó: $backup_dir/$file"
    return 1
  fi
  printf '%s\n' "$out" | tail -n 1
}

migration_runner() {
  docker compose run --rm --no-deps -T \
    -e MIGRATE_DB_URL -e MIGRATE_DB_USERNAME -e MIGRATE_DB_PASSWORD \
    --entrypoint java "${SERVICES[0]}" \
    -cp /app/app.jar -Dloader.main=vn.vfl.crm.migration.SchemaMigrationRunner \
    org.springframework.boot.loader.launch.PropertiesLauncher "$1" 2>&1
}

# Không dùng --remove-orphans: container của bộ cài cũ ngoài file này (môi trường thử, db…)
# không bị xoá ngầm khi deploy.
up_with_tag() {
  set_tag "$1"
  docker compose up -d
}

# Tag đang chạy / bản trước của các bộ triển khai khác dùng chung ảnh trên máy này (PRUNE_KEEP_FROM =
# danh sách thư mục, vd bản test giữ ảnh của /opt/vfl) — không dọn mất bản production cần để quay lui.
tag_giu_them() {
  local dir dirs
  dirs=$(env_get PRUNE_KEEP_FROM)
  for dir in $dirs; do
    [ -f "$dir/.env" ] && grep -E '^[[:space:]]*IMAGE_TAG=' "$dir/.env" | tail -n1 | cut -d= -f2- | tr -d "\"'"
    [ -f "$dir/.previous_tag" ] && cat "$dir/.previous_tag"
  done
  return 0
}

prune_images() {
  local keep_a=$1 keep_b=$2 repo keep_more
  for var in BACKEND_IMAGE FRONTEND_IMAGE; do
    repo=$(env_get "$var")
    if [ -z "$repo" ]; then
      case $var in
        BACKEND_IMAGE) repo=ghcr.io/tdq0109/vflmanagement-backend ;;
        FRONTEND_IMAGE) repo=ghcr.io/tdq0109/vflmanagement-frontend ;;
      esac
    fi
    # docker image ls sắp xếp mới → cũ; giữ tag đang chạy, tag trước đó và KEEP_OLD_IMAGES bản gần nhất.
    keep_more=$(tag_giu_them | grep -v '^$' || true)
    docker image ls "$repo" --format '{{.Tag}}' \
      | grep -vx -e "$keep_a" -e "$keep_b" -e '<none>' -e legacy \
      | { if [ -n "$keep_more" ]; then grep -vxF "$keep_more"; else cat; fi; } \
      | tail -n +"$((KEEP_OLD_IMAGES + 1))" \
      | while read -r t; do docker image rm "$repo:$t" >/dev/null 2>&1 || true; done \
      || true  # grep không còn dòng nào (chưa có ảnh cũ để dọn) trả mã 1 — không phải lỗi deploy
  done
  docker image prune -f >/dev/null 2>&1 || true
}

cmd=${1:-}
case "$cmd" in
  ""|-h|--help)
    sed -n '2,10p' "$0"; exit 0 ;;
  status)
    log "Đang chạy: ${CURRENT_TAG:-<chưa có>}   Trước đó: $(cat "$PREV_FILE" 2>/dev/null || echo '<không có>')"
    docker compose ps
    if healthy; then log "Sức khoẻ: OK"; else log "Sức khoẻ: KHÔNG ổn"; fi
    exit 0 ;;
  rollback)
    TARGET=$(cat "$PREV_FILE" 2>/dev/null || true)
    [ -n "$TARGET" ] || die "Không có phiên bản trước để quay lui."
    log "Quay lui: $CURRENT_TAG → $TARGET" ;;
  *)
    TARGET=$cmd ;;
esac

log "Triển khai $TARGET (đang chạy: ${CURRENT_TAG:-<chưa có>})"

set_tag "$TARGET"
# Ảnh của tag này đã nằm sẵn trên máy (vd tag "legacy" do chuyen-sang-cd.sh gắn cho bản build tay,
# hoặc quay lui về bản cũ) thì không cần registry.
co_san_tren_may() {
  local imgs img
  imgs=$(docker compose config --images "${SERVICES[@]}" 2>/dev/null) || return 1
  [ -n "$imgs" ] || return 1
  for img in $imgs; do
    docker image inspect "$img" >/dev/null 2>&1 || return 1
  done
}

log "Kéo ảnh…"
if ! docker compose pull "${SERVICES[@]}"; then
  if co_san_tren_may; then
    log "Không kéo được từ registry nhưng ảnh $TARGET có sẵn trên máy — dùng bản trên máy."
  else
    if [ -n "$CURRENT_TAG" ]; then set_tag "$CURRENT_TAG"; fi
    die "Không kéo được ảnh $TARGET (đã đăng nhập ghcr.io chưa?)."
  fi
fi

MIGRATE_DB_USERNAME=$(env_get MIGRATE_DB_USERNAME)
if [ "$cmd" != rollback ] && [ -n "$MIGRATE_DB_USERNAME" ]; then
  if ! run_migrations; then
    if [ -n "$CURRENT_TAG" ]; then set_tag "$CURRENT_TAG"; fi
    die "Dừng trước khi khởi động $TARGET — bản ${CURRENT_TAG:-cũ} vẫn chạy, chưa đổi gì."
  fi
fi

log "Khởi động…"
up_with_tag "$TARGET"

log "Chờ hệ thống sẵn sàng (tối đa ${HEALTH_TIMEOUT}s)…"
if wait_healthy; then
  if [ -n "$CURRENT_TAG" ] && [ "$CURRENT_TAG" != "$TARGET" ]; then
    echo "$CURRENT_TAG" > "$PREV_FILE"
  fi
  prune_images "$TARGET" "$CURRENT_TAG"
  log "Xong. Đang chạy $TARGET."
  exit 0
fi

log "Phiên bản $TARGET KHÔNG lên được. Log gần nhất:"
docker compose logs --tail=80 "${SERVICES[@]}" || true

if [ -n "$CURRENT_TAG" ] && [ "$CURRENT_TAG" != "$TARGET" ]; then
  log "Tự quay lui về $CURRENT_TAG…"
  up_with_tag "$CURRENT_TAG"
  if wait_healthy; then
    log "Đã quay lui về $CURRENT_TAG — hệ thống chạy bình thường."
  else
    log "Quay lui xong nhưng hệ thống VẪN chưa ổn — kiểm tra DB / .env ngay."
  fi
else
  log "Không có phiên bản cũ để quay lui."
fi
exit 1
