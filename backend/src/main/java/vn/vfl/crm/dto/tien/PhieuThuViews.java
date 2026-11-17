package vn.vfl.crm.dto.tien;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Phiếu thu (PAY-22, SRS v2.2) và đối soát tháng (PAY-23). JSON trần, id dạng chuỗi — khớp
 * {@code features/phieu-thu/types.ts} của frontend.
 */
public final class PhieuThuViews {

    private PhieuThuViews() {}

    /* ════════════════════════ Lệnh ════════════════════════ */

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongLap(String hopDongId, Long soTien) {}

    /**
     * Lập phiếu thu cho một hoặc nhiều hợp đồng (có thể của nhiều khách). Người nộp: chọn khách có hồ sơ
     * ({@code nguoiNopKhachId}) hoặc ghi tên / SĐT. {@code phuongThuc}: tien-mat | chuyen-khoan | the.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LapPhieu(String locationId, String nguoiNopKhachId, String nguoiNopTen, String nguoiNopSdt,
                           String phuongThuc, String maGiaoDich, String ghiChu, List<DongLap> dong,
                           String idempotencyKey, String soBienNhan, String anhBill) {

        /** Không ghi số biên nhận (hệ thống cấp), không ảnh bill. */
        public LapPhieu(String locationId, String nguoiNopKhachId, String nguoiNopTen, String nguoiNopSdt,
                        String phuongThuc, String maGiaoDich, String ghiChu, List<DongLap> dong,
                        String idempotencyKey) {
            this(locationId, nguoiNopKhachId, nguoiNopTen, nguoiNopSdt, phuongThuc, maGiaoDich, ghiChu, dong,
                    idempotencyKey, null, null);
        }
    }

    /** Đính kèm / thay ảnh bill sau khi đã lập phiếu. {@code anhBill}: data URL. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DinhKemAnh(String anhBill) {}

    /**
     * Kiểm một số biên nhận trước khi lập phiếu (ô "Số biên nhận" báo ngay khi gõ).
     *
     * @param tienTo   {@code BN-<mã CLB>-} — phần cố định ô nhập hiển thị sẵn
     * @param goiY     số hệ thống sẽ cấp nếu để trống
     * @param so       số đã chuẩn hoá từ {@code ?so=} — null khi không gửi / sai mẫu
     * @param loi      câu báo sai mẫu — null khi đúng mẫu hoặc không gửi
     * @param trung    số đã dùng
     * @param phieuTrung số / người nộp / lúc thu của phiếu đã mang số đó
     */
    public record SoBienNhan(String tienTo, String goiY, String so, String loi, boolean trung,
                             String phieuTrungId, String phieuTrungSo, String phieuTrungNguoiNop,
                             String phieuTrungLuc) {}

    /** Sửa phần không đụng tới tiền. Sai số tiền / hợp đồng / phương thức thì huỷ phiếu và lập lại (PAY-13). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuaPhieu(String nguoiNopTen, String nguoiNopSdt, String maGiaoDich, String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LyDo(String lyDo) {}

    /* ════════════════════════ Đọc ════════════════════════ */

    /**
     * Một khoản thu (một hợp đồng) trong phiếu.
     *
     * @param nhom      hoi-vien | pt | khac — dòng của bảng trên mẫu biên nhận
     * @param trangThai cho-xac-nhan | da-xac-nhan | that-bai | da-huy
     * @param doiSoat   null | khop | lech
     */
    public record Dong(String khoanThuId, String soKhoanThu, String hopDongId, String maHopDong, String khachHangId,
                       String khachHangTen, String sanPham, String nhom, long soTien, String trangThai,
                       boolean choDuyetHuy, String doiSoat) {}

    /**
     * Phiếu thu.
     *
     * @param trangThai     da-xac-nhan | cho-xac-nhan | huy-mot-phan | da-huy
     * @param loaiThanhToan dat_coc | thanh_toan_du | thanh_toan_phan_thieu (ô trên mẫu)
     * @param phuongThuc    tien-mat | chuyen-khoan | the | khac
     */
    public record PhieuThu(String id, String soPhieu, TienViews.Clb clb, TienViews.CongTy congTy,
                           String nguoiNopKhachId, String nguoiNopTen, String nguoiNopSdt, String phuongThuc,
                           String maGiaoDich, long tongTien, String loaiThanhToan, String ghiChu, String trangThai,
                           String nguoiThuId, String nguoiThuTen, String lucThu, int soLanIn, String lanInCuoiLuc,
                           String lanInCuoiNguoi, boolean banSao, List<Dong> dong, long phiHoiVien, long phiPt,
                           long phiKhac, long tienTruocThue, long tienThue, String bangChu, List<String> loaiThe,
                           boolean suaDuoc, boolean coAnhBill) {}

    /** Hợp đồng còn phải thu — để chọn khi lập phiếu nhiều hợp đồng. */
    /**
     * Một trang danh sách phiếu thu — dạng {@code Paged} cộng {@code tongTien}: tổng tiền còn hiệu lực của
     * MỌI phiếu khớp bộ lọc (không chỉ trang đang xem), cho dòng "N phiếu · Tổng …" dưới bảng.
     */
    public record DanhSach(List<PhieuThu> items, int page, int pageSize, long total, int totalPages, long tongTien) {
    }

    public record HopDongConNo(String hopDongId, String maHopDong, String khachHangId, String khachHangTen,
                               String sdt, String locationId, long tongHopDong, long daThu, long conPhaiThu,
                               List<String> sanPham) {}

    /* ════════════════════════ Đối soát tháng (PAY-23) ════════════════════════ */

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DanhDau(List<String> khoanThuIds, String ketQua, String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChotThang(String locationId, String ky, String ghiChu) {}

    /** Một khoản thu đã xác nhận trong tháng. {@code huong}: thu | chi (phiếu chi hoàn tiền). */
    public record KhoanDoiSoat(String khoanThuId, String soKhoanThu, String phieuThuId, String soPhieuThu,
                               String huong, String maHopDong, String khachHangTen, String phuongThuc,
                               String maGiaoDich, long soTien, String lucThu, String nguoiThuTen, String caThuNgan,
                               String doiSoat, String doiSoatGhiChu, String doiSoatNguoi, String doiSoatLuc) {}

    /** Cộng theo phương thức (thu − chi). */
    public record TongPhuongThuc(String phuongThuc, long thu, long chi, long thuan, int soKhoan) {}

    /** Một ca thu ngân trong tháng — tiền mặt / chuyển khoản / thẻ của ca, để kế toán khớp với sổ ca. */
    public record CaTrongThang(String caId, String maCa, String ngay, String thuNgan, String trangThai,
                               long tienMat, long chuyenKhoan, long the, long lechKet) {}

    public record BangThang(String locationId, String ky, boolean daChot, String chotLuc, String chotBoi,
                            String chotGhiChu, int soKhoan, int soKhop, int soLech, int soChua,
                            List<TongPhuongThuc> tong, List<CaTrongThang> ca, List<KhoanDoiSoat> khoan) {}
}
