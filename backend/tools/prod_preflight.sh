#!/usr/bin/env bash
#
# Chạy tools/preflight_v6_v10.sql lên database production.
#
# ════════════════════════════════════════════════════════════════════
# CHỈ ĐỌC. Script này không chạy migration và không sửa gì.
# ════════════════════════════════════════════════════════════════════
#
#   bash tools/prod_preflight.sh              # đọc kết nối từ application.yml
#   bash tools/prod_preflight.sh > pf.txt     # lưu lại để gửi đi
#
# Thông tin kết nối lấy thẳng từ src/main/resources/application.yml nên không ai
# phải copy-paste mật khẩu ra dòng lệnh hay vào chat. Mật khẩu KHÔNG được in ra.
#
# Cần: docker (dùng image postgres:16 làm psql client) hoặc psql cài sẵn.

set -euo pipefail

cd "$(dirname "$0")/.."

CFG="src/main/resources/application.yml"
SQL="tools/preflight_v6_v10.sql"

[ -f "$CFG" ] || { echo "Không thấy $CFG"; exit 1; }
[ -f "$SQL" ] || { echo "Không thấy $SQL"; exit 1; }

# Lấy khối datasource đầu tiên (profile mặc định = production).
URL=$(sed -n '/^  datasource:/,/hikari/p' "$CFG" | sed -n 's/^ *url: *//p'      | head -1)
USR=$(sed -n '/^  datasource:/,/hikari/p' "$CFG" | sed -n 's/^ *username: *//p' | head -1)
PWD_=$(sed -n '/^  datasource:/,/hikari/p' "$CFG" | sed -n 's/^ *password: *//p' | head -1)

# jdbc:postgresql://HOST:PORT/DB?params  →  HOST / PORT / DB
NOPROTO=${URL#jdbc:postgresql://}
HOSTPORT=${NOPROTO%%/*}
HOST=${HOSTPORT%%:*}
PORT=${HOSTPORT##*:}
DBQ=${NOPROTO#*/}
DB=${DBQ%%\?*}

[ -n "$HOST" ] && [ -n "$USR" ] && [ -n "$PWD_" ] || { echo "Không đọc được kết nối từ $CFG"; exit 1; }

echo "── Đích: $USR@$HOST:$PORT/$DB"
echo "── Chỉ đọc. Không có lệnh ghi nào trong $SQL."
echo

if [ "$HOST" != "${HOST/pooler./}" ]; then
  echo "LƯU Ý: đây là connection pooler của Supabase."
  echo "       Preflight chạy qua pooler không sao, nhưng KHI CHẠY FLYWAY hãy dùng"
  echo "       kết nối TRỰC TIẾP (db.<project-ref>.supabase.co:5432). Flyway giữ một"
  echo "       advisory lock ở mức SESSION; qua pooler chế độ transaction thì lock đó"
  echo "       mất giữa chừng và hai tiến trình migrate có thể chạy chồng nhau."
  echo
fi

# Kiểm client TRƯỚC khi chạy. Bản đầu để `set -e` nuốt mất lỗi "không có docker",
# nên script thoát ngay sau phần cảnh báo và trông như đã chạy xong mà không ra gì.
# Chạy trong WSL bash là hay gặp nhất: Docker Desktop không chia sẻ vào distro đó.
if ! command -v psql >/dev/null 2>&1 && ! command -v docker >/dev/null 2>&1; then
  echo "KHÔNG tìm thấy psql lẫn docker trong PATH ($(uname -s))."
  echo
  echo "  · Đang ở WSL? Docker Desktop cần bật WSL integration cho distro này,"
  echo "    hoặc chạy bằng Git Bash / PowerShell thay vì WSL."
  echo "  · Trên PowerShell dùng bản .ps1: .\\crm\\tools\\prod_preflight.ps1"
  exit 1
fi

run_psql() {
  if command -v psql >/dev/null 2>&1; then
    PGPASSWORD="$PWD_" PGSSLMODE=require \
      psql -h "$HOST" -p "$PORT" -U "$USR" -d "$DB" -f "$SQL"
  else
    docker run --rm -i -e PGPASSWORD="$PWD_" -e PGSSLMODE=require postgres:16 \
      psql -h "$HOST" -p "$PORT" -U "$USR" -d "$DB" -f - < "$SQL"
  fi
}

run_psql 2>&1 | sed 's/^psql:<stdin>:[0-9]*: //; s/^psql:[^:]*:[0-9]*: //; s/^NOTICE:  //'
