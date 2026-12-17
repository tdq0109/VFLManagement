package vn.vfl.crm.dto.checkin;

import java.util.List;

/**
 * Màn check-in tại quầy (đợt D — SRS v2.1 CHK-01…07, CHK-10, PTB-06).
 *
 * <p>Mốc thời gian là chuỗi ISO-8601 UTC (màn tự đổi sang giờ CLB). Mã lý do ({@code maLyDo})
 * thuộc bộ mã thống nhất BR-81 — màn rẽ nhánh theo mã, không theo câu chữ ({@code lyDo}).
 */
public final class CheckInQuayViews {

    private CheckInQuayViews() {
    }

    /* ════════════════════════ CHK-01 — Nhận diện khách ════════════════════════ */

    /**
     * Một khách tìm thấy. SĐT che một phần: lễ tân chọn đúng người bằng tên, năm sinh, ảnh.
     *
     * @param theo khớp theo gì: {@code qr} (mã vào cửa), {@code ma} (mã khách / hội viên / gói / vé),
     *             {@code sdt}, {@code ten}
     */
    public record KhachTim(String id, String maKhach, String hoTen, String sdt, Integer namSinh, String anh,
                           String theo, boolean biChan) {
    }

    /** {@code maLyDo = CUSTOMER_NOT_FOUND} khi không ra ai. */
    public record KetQuaTim(List<KhachTim> khach, String maLyDo) {
    }

    /* ════════════════════════ Mã QR vào cửa ════════════════════════ */

    /**
     * Mã QR vừa cấp. {@code ma} là chuỗi gốc để vẽ QR — chỉ trả đúng lần cấp này, hệ thống chỉ giữ bản băm.
     */
    public record MaQr(String ma, String capLuc, String hetHanLuc) {
    }

    /**
     * Khách đang có mã QR còn dùng được không (không bao giờ trả lại chuỗi mã).
     *
     * @param coGoi khách có gói đang dùng — chưa có thì chưa cấp được mã
     */
    public record TrangThaiMaQr(boolean coMa, String capLuc, String hetHanLuc, boolean coGoi) {
    }

    /* ════════════════════════ Hồ sơ vào cửa ════════════════════════ */

    /** Một quyền lợi trong gói: gym (access), PT, lớp. {@code conLai} null = không giới hạn. */
    public record QuyenLoi(String loai, Integer conLai, Integer tong) {
    }

    /**
     * Gói / vé khách đang có — để lễ tân xem: gói đang dùng, hạn, CLB được dùng, số buổi còn lại.
     *
     * @param loai      {@code goi} hoặc {@code ve-trai-nghiem}
     * @param trangThai trạng thái gói ({@code pending, active, frozen, expired, exhausted}) hoặc vé
     */
    public record Goi(String loai, String id, String ma, String ten, String trangThai, String hieuLucTu,
                      String hetHan, List<String> clb, List<QuyenLoi> quyenLoi,
                      /* Bug log row 16: waiting for its start date (or the director), so the desk may activate it now. */
                      boolean earlyActivation) {
    }

    /**
     * Một quyền vào cửa theo thứ tự CHK-02.
     *
     * @param khoa    gửi lại ở {@link VaoCua#quyen()}: {@code goi:<entitlementId>}, {@code ve:<id>}, {@code lich:<bookingId>}
     * @param loai    {@code goi-thoi-han}, {@code goi-luot}, {@code ve-trai-nghiem}, {@code lich-pt}
     * @param truLuot vào bằng quyền này có trừ lượt không (gói / vé tính lượt, lần đầu trong ngày tại CLB)
     * @param hopLe   dùng được ngay lúc này tại CLB này
     * @param maLyDo  khi không hợp lệ: mã BR-81
     */
    public record Quyen(String khoa, String loai, String ten, String ma, String hetHan, Integer conLai,
                        boolean truLuot, boolean hopLe, String maLyDo, String lyDo, String clb,
                        String batDau, String ketThuc,
                        /* 03/11 — cảnh báo không chặn (kỳ trả góp quá hạn). */
                        String canhBao) {
    }

    /**
     * Một lượt vào cửa hoặc lượt bị từ chối.
     *
     * @param loai  {@code vao} hoặc {@code tu-choi}
     * @param kieu  lượt vào: {@code package, trial, pt_booking, exception}; lượt từ chối: null
     * @param quyen mã gói / mã vé đã dùng
     * @param ghiChu lượt ngoại lệ: lý do của Quản lý; lượt từ chối: lý do đọc được
     */
    /**
     * Một trang lượt trong ngày — dạng {@code Paged} cộng số lượt vào / bị từ chối CẢ NGÀY tại CLB (không theo
     * bộ lọc {@code chi}), cho dòng tóm tắt trên bảng.
     */
    public record TrangLuot(List<Luot> items, int page, int pageSize, long total, int totalPages,
                            long soVao, long soTuChoi) {
    }

    public record Luot(String id, String loai, String kieu, String luc, String clbId, String clb, String maLyDo,
                       String ghiChu, String quyen, int truLuot, String nguoiThaoTac, String khachId,
                       String khachTen, String khachMa) {
    }

    /**
     * Hồ sơ vào cửa của một khách tại một CLB.
     *
     * @param quyenDeXuat  khoá của quyền hợp lệ đầu tiên theo CHK-02; null = không vào được
     * @param maLyDo       khi không vào được: mã của lý do nặng nhất
     * @param vuaVao       lượt vào trong 30 phút gần nhất tại CLB này (quét lại sẽ báo trùng)
     */
    public record HoSo(String id, String maKhach, String maHoiVien, String hoTen, String sdt, Integer namSinh,
                       String anh, boolean biChan, List<Goi> goi, List<Quyen> quyen, String quyenDeXuat,
                       String maLyDo, String lyDo, Luot vuaVao, List<Luot> ganDay) {
    }

    /* ════════════════════════ Ghi lượt ════════════════════════ */

    /**
     * @param quyen          khoá quyền lễ tân chọn; trống = quyền đề xuất theo CHK-02
     * @param idempotencyKey ổn định cho một lần bấm: bấm lại trả đúng lượt đã tạo
     */
    public record VaoCua(String khachId, String locationId, String quyen, String idempotencyKey) {
    }

    /**
     * CHK-07: lễ tân đề nghị, Quản lý CLB duyệt ngay tại quầy bằng tài khoản + mật khẩu của mình
     * (không đổi phiên của lễ tân). {@code luotTuChoiId} trống = lượt bị từ chối gần nhất của khách tại CLB.
     *
     * <p>{@code matKhau} chỉ để so với băm: không lưu, không ghi log — {@link #toString()} che nó.
     */
    public record NgoaiLe(String khachId, String locationId, String lyDo, String luotTuChoiId,
                          String quanLy, String matKhau) {
        @Override
        public String toString() {
            return "NgoaiLe[khachId=" + khachId + ", locationId=" + locationId + ", luotTuChoiId=" + luotTuChoiId
                    + ", quanLy=" + quanLy + ", matKhau=***]";
        }
    }

    /**
     * @param ketQua         {@code cho-vao}, {@code tu-choi} hoặc {@code trung} (quét lại trong 30 phút — không tạo lượt)
     * @param luot           lượt vừa ghi (vào hoặc từ chối); với {@code trung}: lượt đã có
     * @param lichPtCheckIn  buổi PT vừa được chuyển "Khách đã vào cửa" (PTB-06), nếu có
     */
    public record KetQua(String ketQua, String maLyDo, String lyDo, Luot luot, String quyen, int truLuot,
                         Integer conLai, String lichPtCheckIn,
                         /* 03/11 — cho vào nhưng có cảnh báo (kỳ trả góp quá hạn). */
                         String canhBao) {
    }
}
