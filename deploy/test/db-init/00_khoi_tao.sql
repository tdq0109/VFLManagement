-- Chạy MỘT lần khi volume DB test còn trống (docker-entrypoint-initdb.d).
-- Schema do Flyway của backend dựng (V0 → mới nhất) lúc khởi động — ở đây chỉ đặt múi giờ như Supabase.
ALTER DATABASE vfl_test SET TimeZone = 'Asia/Ho_Chi_Minh';
