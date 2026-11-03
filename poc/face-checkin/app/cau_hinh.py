"""Ngưỡng của POC. Mọi giá trị đổi được bằng biến môi trường cùng tên để chỉnh tại CLB."""

import os


def _so(ten: str, mac_dinh: float) -> float:
    return float(os.environ.get(ten, mac_dinh))


# SFace: OpenCV khuyến nghị cosine >= 0.363 cho so 1:1. Check-in là so 1:N (một khuôn mặt với
# cả CLB) nên đặt chặt hơn, và đòi người giống nhất phải bỏ xa người thứ hai.
NGUONG_KHOP = _so("NGUONG_KHOP", 0.42)
BIEN_CACH = _so("BIEN_CACH", 0.06)
# Đăng ký: mặt mới giống một hội viên khác tới mức này thì chặn — tránh một người hai mã.
NGUONG_TRUNG = _so("NGUONG_TRUNG", 0.50)

# MiniFAS: hiệu logit thật - giả (0 = xác suất thật 0.5). Mô hình huấn luyện trên CelebA-Spoof
# chấm lệch theo từng loại webcam — thử webcam laptop thật thì người thật cũng bị chấm "giả".
# Nên MẶC ĐỊNH chỉ ĐO, không chặn — nghĩa là ẢNH GIƠ TRÊN ĐIỆN THOẠI VẪN QUA cho tới khi bật. Muốn
# bật chặn thì đo trên camera của CLB (tab Số đo: người thật vs ảnh trên điện thoại) rồi đặt
# NGUONG_THAT nằm giữa hai nhóm điểm.
NGUONG_THAT = float(os.environ["NGUONG_THAT"]) if os.environ.get("NGUONG_THAT") else None
SO_KHUNG_GIA_DE_TU_CHOI = int(_so("SO_KHUNG_GIA_DE_TU_CHOI", 3))

# Check-in chỉ cần đứng nhìn camera. Phải nhìn đủ lâu để người đi ngang qua không bị tính lượt.
GIU_YEN_GIAY = _so("GIU_YEN_GIAY", 1.0)
# Kiosk quét liên tục: khách còn đứng đó sau khi xong thì trong khoảng này không gọi ERP lần nữa.
CHO_CHECK_IN_LAI_GIAY = _so("CHO_CHECK_IN_LAI_GIAY", 60.0)
# Đặt =1 để đòi thêm bước quay đầu theo hướng ngẫu nhiên (chặn được ảnh tĩnh, nhưng chậm hơn).
THU_THACH_QUAY = os.environ.get("THU_THACH_QUAY") == "1"

# Hướng đầu (xem KhuonMat.huong). Ước lượng thô: 0.22 cỡ 10–15°, 0.45 cỡ 25–30° — chỉnh tại CLB.
NHIN_THANG = _so("NHIN_THANG", 0.22)
DA_QUAY = _so("DA_QUAY", 0.45)
# Lúc check-in không bắt đứng thật thẳng như lúc đăng ký: khách đi tới thường hơi lệch so với camera.
NHIN_CAMERA = _so("NHIN_CAMERA", 0.30)

SO_KHUNG_NHIN_THANG = int(_so("SO_KHUNG_NHIN_THANG", 3))
DO_NET_TOI_THIEU = _so("DO_NET_TOI_THIEU", 25.0)
DO_SANG_TOI_THIEU = _so("DO_SANG_TOI_THIEU", 50.0)
THOI_GIAN_PHIEN_GIAY = _so("THOI_GIAN_PHIEN_GIAY", 20.0)
