package vn.vfl.crm.dto.lead;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

/**
 * Hiệu suất bán hàng (dashboard lead của Quản lý) và báo cáo theo nguồn — khớp
 * {@code CRM-VFL/src/features/lead/types.ts} (khối "Hiệu suất bán hàng").
 *
 * Backend chỉ trả SỐ ĐẾM và số tiền; mọi tỉ lệ do frontend chia (hieuSuat.ts),
 * để màn Quản lý và màn "Hiệu suất của tôi" chia cùng một cách.
 * Tiền là số nguyên VND, CHƯA VAT như phần còn lại của hệ thống.
 */
public final class HieuSuatViews {

    private HieuSuatViews() {}

    /**
     * Số đếm thô của một người hoặc cả đội trong kỳ. Định nghĩa từng chỉ số:
     * xem {@code LeadHieuSuatService}.
     */
    public record ChiSo(
            long leadNhan,
            long daLienHe,
            long daBookHen,
            long daLenClb,
            long tapThu,
            long chot,
            /* null = chưa có dữ liệu — ghi ra JSON null, không bỏ field */
            Long phanHoiTbPhut,
            long doanhSoDaThu,
            long soHopDong,
            Long chiTieu,
            long quaHanChamSoc) {

        public static final ChiSo RONG = new ChiSo(0, 0, 0, 0, 0, 0, null, 0, 0, null, 0);
    }

    /** Một người bán = ChiSo phẳng + định danh (JSON phẳng như `extends` bên TS). */
    public record NguoiBan(
            String nguoiBanId,
            String hoTen,
            /* SALE | PT */
            String vaiTro,
            String locationId,
            @JsonUnwrapped ChiSo chiSo) {}

    /** GET /lead/hieu-suat */
    public record HieuSuatLead(
            String ky,
            String kyTruoc,
            int soNgayConLai,
            ChiSo tongDoi,
            ChiSo tongDoiKyTruoc,
            List<NguoiBan> nguoiBan) {}

    public record DoanhSoTuan(int tuan, String tuNgay, String denNgay, long doanhSo, boolean dangDienRa) {}

    public record Hang(int viTri, int tongSo) {}

    /** GET /lead/hieu-suat/cua-toi */
    public record HieuSuatCuaToi(
            String ky,
            String kyTruoc,
            int soNgayConLai,
            NguoiBan cuaToi,
            ChiSo cuaToiKyTruoc,
            ChiSo trungBinhDoi,
            List<DoanhSoTuan> theoTuan,
            Hang hang) {}

    /** GET /lead/hieu-suat/quay-lai (S-30B): manual returns to an earlier step, per person who did them. */
    public record QuayLaiTheoNguoi(String nguoiId, String hoTen, long soLan, String lanCuoi) {}

    public record BaoCaoQuayLai(String ky, long tong, List<QuayLaiTheoNguoi> nguoi) {}

    /** PUT /lead/hieu-suat/chi-tieu — chiTieu null hoặc 0 = xoá chỉ tiêu tháng đó. */
    public record DatChiTieu(String nguoiBanId, String ky, Long chiTieu) {}

    /* ───────────── Theo nguồn ───────────── */

    /**
     * Một nhóm lead TẠO trong kỳ (cohort) và đường đi của chúng tính tới hôm nay.
     * doanhSoDaThu = tiền đã thu (tới hôm nay) của hợp đồng gắn các lead đó.
     */
    public record ChiSoNguon(
            long leadMoi,
            long daLienHe,
            long daBookHen,
            long daLenClb,
            long tapThu,
            long chot,
            long doanhSoDaThu) {

        public static final ChiSoNguon RONG = new ChiSoNguon(0, 0, 0, 0, 0, 0, 0);

        public ChiSoNguon cong(ChiSoNguon o) {
            return new ChiSoNguon(leadMoi + o.leadMoi, daLienHe + o.daLienHe, daBookHen + o.daBookHen,
                    daLenClb + o.daLenClb, tapThu + o.tapThu, chot + o.chot, doanhSoDaThu + o.doanhSoDaThu);
        }
    }

    /** id null = lead không ghi nguồn chi tiết. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongNguonChiTiet(String id, String ma, String ten, @JsonUnwrapped ChiSoNguon chiSo) {}

    /** id null = lead không ghi nguồn. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongNguon(String id, String ma, String ten, @JsonUnwrapped ChiSoNguon chiSo,
                            List<DongNguonChiTiet> chiTiet) {}

    /** GET /lead/hieu-suat/theo-nguon */
    public record HieuSuatTheoNguon(String ky, ChiSoNguon tong, List<DongNguon> nguon) {}
}
