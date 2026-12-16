package vn.vfl.crm.dto.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Hợp đồng dây của màn Tài khoản (`CRM-VFL/src/features/tai-khoan/types.ts`).
 *
 * <h2>Tài khoản ≠ nhân viên</h2>
 *
 * Màn Nhân viên ({@code /v1/employees}) quản lý HỒ SƠ con người: họ tên, CLB nhà, ngày vào làm.
 * Màn này quản lý LỐI VÀO hệ thống: một dòng {@code users} với {@code login}, mật khẩu băm, cờ
 * {@code is_active} và các vai trò gắn vào nó. Hai thứ đó không phải một: có nhân viên không
 * bao giờ đăng nhập (HLV thời vụ), và có tài khoản không gắn nhân viên nào (tài khoản tích hợp,
 * tài khoản quầy dùng chung). Gộp chúng lại một màn sẽ buộc phải tạo hồ sơ nhân viên giả cho
 * mọi tài khoản kỹ thuật, và buộc phải cấp lối vào cho mọi người có hồ sơ.
 *
 * <h2>Vì sao DTO mang tên tiếng Việt và không bọc {@code ApiResponse}</h2>
 *
 * Cùng quy ước {@code HopDongViews} / {@code SanPhamViews} / {@code LeadViews}: DTO khớp đúng
 * hình dạng frontend nên không có tầng map ở giữa để hai contract trôi khỏi nhau. Các endpoint
 * {@code /v1/roles} cũ bọc {@code ApiResponse<T>}; màn này trả thẳng thân, giống mọi màn khác
 * mà frontend đang đọc, để {@code lib/api} không phải biết hai kiểu vỏ.
 *
 * <h2>Mật khẩu chỉ đi một chiều</h2>
 *
 * Không record nào dưới đây có trường mật khẩu ở chiều TRẢ VỀ. {@code passwordHash} không rời
 * khỏi backend, kể cả dạng băm: một hash lọt ra ngoài là một hash có thể đem đi dò offline.
 */
public final class TaiKhoanViews {

    private TaiKhoanViews() {
    }

    /** Vai trò trong tenant. {@code ma} là {@code app_roles.code} — thứ JWT mang đi. */
    public record VaiTro(String id, String ma, String ten) {
    }

    /**
     * Vai trò gắn tại MỘT CLB.
     *
     * <p>Vai trò cấp tenant có hiệu lực ở mọi CLB; vai trò cấp CLB chỉ có hiệu lực tại CLB đó —
     * xem {@code PermissionEvaluator}: "Permission at branch A does NOT grant access at branch
     * B". Màn phải hiện được sự khác biệt đó, nếu không người gán sẽ tưởng mình vừa cấp quyền
     * toàn hệ thống trong khi thực tế chỉ cấp cho một CLB, hoặc ngược lại.
     */
    public record VaiTroClb(String locationId, String locationName, List<VaiTro> vaiTro) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaiKhoan(
            String id,
            /** {@code users.login} — duy nhất trong tenant, không duy nhất toàn hệ thống. */
            String dangNhap,
            boolean dangHoatDong,
            /** Nhân viên được gắn, null với tài khoản kỹ thuật. */
            String nhanVienId,
            String nhanVienMa,
            String nhanVienTen,
            String email,
            /** CLB nhà của nhân viên. Không phải phạm vi quyền — phạm vi nằm ở vaiTroClb. */
            String locationId,
            String locationName,
            List<VaiTro> vaiTroTenant,
            List<VaiTroClb> vaiTroClb,
            String lanDangNhapCuoi,
            String ngayTao,
            /** V87: club of a shared desk account; null for personal accounts. */
            String deskLocationId) {
    }

    /** Trang danh sách. Cùng khuôn {@code Paged<T>} frontend dùng ở các màn khác. */
    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {
    }

    /**
     * V55 — quyền riêng của một tài khoản: {@code daCap} là mã đã cấp riêng; {@code quaVaiTro} là mã tài khoản
     * đã có qua vai trò (để màn đánh dấu "đã có", khỏi cấp trùng); {@code khaDung} là danh mục mã quyền.
     */
    public record QuyenRieng(List<String> daCap, List<String> quaVaiTro,
                             List<QuyenVaiTroViews.Quyen> khaDung, List<String> nhom) {
    }

    // ═══════════════════════════════════════════════════════════════
    // Chiều gửi lên
    // ═══════════════════════════════════════════════════════════════

    /** Một cụm "vai trò nào tại CLB nào". */
    public record GanVaiTroClb(
            @NotNull(message = "Thiếu CLB") Long locationId,
            List<Long> vaiTroIds) {
    }

    /**
     * Tạo tài khoản.
     *
     * <p>KHÔNG có {@code tenantId}: tenant lấy từ phiên đăng nhập. {@code /auth/register} nhận
     * {@code tenantId} từ thân yêu cầu — nghĩa là một ADMIN của tenant A tạo được tài khoản
     * trong tenant B, và các bảng {@code users}/{@code app_roles} không bật RLS nên không có
     * lưới đỡ nào ở tầng dưới.
     */
    public record TaoTaiKhoan(
            @NotBlank(message = "Thiếu tên đăng nhập") @Size(max = 254) String dangNhap,
            @NotBlank(message = "Thiếu mật khẩu")
            @Size(min = 8, max = 128, message = "Mật khẩu dài 8–128 ký tự") String matKhau,
            Long nhanVienId,
            List<Long> vaiTroTenantIds,
            List<GanVaiTroClb> vaiTroClb,
            /** V87: set = the shared desk account of this club. It gets the RECEPTION role there and
                no employee; the role fields above are ignored. */
            Long deskLocationId) {
    }

    /** Đặt lại toàn bộ vai trò của một tài khoản. Danh sách rỗng = gỡ hết. */
    public record DoiVaiTro(
            List<Long> vaiTroTenantIds,
            List<GanVaiTroClb> vaiTroClb) {
    }

    public record DoiMatKhau(
            @NotBlank(message = "Thiếu mật khẩu mới")
            @Size(min = 8, max = 128, message = "Mật khẩu dài 8–128 ký tự") String matKhauMoi) {
    }

    public record DoiTrangThai(@NotNull(message = "Thiếu trạng thái") Boolean dangHoatDong) {
    }

    /** V55 — đặt lại toàn bộ quyền riêng của tài khoản. Danh sách rỗng = gỡ hết. */
    public record DoiQuyenRieng(List<String> quyen) {
    }
}
