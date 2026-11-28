package vn.vfl.crm.dto.hoivien;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Member profile response — flat JSON, FE field names (contract schema
 * {@code HoiVienResponse}). Envelope stays flat, not {@code ApiResponse}.
 *
 * <p>{@code soDienThoai} and {@code email} are masked unless the caller holds contact-read
 * permission at the member's branch; see {@code MemberContactMasker}.
 *
 * <p>{@code trangThai} is one of {@code dang-hoat-dong} / {@code bi-khoa} / {@code luu-tru}.
 * It is {@code null} only for a row whose stored status is outside the domain — such a row is
 * a reconciliation item, and BE-03 refuses to report it as active.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HoiVienResponse {
    /** ID HỒ SƠ HỘI VIÊN (member). KHÔNG phải customerId — xem {@link #customerId}. */
    private String id;

    /**
     * ID KHÁCH HÀNG đứng sau hồ sơ hội viên này.
     *
     * <p>Hai ID khác nhau và không thay thế nhau được. Màn hợp đồng chọn một HỘI VIÊN nhưng
     * đơn hàng ({@code orders.customer_id}) cần KHÁCH HÀNG — thiếu trường này thì frontend
     * hoặc phải gửi nhầm memberId vào chỗ customerId, hoặc phải gọi thêm một lượt để tra.
     * Cái thứ nhất là lỗi dữ liệu im lặng; cái thứ hai là một lượt gọi thừa cho mỗi lần mở
     * form.
     */
    private String customerId;

    private String maHoiVien;
    private String hoTen;
    private String soDienThoai;
    private String email;
    private String gioiTinh;
    private String ngaySinh;
    private String locationId;
    private String locationName;
    private String trangThai;
    private String ngayThamGia;
    private String ghiChu;

    /**
     * [BE-03, additive] The record's own version, to be echoed back as
     * {@code expectedUpdatedAt} on the status command. Without it the client has no
     * legitimate value to send and would be tempted to use {@code now()}.
     */
    private OffsetDateTime updatedAt;

    /** True when the caller is seeing masked contact values rather than the real ones. */
    private Boolean contactMasked;

    /**
     * True when the member holds no package at all.
     *
     * <p>Derived, never stored: {@code ck_members_1} restricts {@code members.status} to
     * active/blocked/archived, so "chưa có gói" cannot be a status without breaking the
     * constraint. A member created by hand starts here until a package is granted.
     */
    private Boolean chuaCoGoi;

    // ── 27/11/2026: gói còn hạn + take care (màn danh sách Hội viên) ──

    /**
     * Gói còn hạn (đang dùng hoặc bảo lưu, ngày hết hạn chưa qua), hết hạn sớm trước. Rỗng khi không có gói
     * nào còn hạn. Màn hiện 2 gói đầu và "+n".
     */
    private java.util.List<GoiConHan> goiConHan;
    /** Ngày hết hạn xa nhất trong các gói còn hạn (YYYY-MM-DD, giờ Việt Nam); null khi không có gói còn hạn. */
    private String ngayHetHan;
    /** Sale đang được giao chăm sóc (care_sale) trên một gói của hội viên; ưu tiên gói còn hạn, hết hạn xa nhất. */
    private String saleTakeCareTen;
    /** PT đang được giao (trainer) trên một gói của hội viên; cùng luật chọn như sale. */
    private String ptTakeCareTen;
    /** Lần take care gần nhất với vai trò Sale. */
    private OffsetDateTime saleTakeCareLuc;
    private String saleTakeCareGhiChu;
    /** Lần take care gần nhất với vai trò PT. */
    private OffsetDateTime ptTakeCareLuc;
    private String ptTakeCareGhiChu;
    /**
     * Chỉ có ở chi tiết: vai trò người đang xem được ghi take care ({@code sale}, {@code pt}). Rỗng = không ghi
     * được. Sale / PT phụ trách ghi đúng vai trò của mình; người có MEMBER_MANAGE ghi được cả hai.
     */
    private java.util.List<String> takeCareDuocGhi;
    /**
     * Chỉ có ở chi tiết: người đang xem có {@code MEMBER_MANAGE} với hội viên — sửa / xoá lần take care và đổi
     * người take care được.
     */
    private boolean takeCareQuanLy;

    /** Một gói còn hạn: tên (theo dòng hợp đồng) và ngày hết hạn. */
    public record GoiConHan(String ten, String hetHan) {}
}
