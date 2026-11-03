package vn.vfl.crm.service.sales.contract;

import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.service.sales.contract.ContractWorkflow.Command;
import vn.vfl.crm.service.tien.TuVungDotC;

/**
 * Ánh xạ giữa từ vựng trạng thái của frontend và {@code contracts.workflow_status}.
 *
 * <h2>Ba bộ từ vựng, và vì sao chúng khác nhau</h2>
 *
 * <pre>
 *   frontend (8 + 2)      workflow_status (V35)       orders.status (3)
 *   ─────────────────────────────────────────────────────────────────
 *   bao-gia          →    draft                   →   draft
 *   cho-thu-tien     →    awaiting_payment        →   confirmed
 *   cho-xac-minh     →    awaiting_payment*       →   confirmed
 *   da-phat-hanh     →    issued                  →   confirmed
 *   da-ky            →    signed                  →   confirmed
 *   cho-kich-hoat    →    awaiting_activation     →   confirmed
 *   da-kich-hoat     →    completed               →   confirmed
 *   da-huy           →    void                    →   cancelled
 *   da-cham-dut      →    terminated              →   confirmed
 *   tam-dung         →    (không có)
 * </pre>
 *
 * <p>* {@code cho-xac-minh} KHÔNG phải một trạng thái lưu trong bảng. Nó là
 * {@code awaiting_payment} cộng thêm điều kiện "có phiếu thu đang chờ xác minh". FL07 nói rõ:
 * <em>"Pending verification tính từ tình trạng phiếu và hiển thị trong bước thanh toán, không
 * coi là 'đã thu'"</em>. Thêm một cột DB cho nó sẽ tạo ra hai nguồn sự thật cho cùng một câu
 * hỏi, và chúng sẽ lệch nhau ở lần đầu có ai đó huỷ một phiếu thu.
 *
 * <h2>"Chờ kích hoạt" nay là trạng thái LƯU (QĐ10, V35)</h2>
 *
 * Trước V35, "Chờ kích hoạt" được suy từ {@code signed} + gói {@code pending}, còn gói hẹn ngày
 * ({@code scheduled}) thì hợp đồng đã {@code completed} — màn báo "Đang hiệu lực" cho một khách
 * chưa vào cửa được (sai QĐ10). Nay đường ký / xác nhận thanh toán ghi thẳng
 * {@code awaiting_activation}, và lượt quét gói tới ngày đóng hợp đồng (HopDongKichHoatListener).
 * Bỏ suy luận ở đây vì giữ cả hai là hai nguồn sự thật.
 *
 * <h2>"Đã kích hoạt" thay "Đang hiệu lực / Hoàn tất" (G12)</h2>
 *
 * FE nay nhận {@code da-kich-hoat}. BE vẫn NHẬN {@code dang-hieu-luc} ở đầu vào (bộ lọc, lệnh
 * chuyển) tới hết đợt C để không vỡ liên kết / bộ lọc đã lưu; đầu ra luôn là tên mới.
 *
 * <p>{@code tam-dung} chưa có tương ứng ở backend. Nó là một nghiệp vụ tạm ngưng hợp đồng
 * chưa được thiết kế; ánh xạ bừa nó vào {@code void} sẽ biến "tạm dừng" thành "huỷ" — một
 * thao tác không hoàn tác được. Nên ở đây nó bị từ chối thẳng.
 */
public final class TrangThaiHopDong {

    public static final String BAO_GIA = TuVungDotC.FE_HD_BAO_GIA;
    public static final String CHO_THU_TIEN = TuVungDotC.FE_HD_CHO_THU_TIEN;
    public static final String CHO_XAC_MINH = TuVungDotC.FE_HD_CHO_XAC_MINH;
    public static final String DA_PHAT_HANH = TuVungDotC.FE_HD_DA_PHAT_HANH;
    public static final String DA_KY = TuVungDotC.FE_HD_DA_KY;
    public static final String CHO_KICH_HOAT = TuVungDotC.FE_HD_CHO_KICH_HOAT;
    public static final String DA_KICH_HOAT = TuVungDotC.FE_HD_DA_KICH_HOAT;
    /** Tên CŨ của {@link #DA_KICH_HOAT} — chỉ còn được NHẬN ở đầu vào, không bao giờ trả ra. */
    public static final String DANG_HIEU_LUC = TuVungDotC.FE_HD_DANG_HIEU_LUC_CU;
    public static final String DA_HUY = TuVungDotC.FE_HD_DA_HUY;
    public static final String DA_CHAM_DUT = TuVungDotC.FE_HD_DA_CHAM_DUT;
    public static final String TAM_DUNG = "tam-dung";

    /** Hành động "sửa báo giá" và "ghi phiếu thu" trong {@code allowedActions} — không phải trạng thái. */
    public static final String HANH_DONG_SUA = "sua";
    public static final String HANH_DONG_THU_TIEN = "thu-tien";

    private TrangThaiHopDong() {
    }

    /**
     * Trạng thái hiển thị cho frontend, suy từ tiến trình và tình trạng phiếu thu.
     *
     * @param workflowStatus {@code contracts.workflow_status}
     * @param coPhieuChoXacMinh có phiếu thu nào đang {@code pending} không
     */
    public static String choFrontend(String workflowStatus, boolean coPhieuChoXacMinh) {
        return switch (workflowStatus == null ? ContractWorkflow.DRAFT : workflowStatus) {
            case ContractWorkflow.DRAFT -> BAO_GIA;
            // Cùng một workflow_status, hai cách hiển thị — khác nhau ở chỗ tiền đã được ghi
            // nhận chưa. Người thu ngân cần thấy sự khác biệt đó trên danh sách.
            case ContractWorkflow.AWAITING_PAYMENT -> coPhieuChoXacMinh ? CHO_XAC_MINH : CHO_THU_TIEN;
            case ContractWorkflow.ISSUED -> DA_PHAT_HANH;
            case ContractWorkflow.SIGNED -> DA_KY;
            case ContractWorkflow.AWAITING_ACTIVATION -> CHO_KICH_HOAT;
            case ContractWorkflow.COMPLETED -> DA_KICH_HOAT;
            case ContractWorkflow.VOID -> DA_HUY;
            case ContractWorkflow.TERMINATED -> DA_CHAM_DUT;
            default -> BAO_GIA;
        };
    }

    /**
     * Bản cũ nhận thêm cờ "còn gói chưa sống" để SUY "Chờ kích hoạt" từ {@code signed}. Từ V35
     * trạng thái đó được lưu, nên cờ bị bỏ qua; giữ chữ ký để bên gọi cũ không gãy.
     *
     * @deprecated dùng {@link #choFrontend(String, boolean)}
     */
    @Deprecated
    public static String choFrontend(String workflowStatus, boolean coPhieuChoXacMinh,
                                     boolean coGoiChoKichHoat) {
        return choFrontend(workflowStatus, coPhieuChoXacMinh);
    }

    /**
     * {@code workflow_status} cho bộ lọc danh sách ({@code GET /contracts?status=}).
     *
     * <p>Nhận cả tên cũ {@code dang-hieu-luc} (G12). {@code null} = không lọc (giá trị lạ cũng
     * không lọc, như bản cũ: bộ lọc sai không được biến thành "không có hợp đồng nào").
     */
    public static String workflowChoBoLoc(String trangThaiFe) {
        if (trangThaiFe == null || trangThaiFe.isBlank()) return null;
        return switch (trangThaiFe.trim()) {
            case BAO_GIA -> ContractWorkflow.DRAFT;
            case CHO_THU_TIEN, CHO_XAC_MINH -> ContractWorkflow.AWAITING_PAYMENT;
            case DA_PHAT_HANH -> ContractWorkflow.ISSUED;
            case DA_KY -> ContractWorkflow.SIGNED;
            case CHO_KICH_HOAT -> ContractWorkflow.AWAITING_ACTIVATION;
            case DA_KICH_HOAT, DANG_HIEU_LUC -> ContractWorkflow.COMPLETED;
            case DA_HUY -> ContractWorkflow.VOID;
            case DA_CHAM_DUT -> ContractWorkflow.TERMINATED;
            default -> null;
        };
    }

    /**
     * Lệnh tiến trình tương ứng với trạng thái đích mà frontend yêu cầu.
     *
     * <p>{@code cho-xac-minh} trả {@code null}: nó không đẩy tiến trình, chỉ phản ánh việc đã
     * có phiếu thu. Bên gọi xử lý riêng.
     *
     * @throws FieldValidationException khi trạng thái đích không có đường đi ở backend
     */
    public static Command lenhCho(String den) {
        if (den == null || den.isBlank()) {
            throw new FieldValidationException("den", "Thiếu trạng thái đích.");
        }
        return switch (den.trim()) {
            case CHO_THU_TIEN -> Command.CONFIRM_SALE;
            case CHO_XAC_MINH -> null;
            case DA_PHAT_HANH -> Command.ISSUE;
            case DA_KY -> Command.SIGN;
            // "Kích hoạt / thử lại" — nhận cả tên cũ (G12).
            case DA_KICH_HOAT, DANG_HIEU_LUC -> Command.COMPLETE;
            case DA_HUY -> Command.VOID_CONTRACT;
            /* Hai trạng thái do HỆ THỐNG đặt, không ai bấm để tới: Chờ kích hoạt là kết quả của
               ký khi gói chưa tới ngày (6.12), Đã chấm dứt là kết quả của huỷ mọi gói (MEM-10). */
            case CHO_KICH_HOAT -> throw new FieldValidationException("den",
                    "Chờ kích hoạt do hệ thống đặt sau khi ký; không chuyển tay được.");
            case DA_CHAM_DUT -> throw new FieldValidationException("den",
                    "Hợp đồng chỉ chấm dứt khi mọi gói đã huỷ (luồng huỷ gói), không chuyển tay được.");
            case TAM_DUNG -> throw new FieldValidationException("den",
                    "Tạm dừng hợp đồng chưa được thiết kế ở backend. Không ánh xạ sang huỷ vì "
                            + "huỷ là thao tác không hoàn tác được.");
            case BAO_GIA -> throw new FieldValidationException("den",
                    "Không quay lại báo giá sau khi đã chốt bán.");
            default -> throw new FieldValidationException("den",
                    "Trạng thái đích không hợp lệ: " + den);
        };
    }

    /** Hành động frontend được phép hiện, suy từ tiến trình hiện tại (chưa lọc quyền huỷ). */
    public static java.util.List<String> hanhDongChoPhep(String workflowStatus) {
        return hanhDongChoPhep(workflowStatus, true);
    }

    /**
     * Hành động frontend được phép hiện.
     *
     * @param duocHuy người xem có đúng mã huỷ theo trạng thái hiện tại không (ORD-03: nháp →
     *                {@code ORDER_CANCEL_DRAFT}, đã chốt chưa thu → {@code ORDER_CANCEL_CONFIRMED}).
     *                Nút huỷ là nút không quay lại được — không bày cho người chắc chắn nhận 403.
     */
    public static java.util.List<String> hanhDongChoPhep(String workflowStatus, boolean duocHuy) {
        return hanhDongChoPhep(workflowStatus, duocHuy, false);
    }

    /**
     * @param conNo hợp đồng còn tiền phải thu (03/11 — đặt cọc / trả góp): sau phát hành / ký / kích hoạt vẫn
     *              ghi phiếu thu được cho phần còn lại.
     */
    public static java.util.List<String> hanhDongChoPhep(String workflowStatus, boolean duocHuy, boolean conNo) {
        java.util.List<String> ra = new java.util.ArrayList<>();
        String wf = workflowStatus == null ? ContractWorkflow.DRAFT : workflowStatus;
        if (ContractWorkflow.allows(wf, Command.UPDATE)) ra.add(HANH_DONG_SUA);
        if (ContractWorkflow.allows(wf, Command.CONFIRM_SALE)) ra.add(CHO_THU_TIEN);
        if (ContractWorkflow.allows(wf, Command.ISSUE)) ra.add(DA_PHAT_HANH);
        if (ContractWorkflow.allows(wf, Command.SIGN)) ra.add(DA_KY);
        if (ContractWorkflow.allows(wf, Command.COMPLETE)) ra.add(DA_KICH_HOAT);
        if (duocHuy && ContractWorkflow.allows(wf, Command.VOID_CONTRACT)) ra.add(DA_HUY);
        // Ghi phiếu thu không phải một bước tiến trình, nhưng màn cần biết có được ghi không.
        if (ContractWorkflow.AWAITING_PAYMENT.equals(wf)
                || (conNo && (ContractWorkflow.ISSUED.equals(wf) || ContractWorkflow.daQuaKy(wf))
                    && !ContractWorkflow.laDiemDung(wf))) {
            ra.add(HANH_DONG_THU_TIEN);
        }
        return ra;
    }
}
