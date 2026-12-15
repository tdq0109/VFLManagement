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
            String khachHangId,
            /* SYS-01: SĐT trùng hồ sơ khác, người tạo xác nhận là NGƯỜI KHÁC (không dùng hồ sơ cũ) */
            Boolean nguoiKhac,
            String lyDoNguoiKhac,
            /* F13 (17/11) — nhập hồ sơ ngay khi tiếp nhận, khỏi sang tab Hồ sơ khách. Đều tuỳ chọn,
               cùng ý nghĩa và cùng kiểm tra với HoSo: email; mã Quan tâm / Mục tiêu theo danh mục;
               ngân sách / tháng (VND); hồ sơ mở rộng (chỉ ô có giá trị). */
            String email,
            List<String> quanTam,
            List<String> mucTieu,
            Long nganSachThang,
            HoSoMoRong hoSoMoRong) {

        /** Dạng cũ (chưa có ô hồ sơ) — cho chỗ tạo lead từ hệ thống (lập hợp đồng trực tiếp…). */
        public TaoLead(String hoTen, String soDienThoai, String facebookUrl, String facebookPsid, String nguonId,
                       String nguonChiTietId, String nhuCau, String dichVuQuanTamId, String locationId, String saleId,
                       Boolean walkIn, String khachHangId, Boolean nguoiKhac, String lyDoNguoiKhac) {
            this(hoTen, soDienThoai, facebookUrl, facebookPsid, nguonId, nguonChiTietId, nhuCau, dichVuQuanTamId,
                    locationId, saleId, walkIn, khachHangId, nguoiKhac, lyDoNguoiKhac, null, null, null, null, null);
        }
    }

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
            String ghiChuKhach,
            /* customers.email — bỏ trống = xoá email */
            String email,
            /* CLB khách muốn tập; chỉ đổi được khi lead chưa chốt. Trống = kho chung. */
            String locationId,
            /* mã Quan tâm / Mục tiêu theo danh mục (GET /lead/danh-muc); null = giữ nguyên */
            List<String> quanTam,
            List<String> mucTieu,
            /* ngân sách / tháng, VND; null hoặc 0 = xoá */
            Long nganSachThang,
            /* hồ sơ mở rộng theo bước — chỉ các ô đổi; null = không đụng tới */
            HoSoMoRong hoSoMoRong,
            /* SYS-06: lý do khi đổi SĐT / email / địa chỉ đang có, hoặc đổi họ tên đã khoá */
            String lyDoSua,
            /* customers.address — printed on the contract. null = keep, "" = clear. */
            String diaChi,
            /* ID number (CCCD), 12 digits; null / blank = keep. Stored encrypted. */
            String cccd,
            /* ID card issue date, yyyy-MM-dd; null = keep, "" = clear. */
            String ngayCapCccd) {}

    /**
     * Hồ sơ mở rộng theo bước (Progressive Profile). Chỉ gửi các ô đổi:
     * giaTri[key] = giá trị mới (null / "" = xoá); ô đồng ý (consent) gửi true/false.
     * khongApDung[key] = lý do "Không áp dụng" (null / "" = gỡ đánh dấu).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HoSoMoRong(java.util.Map<String, Object> giaTri, java.util.Map<String, String> khongApDung) {}

    /** Việc cần làm mới của lead. nguoiLamId trống = người đang thao tác. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoViec(String tieuDe, String hanLuc, String nguoiLamId, String ghiChu) {}

    /** Sửa việc: chỉ ô nào gửi mới đổi. trangThai: open | done | cancelled. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CapNhatViec(String trangThai, String tieuDe, String hanLuc, String nguoiLamId, String ghiChu) {}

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
            String locationId,
            /* Vé trải nghiệm PT / lớp dùng cho buổi này (CRM-08) — tùy chọn. */
            String veTraiNghiemId,
            /* SRS v2.2 (PTB-02 loại hình): f0 | fa — buổi thử thứ nhất / thứ hai của lead. Trống = tự xếp. */
            String lanThu) {}

    /** Cấp vé trải nghiệm từ Lead (CRM-08). */
    public record CapVeTraiNghiem(String sanPhamId, String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KetQuaTapThu(
            /* completed | no_show */
            String trangThai,
            /* hai-long | can-nhac | khong-phu-hop */
            String ketQua) {}

    /** Một dòng sản phẩm khi lập hợp đồng. {@code donGia} KHÔNG CÒN DÙNG (từ
        26/09/2026): hệ thống chỉ bán một mức giá nên đơn giá luôn là giá niêm yết
        của bản giá đang hiệu lực; field giữ lại để client cũ gửi lên không lỗi,
        server bỏ qua giá trị. */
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
            /* Nguồn giảm cấp hợp đồng: null | "program" | "manual". D09 — đúng một nguồn. */
            String nguonGiam,
            String khuyenMaiId,
            Long soTienGiam,
            String lyDoGiam,
            /* Fingerprint nhận từ lượt preview. Khác với giá trị server tính lại = preview đã
               cũ → 409, không dùng lại số tiền cũ. Bỏ trống = chưa preview, vẫn tính được. */
            String quoteDigest,
            ThuTien thuTien,
            /* 31/10: nhiều chương trình (áp nối tiếp); có phần tử thì thay cho khuyenMaiId. */
            List<String> khuyenMaiIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChotDangKy(String hopDongId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongLead(String lyDo) {}

    /** CRM-10. ngayDuKienChot dạng YYYY-MM-DD; giaTriDuKien = 0 là xoá ước tính. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChuyenGiaiDoan(String giaiDoan, String lyDo, Long giaTriDuKien, String ngayDuKienChot) {}

    /** S-30B: go back one step. The reason is required. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record QuayLai(String lyDo) {}
}
