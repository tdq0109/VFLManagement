package vn.vfl.crm.dto.lead;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Thân request của các lệnh ghi màn Khách tiềm năng — khớp
 * {@code CRM-VFL/src/features/lead/types.ts} (phần "Lệnh ghi").

 * Kiểm tra dữ liệu làm trong service (giống mockApi.ts) để trả lỗi field bằng
 * tiếng Việt đúng tên field frontend đang gắn.
 * Mốc thời gian nhận chuỗi ISO-8601 (có hoặc không có offset).
 */
public final class LeadCommands {

    private LeadCommands() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoLead(
            String hoTen,
            String soDienThoai,
            String facebookUrl,
            String facebookPsid,
            String nguonId,
            String nguonChiTietId,
            String nhuCau,
            String dichVuQuanTamId,
            String locationId,
            String saleId,
            Boolean walkIn,
            String khachHangId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HoSo(
            String hoTen,
            String soDienThoai,
            String facebookUrl,
            String nhuCau,
            String dichVuQuanTamId,
            String nguonId,
            String nguonChiTietId,
            /* customers.notes — bỏ trống/không gửi thì giữ nguyên ghi chú cũ
               (khác nhuCau: nhuCau ghi đè toàn phần). */
            String ghiChuKhach) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GiaoSale(List<String> leadIds, String saleId, String lyDo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HoatDong(
            /* call | message | meeting | note */
            String loai,
            /* answered | no_answer | busy | wrong_number | callback | interested | rejected */
            String ketQua,
            String ghiChu,
            String henLaiLuc) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LichHen(String batDau, Integer thoiLuongPhut, String nhanVienId, String ghiChu,
                          /* CLB hẹn khách tới; bỏ trống = CLB của lead / lượt gần nhất */
                          String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CapNhatLichHen(
            /* no_show | cancelled | reschedule */
            String ketQua,
            String batDauMoi,
            String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DenClb(String denLuc, String saleId, String ptId, String ghiChu, String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TapThu(
            /* club | pt */
            String loai,
            String batDau,
            String hlvId,
            String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KetQuaTapThu(
            /* completed | no_show */
            String trangThai,
            /* hai-long | can-nhac | khong-phu-hop */
            String ketQua) {}

    /** Một dòng sản phẩm khi lập hợp đồng. {@code donGia} là giá bán MỘT đơn vị,
        CHƯA VAT; bỏ trống thì lấy giá niêm yết. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongHopDong(String sanPhamId, Integer soLuong, Long donGia) {}

    /** Phiếu thu — ghi kèm lúc lập hợp đồng hoặc thu thêm sau.
        {@code phuongThuc}: tien-mat | chuyen-khoan | the. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ThuTien(
            Long soTien,
            String phuongThuc,
            String ghiChu,
            /* Khoá chống lặp do CLIENT sinh, giữ nguyên khi bấm lại hoặc mạng chập chờn.

               Bản cũ sinh UUID.randomUUID() ở server cho mỗi lượt gọi, nghĩa là mọi lần retry
               đều là một phiếu thu mới: khách bấm hai lần thì hệ thống ghi nhận đã thu gấp đôi.
               Bỏ trống thì server từ chối, không tự bịa khoá. */
            String idempotencyKey) {}

    /** Lập hợp đồng ngay trong màn Lead (khách chưa phải hội viên nên màn Hợp
        đồng không lập cho họ được). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LapHopDong(
            /* CLB ký hợp đồng; bỏ trống = CLB của lead / lượt gần nhất */
            String locationId,
            List<DongHopDong> dong,
            String ghiChu,
            /* Bán dưới giá sàn: phải bật cờ này VÀ người bấm có grant PRODUCT_SET_FLOOR */
            Boolean duyetPhaSan,
            /* Nguồn giảm cấp hợp đồng: null | "program" | "manual". D09 — đúng một nguồn. */
            String nguonGiam,
            String khuyenMaiId,
            Long soTienGiam,
            String lyDoGiam,
            /* Fingerprint nhận từ lượt preview. Khác với giá trị server tính lại = preview đã
               cũ → 409, không dùng lại số tiền cũ. Bỏ trống = chưa preview, vẫn tính được. */
            String pricingFingerprint,
            ThuTien thuTien) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChotDangKy(String hopDongId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongLead(String lyDo) {}
}
