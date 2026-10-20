package vn.vfl.crm.service.tien;

import java.util.Map;

/**
 * Từ vựng chung của đợt C — giá trị DB ↔ giá trị FE. Giám sát sở hữu; tác nhân chỉ ĐỌC.
 * Nguồn: V35 (ràng buộc CHECK) và PHAN_CONG.md mục "Từ vựng". Đổi ở đây = đổi hợp đồng giao diện
 * giữa các tác nhân, nên chỉ giám sát được đổi.
 */
public final class TuVungDotC {

    private TuVungDotC() {
    }

    // ───────────── Hợp đồng — contracts.workflow_status (8 trạng thái + Đã chấm dứt) ─────────────
    public static final String HD_DRAFT = "draft";                       // bao-gia
    public static final String HD_AWAITING_PAYMENT = "awaiting_payment"; // cho-thu-tien / cho-xac-minh
    public static final String HD_ISSUED = "issued";                     // da-phat-hanh
    public static final String HD_SIGNED = "signed";                     // da-ky
    public static final String HD_AWAITING_ACTIVATION = "awaiting_activation"; // cho-kich-hoat (MỚI)
    public static final String HD_COMPLETED = "completed";               // da-kich-hoat (đổi nhãn)
    public static final String HD_VOID = "void";                         // da-huy
    public static final String HD_TERMINATED = "terminated";             // da-cham-dut (MỚI)

    /** contracts.status (chứng từ) đi kèm từng workflow_status — khớp ck_contracts_workflow_pair. */
    public static final Map<String, String> HD_CHUNG_TU = Map.of(
            HD_DRAFT, "draft", HD_AWAITING_PAYMENT, "draft", HD_ISSUED, "draft",
            HD_SIGNED, "signed", HD_AWAITING_ACTIVATION, "signed", HD_COMPLETED, "signed",
            HD_VOID, "void", HD_TERMINATED, "terminated");

    public static final String FE_HD_BAO_GIA = "bao-gia";
    public static final String FE_HD_CHO_THU_TIEN = "cho-thu-tien";
    public static final String FE_HD_CHO_XAC_MINH = "cho-xac-minh";
    public static final String FE_HD_DA_PHAT_HANH = "da-phat-hanh";
    public static final String FE_HD_DA_KY = "da-ky";
    public static final String FE_HD_CHO_KICH_HOAT = "cho-kich-hoat";
    public static final String FE_HD_DA_KICH_HOAT = "da-kich-hoat";
    /** Tên cũ của "Đã kích hoạt" — BE vẫn NHẬN ở đầu vào (bộ lọc, lệnh chuyển) cho tới hết đợt C. */
    public static final String FE_HD_DANG_HIEU_LUC_CU = "dang-hieu-luc";
    public static final String FE_HD_DA_HUY = "da-huy";
    public static final String FE_HD_DA_CHAM_DUT = "da-cham-dut";

    // ───────────── Yêu cầu hoàn — refund_requests ─────────────
    public static final String HOAN_REQUESTED = "requested";            // cho-duyet
    public static final String HOAN_CHIEF_APPROVED = "chief_approved";  // cho-bdh-duyet
    public static final String HOAN_APPROVED = "approved";              // da-duyet (chờ chi)
    public static final String HOAN_PAID = "paid";                      // da-chi
    public static final String HOAN_REJECTED = "rejected";              // tu-choi
    public static final String HOAN_CANCELLED = "cancelled";            // da-huy

    public static final Map<String, String> HOAN_FE = Map.of(
            HOAN_REQUESTED, "cho-duyet", HOAN_CHIEF_APPROVED, "cho-bdh-duyet", HOAN_APPROVED, "da-duyet",
            HOAN_PAID, "da-chi", HOAN_REJECTED, "tu-choi", HOAN_CANCELLED, "da-huy");

    public static final String LY_DO_HUY_GOI = "huy_goi";    // FE huy-goi
    public static final String LY_DO_THU_NHAM = "thu_nham";  // FE thu-nham
    public static final String LY_DO_TRA_THUA = "tra_thua";  // FE tra-thua

    public static final Map<String, String> LY_DO_HOAN_FE = Map.of(
            LY_DO_HUY_GOI, "huy-goi", LY_DO_THU_NHAM, "thu-nham", LY_DO_TRA_THUA, "tra-thua");

    // ───────────── Phiếu chi / phiếu thu ─────────────
    /** payments.direction của phiếu chi hoàn tiền. Số phiếu chi: {@code PC-%05d} theo công ty. */
    public static final String PHIEU_CHI_DIRECTION = "refund";
    public static final String MAU_SO_PHIEU_CHI = "PC-%05d";
    /** Số biên nhận: {@code BN-<branches.code>-<6 chữ số theo CLB>}, ví dụ BN-Q1-000001. */
    public static final String MAU_SO_BIEN_NHAN = "BN-%s-%06d";

    // ───────────── Duyệt giảm tay — discount_approval_requests ─────────────
    public static final String GIAM_PENDING = "pending";      // cho-duyet
    public static final String GIAM_APPROVED = "approved";    // da-duyet
    public static final String GIAM_REJECTED = "rejected";    // tu-choi
    public static final String GIAM_CANCELLED = "cancelled";  // da-huy
    public static final String GIAM_CAP_L1 = "L1";            // Quản lý CLB
    public static final String GIAM_CAP_L2 = "L2";            // Ban điều hành

    public static final Map<String, String> GIAM_FE = Map.of(
            GIAM_PENDING, "cho-duyet", GIAM_APPROVED, "da-duyet", GIAM_REJECTED, "tu-choi",
            GIAM_CANCELLED, "da-huy");

    // ───────────── Công nợ — v_cong_no_don.tinh_trang (đã là giá trị FE) ─────────────
    public static final String CONG_NO_KHONG_TINH = "khong-tinh";
    public static final String CONG_NO_CHUA_THU = "chua-thu";
    public static final String CONG_NO_THU_MOT_PHAN = "thu-mot-phan";
    public static final String CONG_NO_DA_THU_DU = "da-thu-du";

    // ───────────── Huỷ gói ─────────────
    public static final String HUY_GOI_KHACH = "customer";   // FE khach
    public static final String HUY_GOI_CLB = "club";         // FE clb
}
