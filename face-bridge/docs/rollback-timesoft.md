# Cấu hình MQTT gốc (Timesoft) – dùng để rollback

Máy: Dahahi DAH 1017, S/N 2568049, IP dây 192.168.1.232 / Wi-Fi 192.168.1.183
Trang: http://192.168.1.232 (hoặc http://192.168.1.183 khi máy đang chạy Wi-Fi) → mục cấu hình MQTT
Ghi lại ngày: 2026-11-11 (trước khi trỏ sang broker nội bộ)

> Ảnh chụp màn hình đầy đủ của trang MQTT gốc: `docs/mqtt-config-timesoft.png`
> (bổ sung khi có – đây là nguồn đối chiếu chính xác nhất, nhất là các ô không ghi ở dưới).

| Trường trên máy | Giá trị gốc (Timesoft) | Giá trị mới (nội bộ) |
|---|---|---|
| Địa chỉ đám mây | `jdi.timesoft.vn` | `192.168.1.144` |
| Cổng | `18883` | `1883` |
| Tên người dùng | `timeface` | `faceagent` |
| Mật khẩu | *(của Timesoft – xem ảnh chụp / hỏi Timesoft; KHÔNG lưu ở đây)* | `MQTT_PASS` trong `.env` |
| Topic sự kiện | `mqtt/face/2568049` | giữ nguyên |
| Topic online/offline | `mqtt/face/basic` | giữ nguyên |
| Topic heartbeat | `mqtt/face/heartbeat` | giữ nguyên |
| Chu kỳ heartbeat | 60 s | giữ nguyên |
| Hồ sơ nhận dạng | Tải lên kèm hình ảnh | giữ nguyên |
| Người lạ | Tải lên | giữ nguyên |
| IC/RF | Tải lên | giữ nguyên |
| Cảnh báo | Tải lên | giữ nguyên |
| QR | Không | giữ nguyên |
| Tiếp tục truyền sau khi ngắt kết nối | Bật | giữ nguyên |

## Cách rollback về Timesoft

1. Đăng nhập trang web của máy, mở trang MQTT.
2. Đổi lại 4 ô: Địa chỉ đám mây, Cổng, Tên người dùng, Mật khẩu theo cột "Giá trị gốc".
3. Đối chiếu các ô còn lại với ảnh chụp `docs/mqtt-config-timesoft.png`, bấm Lưu.
4. Kiểm tra trên phần mềm Timesoft thấy máy online và có sự kiện mới.

Lưu ý: dữ liệu mà máy đã gửi sang broker nội bộ trong thời gian chuyển hướng
**không** tự gửi lại cho Timesoft. Nếu cần, xuất từ DB nội bộ rồi nhập vào Timesoft.
