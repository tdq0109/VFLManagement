# syntax=docker/dockerfile:1.7
#
# Frontend VFL ERP — Next.js 16 (output: 'standalone').
# Build:  docker build -t vfl-erp-frontend ./frontend
#
# Địa chỉ backend (DOTNET_API_URL) đọc lúc CHẠY, không lúc build — một ảnh dùng
# được cho mọi môi trường.

ARG NODE_VERSION=22

# ───────────────────────── 1. Dependencies ─────────────────────────
FROM node:${NODE_VERSION}-alpine AS deps
WORKDIR /app
RUN apk add --no-cache libc6-compat
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund

# ───────────────────────── 2. Build ─────────────────────────
FROM node:${NODE_VERSION}-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1
COPY --from=deps /app/node_modules ./node_modules
COPY . .
# Repo chưa có thư mục public/ — tạo rỗng để bước COPY phía dưới không hỏng
# và tự mang theo khi sau này có thêm file tĩnh.
RUN mkdir -p public && npm run build

# ───────────────────────── 3. Runtime ─────────────────────────
FROM node:${NODE_VERSION}-alpine AS run
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0 \
    TZ=Asia/Ho_Chi_Minh

RUN apk add --no-cache tzdata \
 && addgroup -S -g 1001 nodejs \
 && adduser -S -u 1001 -G nodejs nextjs

COPY --from=build --chown=nextjs:nodejs /app/public ./public
COPY --from=build --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build --chown=nextjs:nodejs /app/.next/static ./.next/static

USER nextjs
EXPOSE 3000

# Chỉ kiểm bản thân web (trang đăng nhập không cần backend).
# Sức khoẻ cả hệ thống xem ở /api/suc-khoe — deploy.sh dùng cái đó.
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:3000/dang-nhap || exit 1

CMD ["node", "server.js"]
