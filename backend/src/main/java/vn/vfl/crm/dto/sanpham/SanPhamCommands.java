package vn.vfl.crm.dto.sanpham;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Thân request của các lệnh ghi màn Sản phẩm — khớp
 * {@code CRM-VFL/src/features/san-pham/types.ts} và {@code api.ts}.

 * Kiểm tra dữ liệu làm trong service để trả lỗi field bằng tiếng Việt đúng tên
 * field frontend đang gắn.
 */
public final class SanPhamCommands {

    private SanPhamCommands() {}

    /** POST /san-pham và PUT /san-pham/{id}. Chỉ có một mức giá niêm yết; client
        cũ còn gửi {@code uuDaiToiDa} thì bị bỏ qua (ignoreUnknown). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SanPhamInput(
            String ten,
            String loai,
            String moTa,
            Long giaNiemYet,
            Double thueSuat,
            String loaiHinh,
            String nhomPt,
            Integer soThang,
            Integer thoiHanNgay,
            Integer soBuoi,
            Integer soNguoi,
            Integer gioiHanMoiNguoi,
            List<String> locationIds,
            /* PRD-01 "có cần hợp đồng". Bỏ trống = theo loại (MBS / PT có, còn lại không). */
            Boolean canHopDong,
            /* PRD-02: yyyy-MM-dd. Bỏ trống hoặc hôm nay = giá mới áp dụng ngay; ngày sau = phiên
               bản Nháp, tự có hiệu lực từ 00:00 ngày đó (giờ VN). Chỉ có nghĩa khi đổi giá. */
            String hieuLucTu,
            /* Vé trải nghiệm (CRM-08): mbs | pt | class */
            String veDichVu,
            /* theo-buoi | theo-ngay */
            String veCachTinh,
            Integer veSoBuoi,
            Integer veSoNgay,
            /* ngay-cap | lan-dau */
            String veTinhTu,
            Integer veHanDung,
            /* Phí dịch vụ dùng cho: tam-khoa | chuyen-nhuong | gia-han | nang-cap (V86) | bỏ trống (phí khác). V37. */
            String phiDung,
            /* 03/11 — đặt cọc / trả góp: % tối thiểu phải thu để phát hành, ký và kích hoạt gói
               (product_versions.activation_payment_ratio). Bỏ trống = giữ nguyên (gói mới: 100%). */
            Integer thuToiThieuPhanTram,
            /* S-15: "amount" = activationMinAmount replaces the percentage; "percent" = thuToiThieuPhanTram and
               clears the amount. Empty = keep the threshold as it is (older clients). */
            String activationMode,
            /* S-15: minimum amount (VND) to collect before issuing, signing and activating; 0..list price. */
            Long activationMinAmount) {}

    /**
     * S-15: set the activation threshold of many products at once (PUT /san-pham/activation-threshold).
     * {@code mode} "amount" uses {@code amount} (VND), "percent" uses {@code percent} (0–100).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ActivationThresholdInput(List<String> productIds, String mode, Long amount, Integer percent) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiTrangThai(String trangThai) {}

    /**
     * Bổ sung hạn dùng (tháng) cho phiên bản giá của một gói đang vướng {@code DURATION_DEFINED} — phiên bản
     * đã bán mà chưa khai thời hạn (0 tháng, 0 ngày). {@code goiId} = id gói (membership).
     */
    public record BoSungThoiHan(String goiId, Integer soThang) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KhuyenMaiInput(
            String ma,
            String ten,
            /* phan-tram | so-tien | tang-kem */
            String loaiGiam,
            /* BigDecimal, KHÔNG phải Double: đây là giá trị tiền hoặc phần trăm giảm, và
               double không biểu diễn chính xác được số thập phân thập cơ. Jackson đọc thẳng số
               JSON vào BigDecimal theo đúng chữ số trong payload, nên frontend không phải đổi. */
            java.math.BigDecimal giaTri,
            String tuNgay,
            String denNgay,
            List<String> sanPhamIds,
            Boolean kichHoat,
            /* V48 — quà tặng kèm. Bỏ trống = 0 / không tặng. `tang-kem` phải tặng ít nhất một thứ. */
            Integer tangThang,
            Integer tangBuoi,
            String quaTang,
            /* V80 — gift days. Null = 0. */
            Integer tangNgay) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiKichHoat(Boolean kichHoat) {}
}
