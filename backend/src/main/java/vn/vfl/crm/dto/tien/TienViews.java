package vn.vfl.crm.dto.tien;

import java.util.List;

/**
 * Hình dạng JSON của nhóm Tiền đợt C: biên nhận (PAY-08), công nợ (PAY-12), yêu cầu hoàn tiền
 * (PAY-09 / PAY-19). Khớp {@code features/tien/types.ts} của frontend.
 *
 * <p>Quy ước như {@code PosViews}: id dạng chuỗi, tiền là số nguyên đồng (VND), thời điểm là chuỗi
 * ISO-8601 kèm offset giờ Việt Nam. Từ vựng trạng thái / lý do theo {@code TuVungDotC}.
 */
public final class TienViews {

    private TienViews() {}

    /* ════════════════════════ Biên nhận (PAY-08) ════════════════════════ */

    public record Clb(String id, String ma, String ten, String diaChi, String dienThoai) {}

    /** Pháp nhân phát hành — {@code tenants.settings.contract.party}, thiếu thì tên tenant. */
    public record CongTy(String ten, String tenPhapLy, String maSoThue, String diaChi, String dienThoai) {}

    /** Một mức thuế suất trên biên nhận (VAT theo dòng, QĐ1): trước thuế + thuế = tổng của mức. */
    public record MucThue(double thueSuat, long tienTruocThue, long tienThue) {}

    /**
     * Biên nhận thu tiền.
     *
     * @param banSao  lần in GẦN NHẤT là in lại (từ lần 2) — trang in phải ghi "BẢN SAO"
     * @param soLanIn số lần đã in ({@code receipts.print_count})
     * @param daHuy   khoản thu đã bị huỷ sau khi có biên nhận (PAY-13) — không in được nữa
     */
    public record BienNhan(String id, String soBienNhan, String phieuThuId, String soPhieuThu, String orderId,
                           String maDon, String hopDongId, String maHopDong, Clb clb, CongTy congTy,
                           String nguoiTraId, String nguoiTraTen, long soTien, long tienTruocThue, long tienThue,
                           List<MucThue> thue, List<String> noiDung, String phuongThuc, String maGiaoDich,
                           String nguoiThuId, String nguoiThuTen, String lucThu, String lucLap, int soLanIn,
                           boolean banSao, String lanInCuoiLuc, String lanInCuoiNguoi, boolean daHuy,
                           /* 03/11 — mẫu biên nhận The A: SĐT khách, nhân viên tư vấn, loại lần thu
                              (dat-coc | du | phan-thieu) và tiền tách Phí hội viên / Huấn luyện viên riêng / Phí khác. */
                           String sdt, String nhanVienTen, String loaiThanhToan, long phiHoiVien, long phiPt,
                           long phiKhac) {}

    /* ════════════════════════ Công nợ (PAY-12) ════════════════════════ */

    /** Một đơn — đọc thẳng {@code v_cong_no_don}. {@code tinhTrang}: khong-tinh | chua-thu | thu-mot-phan | da-thu-du. */
    public record CongNoDon(String orderId, String maDon, String hopDongId, String maHopDong, String locationId,
                            String locationName, long phaiTra, long giamCongNo, long daThu, long hoanThuNham,
                            long hoanHuyGoi, long choXacMinh, long thuThuan, long conPhaiTra,
                            /** Còn có thể lập phiếu thu = còn phải trả − đang chờ xác minh (≥ 0). */
                            long conThuDuoc, String tinhTrang) {}

    public record CongNoKhach(String khachHangId, long tongPhaiTra, long tongDaThu, long tongConPhaiTra,
                              long tongChoXacMinh, List<CongNoDon> don) {}

    /* ════════════════════════ Hoàn tiền (PAY-09, PAY-19) ════════════════════════ */

    public record Nguoi(String id, String ten, String luc) {}

    public record PhieuGoc(String id, String so, long soTien, String phuongThuc) {}

    public record PhieuChi(String id, String so) {}

    /**
     * Yêu cầu hoàn.
     *
     * @param trangThai cho-duyet | cho-bdh-duyet | da-duyet | da-chi | tu-choi | da-huy
     * @param lyDo      huy-goi | thu-nham | tra-thua
     * @param canBdh    số tiền vượt ngưỡng RV-T26b lúc lập → cần thêm Ban điều hành
     * @param hanhDong  việc người đang xem làm được NGAY: duyet | tu-choi | rut | chi
     */
    public record YeuCauHoan(String id, String orderId, String maDon, String hopDongId, String maHopDong,
                             String khachTen, String locationId, String locationName, PhieuGoc phieuThuGoc,
                             String lyDo, String changeRequestId, String membershipId, long soTien,
                             String phuongThuc, String ghiChu, String trangThai, boolean canBdh, Nguoi nguoiLap,
                             Nguoi ktt, Nguoi bdh, Nguoi nguoiTuChoi, String ghiChuQuyet, Nguoi nguoiChi,
                             PhieuChi phieuChi, String maGiaoDich, String taiKhoanNhan, String luc,
                             List<String> hanhDong) {}

    /** Phiếu thu gốc của một đơn để chọn khi lập yêu cầu hoàn — kèm số còn hoàn được. */
    public record PhieuThuHoanDuoc(String id, String so, long soTien, String phuongThuc, String luc, long daHoan,
                                   long dangChoHoan, long conHoanDuoc) {}

    /* ════════════════════════ Ghi ════════════════════════ */

    public record LapYeuCauHoan(String orderId, String phieuThuGocId, String lyDo, String changeRequestId,
                                String membershipId, Long soTien, String phuongThuc, String ghiChu,
                                String idempotencyKey) {}

    public record GhiChu(String ghiChu) {}

    public record ChiHoan(String phuongThuc, String maGiaoDich, String taiKhoanNhan, String chuKyKhach) {}
}
