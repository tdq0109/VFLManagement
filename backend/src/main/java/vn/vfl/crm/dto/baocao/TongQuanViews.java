package vn.vfl.crm.dto.baocao;

import vn.vfl.crm.service.membership.renewal.GoiSapHetHanService;

import java.util.List;

/**
 * Hình dạng JSON của màn Tổng quan ({@code GET /api/v1/tong-quan}).
 *
 * <p>Tên trường khớp {@code features/tong-quan/types.ts} của frontend: tiền là số nguyên đồng, ngày là
 * {@code YYYY-MM-DD} theo giờ CLB. Mỗi khối là {@code null} khi người xem không có quyền báo cáo tương
 * ứng ở CLB nào trong phạm vi đang xem — màn ẩn khối đó, không hiện số 0 gây hiểu nhầm.
 */
public final class TongQuanViews {

    private TongQuanViews() {}

    /**
     * @param homNay ngày "hôm nay" mà các số {@code homNay} dùng (giờ CLB đang xem; nhiều CLB thì giờ VN)
     */
    public record TongQuan(String tuNgay, String denNgay, String homNay, String locationId,
                           Tien tien, CongNo congNo, HoiVien hoiVien, VaoCua vaoCua,
                           PheuLead pheuLead, SapHetHan sapHetHan) {}

    /* ── RPT-01 tiền thu thực tế ── */

    /** Thu = phiếu thu đã xác nhận; chi = phiếu chi (hoàn) đã chi; thuần = thu − chi. */
    public record SoTien(long thu, long chi, long thuan, int soPhieuThu, int soPhieuChi) {}

    public record DiemTien(String ngay, long thu, long chi, long thuan, int soPhieu) {}

    /** phuongThuc: {@code tien-mat} | {@code chuyen-khoan} | {@code the} | {@code khac}. */
    public record TheoPhuongThuc(String phuongThuc, long thu, long chi, long thuan) {}

    /** Ca thu ngân của ngày hôm nay trong phạm vi: còn mở, đã đóng, CLB đã chốt ngày / tổng CLB. */
    public record CaHomNay(int dangMo, int daDong, int soClbDaChot, int soClb) {}

    public record Tien(SoTien homNay, SoTien ky, SoTien kyTruoc, List<DiemTien> theoNgay,
                       List<TheoPhuongThuc> theoPhuongThuc, CaHomNay caHomNay) {}

    /* ── RPT-02 công nợ (chốt tại thời điểm xem) ── */

    public record CongNo(long conPhaiThu, int soDon, long choXacMinh) {}

    /* ── RPT-03 hội viên đang hoạt động (tại thời điểm xem) ── */

    public record HoiVien(int dangHoatDong) {}

    /* ── RPT-05 lượt vào cửa ── */

    public record DiemDem(String ngay, int so) {}

    public record VaoCua(int homNay, int ky, int kyTruoc, int tuChoiKy, List<DiemDem> theoNgay) {}

    /* ── RPT-04 phễu Lead ── */

    /** giaiDoan: mã stage gốc ({@code new} … {@code lost}), đúng thứ tự SRS. */
    public record GiaiDoan(String giaiDoan, int soLead) {}

    /**
     * Lead TẠO trong kỳ, xếp theo giai đoạn HIỆN TẠI.
     *
     * @param tyLeChuyenDoi % thành công ÷ tạo trong kỳ; null khi kỳ không có lead
     */
    public record PheuLead(int taoTrongKy, int taoKyTruoc, int thanhCong, Double tyLeChuyenDoi,
                           List<GiaiDoan> giaiDoan) {}

    /* ── RPT-07 gói sắp hết hạn ── */

    /** danhSach: tối đa {@code GIOI_HAN_SAP_HET_HAN} dòng gấp nhất; các số đếm tính trên toàn bộ. */
    public record SapHetHan(int tong, int goiThoiHan, int goiPt, List<GoiSapHetHanService.Dong> danhSach) {}
}
