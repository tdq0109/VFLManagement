# syntax=docker/dockerfile:1.7
#
# Dịch vụ nhận diện khuôn mặt của POC — chỉ cho bản TEST (test.vfl.vn), không dùng cho production.
# Build:  docker build -t vfl-face-poc ./poc/face-checkin
#
# Dịch vụ KHÔNG có đăng nhập: chỉ chạy trong mạng nội bộ của compose, không khai `ports`. Trình duyệt
# đi qua frontend (/api/khuon-mat/*, phải đăng nhập ERP) — frontend đọc FACE_URL lúc chạy.
# Mô hình tải lúc build (có kiểm SHA-256); dữ liệu khuôn mặt nằm ở volume gắn vào /app/data.

FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    TZ=Asia/Ho_Chi_Minh

WORKDIR /app

COPY requirements.txt tai_mo_hinh.py ./
RUN pip install -r requirements.txt \
 && python tai_mo_hinh.py

COPY app ./app
COPY static ./static

# Tạo sẵn /app/data đúng chủ: volume mới gắn vào lấy quyền từ thư mục này.
RUN useradd --system --uid 1001 --home /app face \
 && mkdir -p /app/data \
 && chown face /app/data
USER face

EXPOSE 8100

HEALTHCHECK --interval=15s --timeout=5s --start-period=20s --retries=5 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8100/api/trang-thai', timeout=4)" || exit 1

# Trong container phải nghe 0.0.0.0 để frontend gọi tới; cô lập do mạng compose (không mở cổng ra máy).
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8100"]
