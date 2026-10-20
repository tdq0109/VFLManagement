package vn.vfl.crm.service.sales.contract;

import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.util.List;

/**
 * Ba mã quyền riêng của hợp đồng, và các mã cũ chúng thay thế.
 *
 * <h2>Vấn đề</h2>
 *
 * Trước V14, "được xem hợp đồng" dùng chung mã với "được tạo đơn hàng"
 * ({@code ORDER_CREATE}), và "được ký hợp đồng" dùng chung mã với "được ghi dữ liệu bán hàng"
 * ({@code SALES_WRITE}). Không tenant nào tách được hai việc ấy: một kế toán cần đọc hợp đồng
 * để đối chiếu công nợ buộc phải nhận luôn quyền lập đơn, còn một lễ tân được lập đơn thì đọc
 * được mọi điều khoản của mọi hợp đồng. §4 của thiết kế gọi đích danh chuyện này.
 *
 * <h2>Vì sao chấp nhận cả mã mới lẫn mã cũ</h2>
 *
 * V14 chỉ ghi mã vào danh mục; nó KHÔNG cấp cho vai trò nào, vì cấp quyền là quyết định của
 * chủ dự án chứ không phải hệ quả của một lần deploy. Nghĩa là tại thời điểm deploy, KHÔNG một
 * người dùng nào có mã mới. Đòi mã mới ngay sẽ tắt toàn bộ màn Hợp đồng cho tất cả mọi người.
 *
 * <p>Nên mỗi phép kiểm hỏi "có mã MỚI, hoặc có mã CŨ". Sau khi chạy
 * {@code tools/grant_contract_permissions.sql} và xác nhận người dùng đã có mã mới, phần mã cũ
 * được gỡ trong một thay đổi riêng — lúc đó việc gỡ là xoá vài dòng ở đúng một file này, không
 * phải một cuộc di trú.
 *
 * <p>Điều này KHÔNG nới quyền cho ai: tập người qua được phép kiểm hôm nay đúng bằng tập người
 * qua được hôm qua, cộng thêm những ai được cấp mã mới một cách tường minh.
 */
public final class QuyenHopDong {

    private QuyenHopDong() {
    }

    /**
     * Xem hợp đồng. Mã cũ: {@code ORDER_CREATE}, {@code SALES_WRITE}.
     *
     * <p>Đợt C thêm các mã SRS mà công việc của chúng BẮT BUỘC phải mở hợp đồng ra xem:
     * {@code CONTRACT_MANAGE} (CRM-12 — mã SRS của chính màn Hợp đồng), {@code ORDER_CANCEL_CONFIRMED}
     * (ORD-03 — Quản lý CLB huỷ đơn đã chốt), {@code DISCOUNT_APPROVE_L1/L2} (ORD-01 — người duyệt
     * giảm tay phải thấy báo giá mình duyệt), {@code PAYMENT_CONFIRM} (6.12 — Kế toán xác nhận khoản
     * thu rồi PHÁT HÀNH hợp đồng; ACCOUNTANT trên nen35 không có CONTRACT_VIEW nên lệnh phát hành chạy
     * xong lại 404 ở bước đọc và lùi cả lệnh). Trên nen35, MANAGER có ORDER_CANCEL_CONFIRMED nhưng
     * KHÔNG có CONTRACT_VIEW: thiếu dòng này thì lệnh huỷ chạy xong rồi đọc lại hợp đồng ra 404 và
     * lùi cả lệnh. Không nới cho ai ngoài những người đã được giao việc trên hợp đồng.
     */
    public static final List<String> XEM =
            List.of("CONTRACT_VIEW", "ORDER_CREATE", "SALES_WRITE", "CONTRACT_MANAGE",
                    "ORDER_CANCEL_CONFIRMED", "DISCOUNT_APPROVE_L1", "DISCOUNT_APPROVE_L2",
                    "PAYMENT_CONFIRM");

    /** Lập và sửa hợp đồng nháp. Mã cũ: {@code ORDER_CREATE}. */
    public static final List<String> TAO =
            List.of("CONTRACT_CREATE", "ORDER_CREATE");

    /** Chốt bán / phát hành / ký. Mã cũ: {@code SALES_WRITE}. */
    public static final List<String> CHOT =
            List.of("CONTRACT_CONFIRM", "SALES_WRITE");

    /**
     * Huỷ đơn NHÁP (báo giá) — ORD-03 {@code ORDER_CANCEL_DRAFT}. Giữ mã cũ của {@link #CHOT}
     * cho riêng bước nháp: người lập được huỷ báo giá của mình từ trước đợt C, và SRS 8.2 không
     * thu hẹp quyền đó.
     */
    public static final List<String> HUY_NHAP =
            List.of(vn.vfl.crm.security.authorization.MaQuyenSrs.ORDER_CANCEL_DRAFT,
                    "CONTRACT_CONFIRM", "SALES_WRITE");

    /**
     * Huỷ đơn ĐÃ CHỐT chưa thu — ORD-03 {@code ORDER_CANCEL_CONFIRMED} (Quản lý CLB). KHÔNG có
     * mã cũ tương đương: trước đợt C bước này dùng chung quyền chốt, tức người bán tự huỷ được
     * đơn đã chốt — đúng thứ SRS giao riêng cho Quản lý.
     */
    public static final List<String> HUY_DA_CHOT =
            List.of(vn.vfl.crm.security.authorization.MaQuyenSrs.ORDER_CANCEL_CONFIRMED);

    /** Mã huỷ theo trạng thái tiến trình hiện tại của hợp đồng. */
    public static List<String> huyTheoTrangThai(String workflowStatus) {
        return ContractWorkflow.DRAFT.equals(workflowStatus) ? HUY_NHAP : HUY_DA_CHOT;
    }

    /**
     * Người này có ít nhất một trong các mã, tại CLB đã cho.
     *
     * <p>{@code branchId} null = kiểm ở cấp tenant, theo quy ước của
     * {@link PermissionEvaluator}.
     */
    public static boolean co(PermissionEvaluator evaluator, TenantUserPrincipal principal,
                             List<String> ma, Long branchId) {
        for (String m : ma) {
            if (evaluator.hasPermission(principal, m, branchId)) return true;
        }
        return false;
    }

    /**
     * Như {@link #co} nhưng ném 403 khi không có mã nào.
     *
     * <p>Thông báo nêu mã MỚI, không nêu mã cũ: mã cũ là tạm thời và sẽ biến mất, còn thứ
     * người quản trị cần đi cấp là mã mới.
     */
    public static void doiHoi(PermissionEvaluator evaluator, TenantUserPrincipal principal,
                              List<String> ma, Long branchId) {
        if (!co(evaluator, principal, ma, branchId)) {
            throw new vn.vfl.crm.exception.InsufficientScopeException(ma.get(0), branchId);
        }
    }
}
