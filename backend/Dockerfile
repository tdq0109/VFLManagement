# syntax=docker/dockerfile:1.7
#
# Backend VFL ERP — Spring Boot 4, Java 21.
# Build:  docker build -t vfl-erp-backend ./backend
#
# Ảnh này KHÔNG chứa cấu hình môi trường: mọi kết nối DB / Redis / khoá bí mật
# đặt bằng biến môi trường lúc chạy (xem deploy/docker-compose.yml).

# ───────────────────────── 1. Build jar ─────────────────────────
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /src

# Tải dependency trước, tách khỏi mã nguồn để tận dụng cache layer.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Repo tạo trên Windows có thể mất bit thực thi / mang CRLF.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q dependency:go-offline || true

COPY src/ src/
# Test đã chạy ở job CI trước khi build ảnh → bỏ qua ở đây.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -DskipTests package \
 && cp "$(ls target/*.jar | grep -v -- '-plain.jar$' | head -n1)" /app.jar

# ───────────────────────── 2. Runtime ─────────────────────────
FROM eclipse-temurin:21-jre-noble

# curl cho healthcheck; fonts-dejavu-core là phông dự phòng khi in hợp đồng PDF
# (bộ build tay trên VPS 26/10 đã cài, thiếu thì chữ tiếng Việt trong PDF có thể vỡ).
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl fonts-dejavu-core \
 && rm -rf /var/lib/apt/lists/*

RUN groupadd --system app && useradd --system --gid app --home /app app
WORKDIR /app
COPY --from=build --chown=app:app /app.jar /app/app.jar
USER app

ENV TZ=Asia/Ho_Chi_Minh \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -Djava.awt.headless=true -Duser.timezone=Asia/Ho_Chi_Minh"

EXPOSE 8080

# /api/auth/me không kèm token trả 401 khi app đã sẵn sàng — không cần actuator.
HEALTHCHECK --interval=15s --timeout=5s --start-period=120s --retries=5 \
  CMD code=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/api/auth/me) \
      && [ "$code" = "401" ] || [ "$code" = "200" ] || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
