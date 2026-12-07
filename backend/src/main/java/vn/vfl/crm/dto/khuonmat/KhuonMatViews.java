package vn.vfl.crm.dto.khuonmat;

import java.math.BigDecimal;
import java.util.List;

/**
 * Máy nhận diện khuôn mặt (V60): webhook từ face-bridge và màn "Máy chấm công khuôn mặt".
 * Id trả dạng chuỗi như các màn khác.
 */
public final class KhuonMatViews {

    private KhuonMatViews() {
    }

    /**
     * Trả cho face-bridge. Mọi kết quả nghiệp vụ đều đi kèm HTTP 200 — bridge gửi theo thứ tự, gặp non-2xx là
     * dừng cả hàng đợi.
     *
     * @param status  received | processed | denied | duplicate | unmapped | stale | ignored | error
     */
    public record KetQuaNhan(String status, String eventId, String accessVisitId, String accessAttemptId,
                             String attendanceId, String maLyDo, String thongBao) {
        public static KetQuaNhan chi(String status, String thongBao) {
            return new KetQuaNhan(status, null, null, null, null, null, thongBao);
        }
    }

    public record ThietBi(String id, String sn, String model, String ten, String clbId, String clb, String mucDich,
                          String taiKhoanHeThong, BigDecimal nguongTuongDong, int giayCu, boolean hoatDong,
                          Boolean online, String lanCuoiThay, String lanCuoiSuKien, long soChuaGhep,
                          long soLoiHomNay) {
    }

    /** Khai báo / sửa máy. {@code sn} chỉ đặt lúc tạo. */
    public record LuuThietBi(String sn, String model, String ten, String locationId, String mucDich,
                             BigDecimal nguongTuongDong, Integer giayCu, Boolean hoatDong) {
    }

    /** Một dòng nhật ký: một lần máy nhận diện, và CRM đã làm gì với nó. */
    public record SuKien(String id, String thietBiId, String thietBi, String clbId, String clb, String luc,
                         String nhanLuc, String maNguoiTrenMay, String tenTrenMay, String customId,
                         BigDecimal tuongDong, boolean guiBu, String trangThai, String loaiNguoi,
                         String khachId, String khachMa, String khachTen,
                         String nhanVienId, String nhanVienMa, String nhanVienTen,
                         String luotVaoId, String luotTuChoiId, String chamCongId, String chamCong,
                         String maLyDo, String loi) {
    }

    public record TrangSuKien(List<SuKien> items, long tong, int trang, int kichThuoc,
                              java.util.Map<String, Long> demTheoTrangThai) {
    }

    /** Người đã đăng ký trên máy (thấy qua sự kiện), đã ghép hay chưa. */
    public record NguoiTrenMay(String thietBiId, String thietBi, String maNguoiTrenMay, String tenTrenMay,
                               String customId, long soSuKien, String lanCuoi, long soChuaXuLy,
                               String loaiNguoi, String khachId, String khachMa, String khachTen,
                               String nhanVienId, String nhanVienMa, String nhanVienTen, String cachGhep) {
    }

    /** Ghép tay: đúng một trong {@code khachId} / {@code nhanVienId}. */
    public record GhepNguoi(String maNguoiTrenMay, String khachId, String nhanVienId) {
    }

    public record KetQuaGhep(NguoiTrenMay nguoi, int soXuLyLai, java.util.Map<String, Long> ketQuaXuLyLai) {
    }

    /**
     * V62 — đăng ký / đăng ký lại hồ sơ khuôn mặt: đúng một trong {@code khachId} / {@code nhanVienId}; {@code anh}
     * 1–5 JPEG (data URL hoặc base64); {@code anhChinh} (1-based) là ảnh gửi máy cửa; {@code dongY} bắt buộc true;
     * {@code thietBiIds} các máy cần đẩy (rỗng = chỉ lưu hồ sơ, vd chỉ dùng webcam quầy).
     */
    /**
     * {@code captureDeviceId}: chụp bằng máy đó thay cho ảnh gửi lên ({@code anh} để trống, {@code thietBiIds} bỏ
     * qua). Hồ sơ + đồng ý lưu ngay, ảnh về khi máy chụp xong.
     */
    public record DangKyHoSo(String khachId, String nhanVienId, List<String> anh, Integer anhChinh, Boolean dongY,
                             List<String> thietBiIds, String captureDeviceId) {
        public DangKyHoSo(String khachId, String nhanVienId, List<String> anh, Integer anhChinh, Boolean dongY,
                          List<String> thietBiIds) {
            this(khachId, nhanVienId, anh, anhChinh, dongY, thietBiIds, null);
        }
    }

    /** Trạng thái hồ sơ trên một máy: lệnh gần nhất ({@code upsert_person} / {@code delete_person}) và kết quả. */
    public record HoSoTrenMay(String thietBiId, String thietBi, String clb, String lenh, String trangThai,
                              String maKetQua, String chiTiet, String luc) {
    }

    /** @param trangThai active | revoked */
    public record HoSoKhuonMat(String id, String loaiNguoi, String nguoiId, String ma, String ten, String trangThai,
                               int soAnh, int anhChinh, String dongYLuc, String nguoiGhiDongY, String rutLuc,
                               List<HoSoTrenMay> trenMay) {
    }

    /**
     * Một lệnh gửi máy (đăng ký / xoá khuôn mặt) và kết quả máy trả.
     *
     * @param lenh      upsert_person | delete_person
     * @param trangThai pending | sent | done | failed | cancelled
     */
    public record LenhDangKy(String id, String lenh, String thietBiId, String thietBi, String clb, String customId, String ten,
                             String loaiNguoi, String nguoiId, String trangThai, int soLan, String maKetQua,
                             String chiTiet, String maNguoiTrenMay, String taoLuc, String nguoiTao, String xongLuc) {
    }

    /** Ứng viên để ghép: khách hoặc nhân viên. */
    public record UngVienGhep(String loai, String id, String ma, String ten, String phu) {
    }
}
