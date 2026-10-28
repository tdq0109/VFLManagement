#!/usr/bin/env bash
# Chuyển VPS đang chạy erp.vfl.vn (bộ cài tay 26/10: build trên VPS từ mã nguồn tải lên) sang CD:
# từ nay GitHub Actions build ảnh, đẩy lên GHCR rồi SSH vào chạy deploy.sh. Chạy MỘT lần, bằng user vfl:
#
#   bash /opt/vfl/upload/cd/chuyen-sang-cd.sh
#
# (thư mục upload/cd chứa script này + docker-compose.yml + deploy.sh + Caddyfile mới của repo.)
#
# Script làm:
#   1. Sao lưu docker-compose.yml, deploy.sh cũ vào /opt/vfl/legacy-<giờ>/.
#   2. Gắn tag "legacy" (tên ảnh GHCR) cho 2 ảnh đang chạy vfl-backend:current / vfl-frontend:current
#      → bản đang chạy thành "bản trước" hợp lệ: lần deploy CI đầu tiên hỏng thì tự quay lui về nó.
#   3. Thêm IMAGE_TAG vào .env (KHÔNG đổi mật khẩu DB, JWT, khoá CCCD, tên miền đang dùng).
#   4. Đặt docker-compose.yml + deploy.sh mới, chạy lại hệ thống bằng chính ảnh đang chạy
#      (container được tạo lại: web gián đoạn khoảng 20–40 giây), kiểm sức khoẻ.
#   5. Tạo khoá SSH riêng cho GitHub Actions và in 5 giá trị cần dán vào GitHub Secrets.
# Có lỗi ở bước 4 thì tự trả lại docker-compose.yml + deploy.sh cũ.
set -euo pipefail

APP_DIR=/opt/vfl
NGUON=$(cd "$(dirname "$0")" && pwd)
BE_GHCR=ghcr.io/tdq0109/vflmanagement-backend
FE_GHCR=ghcr.io/tdq0109/vflmanagement-frontend

buoc() { printf '\n\033[1;36m── %s\033[0m\n' "$*"; }
ok()   { printf '   \033[32m✓\033[0m %s\n' "$*"; }
canh() { printf '   \033[33m!\033[0m %s\n' "$*"; }
chet() { printf '\n\033[31mLỖI:\033[0m %s\n' "$*" >&2; exit 1; }

[ "$(id -un)" != root ] || chet "Chạy bằng user vfl (không phải root): ssh vfl@<vps> 'bash $0'"
cd "$APP_DIR" || chet "Không có $APP_DIR"
[ -f .env ] || chet "Không có $APP_DIR/.env — VPS này chưa từng cài bộ 26/10, dùng cách cài mới trong docs/TRIEN_KHAI.md."
for f in docker-compose.yml deploy.sh Caddyfile; do
  [ -f "$NGUON/$f" ] || chet "Thiếu $NGUON/$f — chép cả thư mục deploy/ của repo lên trước."
done
docker compose version >/dev/null 2>&1 || chet "Chưa có docker compose."

env_get() { grep -E "^[[:space:]]*$1=" .env | tail -n1 | cut -d= -f2- || true; }
dat_env() {
  if grep -qE "^[[:space:]]*$1=" .env; then sed -i -E "s|^[[:space:]]*$1=.*|$1=$2|" .env
  else printf '%s=%s\n' "$1" "$2" >> .env; fi
}

# ───────────────────────── 1. Sao lưu ─────────────────────────
buoc "1/5 Sao lưu cấu hình cũ"
LEGACY="$APP_DIR/legacy-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$LEGACY"
cp -a docker-compose.yml deploy.sh .env "$LEGACY/" 2>/dev/null || true
[ -f Caddyfile ] && cp -a Caddyfile "$LEGACY/"
chmod 600 "$LEGACY/.env" 2>/dev/null || true
ok "Đã chép sang $LEGACY (kể cả .env — quyền 600)"

# ───────────────────────── 2. Tag ảnh đang chạy ─────────────────────────
buoc "2/5 Gắn tag 'legacy' cho bản đang chạy"
DA_CO_TAG=$(env_get IMAGE_TAG)
if [ -n "$DA_CO_TAG" ]; then
  ok "Đã chuyển sang CD từ trước (IMAGE_TAG=$DA_CO_TAG) — bỏ qua bước gắn tag."
else
  for cap in "vfl-backend:current $BE_GHCR:legacy" "vfl-frontend:current $FE_GHCR:legacy"; do
    # shellcheck disable=SC2086  # tách cố ý thành 2 tham số
    set -- $cap
    docker image inspect "$1" >/dev/null 2>&1 || chet "Không thấy ảnh $1 trên máy (docker images | grep vfl)."
    docker tag "$1" "$2"
    ok "$1 → $2"
  done
fi

# ───────────────────────── 3. .env ─────────────────────────
buoc "3/5 Bổ sung .env"
[ -n "$DA_CO_TAG" ] || dat_env IMAGE_TAG legacy
for v in CRM_DB_URL CRM_DB_USERNAME CRM_DB_PASSWORD APP_JWT_SECRET APP_PII_KEY; do
  [ -n "$(env_get "$v")" ] || chet "Thiếu $v trong .env"
done
ok "Đủ biến DB / JWT / khoá CCCD (giữ nguyên giá trị đang dùng)"
case ",$(env_get COMPOSE_PROFILES)," in
  *,caddy,*) ok "Caddy bật cho DOMAIN=$(env_get DOMAIN)" ;;
  *) canh "COMPOSE_PROFILES chưa có caddy — HTTPS do cách khác lo (tunnel?). Giữ nguyên." ;;
esac
case ",$(env_get COMPOSE_PROFILES)," in
  *,test,*) canh "Môi trường thử (profile test) không có trong compose mới — container thử cũ vẫn chạy, nhưng deploy.sh mới không build / cập nhật nó." ;;
esac

# ───────────────────────── 4. Đặt file mới + chạy lại ─────────────────────────
buoc "4/5 Đặt docker-compose.yml + deploy.sh mới, chạy lại bằng ảnh đang chạy"
tra_lai() {
  canh "Trả lại cấu hình cũ…"
  cp -a "$LEGACY/docker-compose.yml" "$LEGACY/deploy.sh" "$APP_DIR/"
  cp -a "$LEGACY/.env" "$APP_DIR/.env"
  docker compose up -d >/dev/null 2>&1 || true
  chet "$1 — đã trả lại docker-compose.yml, deploy.sh, .env như trước. Gửi toàn bộ màn hình này cho Claude."
}
cp "$NGUON/docker-compose.yml" "$NGUON/deploy.sh" "$APP_DIR/"
[ -f .env.example ] && cp .env.example "$LEGACY/" ; [ -f "$NGUON/.env.example" ] && cp "$NGUON/.env.example" "$APP_DIR/"
chmod +x deploy.sh
mkdir -p caddy-sites
[ -f Caddyfile ] || cp "$NGUON/Caddyfile" Caddyfile
docker compose config -q 2>/tmp/vfl-compose-loi.txt || tra_lai "docker-compose.yml mới không đọc được .env: $(cat /tmp/vfl-compose-loi.txt)"
TAG=$(env_get IMAGE_TAG)
./deploy.sh "$TAG" || tra_lai "Chạy lại bằng ảnh $TAG không lên"
ok "Hệ thống chạy bằng compose mới, ảnh $TAG"

# ───────────────────────── 5. Khoá SSH cho GitHub Actions ─────────────────────────
buoc "5/5 Khoá SSH cho GitHub Actions"
KHOA="$HOME/.ssh/github-actions"
mkdir -p "$HOME/.ssh"; chmod 700 "$HOME/.ssh"
[ -f "$KHOA" ] || ssh-keygen -q -t ed25519 -N "" -C "github-actions-deploy" -f "$KHOA"
touch "$HOME/.ssh/authorized_keys"; chmod 600 "$HOME/.ssh/authorized_keys"
grep -qF "$(cut -d' ' -f2 "$KHOA.pub")" "$HOME/.ssh/authorized_keys" || cat "$KHOA.pub" >> "$HOME/.ssh/authorized_keys"
ok "Khoá $KHOA được phép đăng nhập $(id -un)"

IP_VPS=$(curl -4 -fsS --max-time 5 https://api.ipify.org 2>/dev/null || hostname -I | awk '{print $1}')
SSH_PORT=$(sudo -n sshd -T 2>/dev/null | awk '$1=="port" && !n {print $2; n=1}' || true)
SSH_PORT=${SSH_PORT:-22}
if [ "$SSH_PORT" = 22 ]; then HOST_KH="$IP_VPS"; else HOST_KH="[$IP_VPS]:$SSH_PORT"; fi

printf '\n\033[1;36m── Dán vào GitHub: tdq0109/VFLManagement → Settings → Secrets and variables → Actions\033[0m\n'
echo "   Tab Secrets → New repository secret:"
echo
echo "VPS_HOST         = $IP_VPS"
echo "VPS_USER         = $(id -un)"
echo "VPS_PORT         = $SSH_PORT"
echo
echo "VPS_KNOWN_HOSTS  = (chép NGUYÊN các dòng giữa hai vạch)"
echo "--------------------------------------------------------------------------"
for f in /etc/ssh/ssh_host_ed25519_key.pub /etc/ssh/ssh_host_ecdsa_key.pub /etc/ssh/ssh_host_rsa_key.pub; do
  [ -f "$f" ] && printf '%s %s\n' "$HOST_KH" "$(cut -d' ' -f1,2 "$f")"
done
echo "--------------------------------------------------------------------------"
echo
echo "VPS_SSH_KEY      = (khoá RIÊNG — chép cả dòng BEGIN và END, không gửi cho ai)"
echo "--------------------------------------------------------------------------"
cat "$KHOA"
echo "--------------------------------------------------------------------------"
echo
echo "   Tab Variables → New repository variable:  VPS_DIR = $APP_DIR"
echo
# Bản sao lưu đầu tiên mới là bộ chạy tay thật (các lần chạy lại sau đó sao lưu cấu hình đã là CD).
GOC=$(find "$APP_DIR" -maxdepth 1 -type d -name 'legacy-*' | sort | head -n1)
echo "CHUYEN_SANG_CD_XONG"
echo "Quay lại bộ chạy tay cũ bất cứ lúc nào:"
echo "  cp $GOC/{docker-compose.yml,deploy.sh,.env} $APP_DIR/ && cd $APP_DIR && docker compose up -d"
