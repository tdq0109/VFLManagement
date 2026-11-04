#!/usr/bin/env bash
# Nạp dữ liệu từ production (Supabase) vào DB test trên VPS.
#
#   ./nap-du-lieu-tu-production.sh                 chỉ dữ liệu CẤU HÌNH (mặc định), hỏi xác nhận rồi chạy
#   ./nap-du-lieu-tu-production.sh --tat-ca        chép TOÀN BỘ dữ liệu production (gồm cả khách, lead, hợp đồng,
#                                                  tiền, nhật ký…). Chỉ chạy khi DB test và production cùng phiên bản
#                                                  migration — lệch thì dừng, không xoá gì.
#   thêm -y                                        không hỏi
#
# Chế độ mặc định:
# Chép: doanh nghiệp, CLB + giờ mở cửa, tài khoản + nhân viên + vai trò + phân quyền, sản phẩm + phiên bản giá
#       + quyền lợi, khuyến mãi, voucher (đợt), danh mục nguồn khách / loại dịch vụ / kết quả tập thử, luật Lịch PT,
#       mẫu ca, phòng tập. Tài khoản test đăng nhập bằng đúng mật khẩu như production.
# KHÔNG chép: khách, lead, hội viên, hợp đồng, đơn, tiền, phiếu thu, gói đã bán, lịch PT, chat, nhật ký…
#
# DB test bị XOÁ SẠCH dữ liệu trước khi nạp (giữ lịch sử migration flyway_schema_history), rồi khởi động lại
# backend test. Chỉ ĐỌC từ production (pg_dump), không ghi gì lên Supabase.
#
# Chạy trong /opt/vfl-test. Lấy thông tin kết nối Supabase từ /opt/vfl/.env (đổi bằng PROD_ENV=...).
set -euo pipefail

cd "$(dirname "$0")"

YES=0
TAT_CA=0
for a in "$@"; do
  case "$a" in
    -y) YES=1 ;;
    --tat-ca) TAT_CA=1 ;;
    *) printf 'Tham số không hiểu: %s (dùng -y, --tat-ca)\n' "$a" >&2; exit 2 ;;
  esac
done

PROD_ENV=${PROD_ENV:-/opt/vfl/.env}
DB_SVC=vfl-test-db
BE_SVC=vfl-test-backend

log() { printf '[nap-du-lieu %s] %s\n' "$(date '+%H:%M:%S')" "$*"; }
die() { log "LỖI: $*"; exit 1; }

[ -f .env ] || die "Không thấy $PWD/.env — đây phải là thư mục bản test (/opt/vfl-test)."
[ -f "$PROD_ENV" ] || die "Không thấy $PROD_ENV (thông tin kết nối Supabase của production)."
[ "$(realpath "$PROD_ENV")" != "$(realpath .env)" ] || die "PROD_ENV đang trỏ vào chính .env của bản test."

env_get() {
  local line
  line=$(grep -E "^[[:space:]]*$1=" "$2" | tail -n1 || true)
  line=${line#*=}
  line=${line%\"}; line=${line#\"}
  line=${line%\'}; line=${line#\'}
  printf '%s' "$line"
}

URL=$(env_get CRM_DB_URL "$PROD_ENV")
PROD_USER=$(env_get CRM_DB_USERNAME "$PROD_ENV")
PROD_PASS=$(env_get CRM_DB_PASSWORD "$PROD_ENV")
[ -n "$URL" ] && [ -n "$PROD_USER" ] && [ -n "$PROD_PASS" ] || die "Thiếu CRM_DB_URL / CRM_DB_USERNAME / CRM_DB_PASSWORD trong $PROD_ENV."

# jdbc:postgresql://host:port/db?sslmode=require → host, port, db
hpd=${URL#jdbc:postgresql://}
hpd=${hpd%%\?*}
PROD_HOST=${hpd%%[:/]*}
rest=${hpd#"$PROD_HOST"}
PROD_PORT=5432
if [ "${rest#:}" != "$rest" ]; then rest=${rest#:}; PROD_PORT=${rest%%/*}; rest=${rest#"$PROD_PORT"}; fi
PROD_DB=${rest#/}
PROD_DB=${PROD_DB:-postgres}
case "$PROD_HOST" in
  vfl-test-db|localhost|127.*) die "CRM_DB_URL trong $PROD_ENV trỏ vào $PROD_HOST — không phải Supabase production." ;;
esac

# Bảng cấu hình được chép (thiếu bảng nào trên production thì bỏ qua).
BANG=(
  tenants branches branch_operating_hours
  departments employees users app_roles permissions app_role_permissions tenant_user_roles user_branch_roles
  job_roles employee_job_roles shift_templates staff_pro_skills compensation_terms kpi_targets
  service_types spaces products product_versions plan_benefits plan_branch_access
  promotions promotion_products promotion_branches voucher_campaigns voucher_campaign_products
  lead_sources source_details trial_outcomes pt_booking_policies notification_rules class_categories
)

log "Nguồn (chỉ đọc): $PROD_USER@$PROD_HOST:$PROD_PORT/$PROD_DB"
if [ "$TAT_CA" = 1 ]; then
  log "Chế độ: TOÀN BỘ dữ liệu production (gồm khách, lead, hợp đồng, tiền, nhật ký)."
else
  log "Chế độ: chỉ dữ liệu cấu hình."
fi
log "Đích: DB test (dịch vụ $DB_SVC, database vfl_test) — dữ liệu hiện có sẽ bị XOÁ SẠCH."
if [ "$YES" != 1 ]; then
  read -r -p "Gõ 'nap' để tiếp tục: " ok
  [ "$ok" = "nap" ] || die "Đã huỷ."
fi

docker compose up -d "$DB_SVC" >/dev/null
for _ in $(seq 1 30); do
  docker compose exec -T "$DB_SVC" pg_isready -U postgres -d vfl_test >/dev/null 2>&1 && break
  sleep 2
done
docker compose exec -T "$DB_SVC" psql -U postgres -d vfl_test -tAc \
  "select count(*) from information_schema.tables where table_schema='public' and table_name='flyway_schema_history'" \
  | grep -qx 1 || die "DB test chưa có schema — deploy bản test một lần (backend tự chạy Flyway) rồi chạy lại script."

PB_SQL="select array_to_string(max(string_to_array(version, '.')::int[]), '.') from flyway_schema_history where success and version is not null"
if [ "$TAT_CA" = 1 ]; then
  # Chép mọi bảng: hai bên phải cùng phiên bản migration, nếu không cột / bảng lệch nhau sẽ nạp sai.
  PB_TEST=$(docker compose exec -T "$DB_SVC" psql -U postgres -d vfl_test -tAc "$PB_SQL")
  PB_PROD=$(docker compose exec -T \
    -e PGPASSWORD="$PROD_PASS" -e PGSSLMODE=require -e PGCONNECT_TIMEOUT=20 \
    "$DB_SVC" psql -h "$PROD_HOST" -p "$PROD_PORT" -U "$PROD_USER" -d "$PROD_DB" -tAc "$PB_SQL")
  log "Phiên bản migration: production V$PB_PROD, test V$PB_TEST"
  [ -n "$PB_PROD" ] && [ "$PB_PROD" = "$PB_TEST" ] \
    || die "Lệch phiên bản migration (production V$PB_PROD ≠ test V$PB_TEST) — chạy migration cho bên thấp hơn rồi chạy lại. Chưa xoá gì."
  args=(--schema=public --exclude-table=public.flyway_schema_history)
  # Dump có sẵn lệnh setval cho mọi sequence (kể cả mã khách) theo production.
  RESET_MA_KH=""
else
  args=()
  for t in "${BANG[@]}"; do args+=(-t "public.$t"); done
  RESET_MA_KH="IF to_regclass('public.customer_code_seq') IS NOT NULL THEN PERFORM setval('public.customer_code_seq', 1, false); END IF;"
fi

TMP=/tmp/prod_cau_hinh.sql
log "Đọc dữ liệu từ production…"
docker compose exec -T \
  -e PGPASSWORD="$PROD_PASS" -e PGSSLMODE=require -e PGCONNECT_TIMEOUT=20 \
  "$DB_SVC" sh -c "pg_dump -h '$PROD_HOST' -p '$PROD_PORT' -U '$PROD_USER' -d '$PROD_DB' \
      --data-only --no-owner --no-privileges --no-comments $(printf "'%s' " "${args[@]}") > $TMP"

log "Dừng backend test trong lúc nạp…"
docker compose stop "$BE_SVC" >/dev/null || true

log "Xoá dữ liệu cũ và nạp…"
docker compose exec -T "$DB_SVC" psql -U postgres -d vfl_test -v ON_ERROR_STOP=1 -q -o /dev/null <<SQL
SET client_min_messages = warning;
BEGIN;
-- replica: bỏ qua trigger + khoá ngoại khi nạp theo thứ tự bất kỳ (dữ liệu nguồn vốn đã nhất quán).
SET session_replication_role = replica;
DO \$\$
DECLARE r record;
BEGIN
  FOR r IN SELECT tablename FROM pg_tables
            WHERE schemaname = 'public' AND tablename NOT IN ('flyway_schema_history', 'audit_logs') LOOP
    EXECUTE format('TRUNCATE TABLE public.%I CASCADE', r.tablename);
  END LOOP;
  DELETE FROM public.audit_logs;
END \$\$;
\i $TMP
SET session_replication_role = origin;
-- Đưa mọi sequence của cột id về sau giá trị lớn nhất đang có (bảng trống → bắt đầu lại từ 1).
DO \$\$
DECLARE r record; mx bigint;
BEGIN
  FOR r IN SELECT c.table_name, c.column_name, pg_get_serial_sequence(format('public.%I', c.table_name), c.column_name) AS seq
             FROM information_schema.columns c
            WHERE c.table_schema = 'public'
              AND pg_get_serial_sequence(format('public.%I', c.table_name), c.column_name) IS NOT NULL LOOP
    EXECUTE format('SELECT max(%I) FROM public.%I', r.column_name, r.table_name) INTO mx;
    IF mx IS NULL THEN PERFORM setval(r.seq, 1, false); ELSE PERFORM setval(r.seq, mx, true); END IF;
  END LOOP;
  $RESET_MA_KH
END \$\$;
COMMIT;
SQL
docker compose exec -T "$DB_SVC" rm -f "$TMP"

log "Khởi động lại backend test…"
docker compose up -d "$BE_SVC" >/dev/null
docker compose exec -T "$DB_SVC" psql -U postgres -d vfl_test -tA -F '|' -c \
  "select 'tài khoản', count(*) from users union all select 'sản phẩm', count(*) from products
   union all select 'phiên bản giá', count(*) from product_versions union all select 'CLB', count(*) from branches
   union all select 'khách', count(*) from customers union all select 'lead', count(*) from leads
   union all select 'hợp đồng', count(*) from contracts union all select 'thanh toán', count(*) from payments" \
  | while IFS='|' read -r ten so; do log "  $ten: $so"; done
log "Xong. Backend cần ~1–2 phút để lên lại: https://test.vfl.vn"
