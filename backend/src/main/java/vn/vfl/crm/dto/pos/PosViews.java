package vn.vfl.crm.dto.pos;

import java.util.List;

/**
 * Hình dạng JSON của nhóm Bán vé ngày tại quầy + Giám sát ca ({@code /api/v1/pos}).
 *
 * <p>Tên trường khớp {@code features/ban-hang-quay/types.ts} của frontend: id dạng chuỗi, tiền là
 * số nguyên đồng (VND), thời điểm là chuỗi ISO-8601, ngày làm việc là {@code YYYY-MM-DD}.
 * Phương thức: {@code tien-mat} | {@code chuyen-khoan} | {@code the}. Trạng thái ca:
 * {@code dang-mo} | {@code da-dong}.
 */
public final class PosViews {

    private PosViews() {}

    /* ════════════════════════ Đọc ════════════════════════ */

    /** Một dòng hàng của giao dịch. Phiếu thu hợp đồng có đúng một dòng mô tả phiếu. */
    public record DongHang(String sanPhamId, String ten, long donGia, int soLuong) {}

    /** Yêu cầu huỷ đang chờ duyệt của một giao dịch (PAY-13). */
    public record YeuCauHuyDangCho(String id, String lyDo, String nguoiYeuCauId, String nguoiYeuCauTen,
                                   String luc) {}

    /**
     * Một phiếu thu (hoặc phiếu chi) gắn vào ca.
     *
     * @param nguon       {@code quay} — bán tại quầy; {@code hop-dong} — phiếu thu tiền mặt của hợp
     *                    đồng ghi vào ca; {@code khac} — phiếu chi / hoàn
     * @param tongTien    âm với phiếu chi (hoàn tiền mặt từ két)
     * @param daHuy       phiếu đã huỷ ({@code void}) — không tính vào tổng nào
     * @param yeuCauHuy   yêu cầu huỷ đang chờ duyệt, hoặc null
     */
    public record GiaoDich(String id, String maGiaoDich, List<DongHang> dong, long tongTien, String phuongThuc,
                           String khachTen, String khachSdt, String luc, boolean daHuy, String lyDoHuy,
                           String nguon, String thuNganId, String thuNganTen, YeuCauHuyDangCho yeuCauHuy) {}

    /**
     * Ca thu ngân.
     *
     * @param cuaToi        ca do chính người đang đăng nhập giữ. Ca đang mở của người khác vẫn trả
     *                      về để người nhận ca bấm "Chuyển ca", nhưng không bán được vào đó.
     * @param tienMatKyVong tiền mặt lẽ ra có trong két (tiền đầu ca + tiền mặt thu − tiền mặt chi).
     *                      Frontend tự tính lại từ giaoDich; số này để đối chiếu.
     */
    public record CaThuNgan(String id, String maCa, String thuNganId, String thuNganTen, String locationId,
                            String locationName, String ngayLamViec, String moLuc, String dongLuc,
                            long tienDauCa, Long tienDemCuoiCa, String ghiChuDongCa, String trangThai,
                            boolean cuaToi, String nhanTuCaId, String nguoiDongId, String nguoiDongTen,
                            long tienMatKyVong, int soYeuCauHuyCho, List<GiaoDich> giaoDich,
                            /* PAY-15: người thứ hai đối soát (khác người thu); null = chưa đối soát. */
                            String doiSoatLuc, String nguoiDoiSoatTen, String ghiChuDoiSoat,
                            /* SRS v2.2 (sau demo): chốt ca tổng hợp cả tiền mặt, chuyển khoản, thẻ — thu − chi —
                               để cuối tháng kế toán đối chiếu (PAY-23). Chuyển khoản / thẻ không qua két nên tính
                               theo người thu + CLB + khung giờ của ca. */
                            long tongTienMat, long tongChuyenKhoan, long tongThe,
                            /* V73: opened by the system (no single holder) / closed by the system (cash not counted). */
                            boolean automatic, boolean autoClosed) {}

    /** PAY-15: đối soát ca đã chốt. Ghi chú bắt buộc khi két lệch (xem service). */
    public record DoiSoatCa(String ghiChu) {}

    /** Hàng bán được tại quầy: sản phẩm vé ngày / vé bơi / bán lẻ đang có giá hiệu lực. */
    /** {@code gia} là giá niêm yết CHƯA VAT (QĐ1); {@code thueSuat} 0..1 — VAT cộng theo dòng. */
    public record HangQuay(String id, String maSanPham, String ten, long gia, String loai, double thueSuat) {}

    public record ChotNgay(String id, String ngay, String locationId, String locationName, String chotLuc,
                           String nguoiChotId, String nguoiChotTen, String ghiChu, int soCa, long tienMat,
                           long chuyenKhoan, long the, long tienMatKyVong, long tienMatDem, long chenhLech,
                           /* V73: saved by the system; waits for a manager / accountant review (reviewedAt null). */
                           boolean automatic, String reviewedAt, String reviewerName, String reviewNote) {}

    /** V73: body of the review of an automatic day closing. */
    public record ReviewDayClosing(String note) {}

    /** V73: monthly cash summary of one club (saved by the job on the 1st of the next month). */
    public record MonthSummary(String month, String locationId, long cashIn, long transferIn, long cardIn,
                               long otherIn, long refundOut, long net, int paymentCount, int closedDayCount,
                               int unreviewedDayCount, long expectedCash, long countedCash, String savedAt) {}

    public record NgayLamViecQuay(String ngay, String locationId, List<CaThuNgan> ca, ChotNgay chotNgay) {}

    public record KetQuaChuyenCa(CaThuNgan caDaDong, CaThuNgan caMoi) {}

    /** Một yêu cầu huỷ phiếu thu, cho hàng chờ duyệt. */
    public record YeuCauHuy(String id, String trangThai, String giaoDichId, String maGiaoDich, long tongTien,
                            String phuongThuc, String nguon, String caId, String maCa, String locationId,
                            String locationName, String lyDo, String nguoiYeuCauId, String nguoiYeuCauTen,
                            String luc, String nguoiLapPhieuId, String nguoiLapPhieuTen, String nguoiQuyetId,
                            String nguoiQuyetTen, String quyetLuc, String ghiChuQuyet, boolean duyetDuoc) {}

    /* ════════════════════════ Ghi ════════════════════════ */

    public record MoCa(String locationId, Long tienDauCa) {}

    public record DongCa(Long tienDemCuoiCa, String ghiChu) {}

    public record DongBan(String sanPhamId, String ten, Long donGia, Integer soLuong) {}

    public record BanHang(List<DongBan> dong, String phuongThuc, String khachTen, String khachSdt) {}

    public record LyDo(String reason) {}

    public record GhiChu(String ghiChu) {}

    public record ChotNgayInput(String ngay, String locationId, String ghiChu) {}
}
