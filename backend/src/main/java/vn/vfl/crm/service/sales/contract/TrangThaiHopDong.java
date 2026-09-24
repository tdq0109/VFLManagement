package vn.vfl.crm.service.sales.contract;

import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.service.sales.contract.ContractWorkflow.Command;

/**
 * Ánh xạ giữa từ vựng trạng thái của frontend và {@code contracts.workflow_status}.
 *
 * <h2>Ba bộ từ vựng, và vì sao chúng khác nhau</h2>
 *
 * <pre>
 *   frontend (8)          workflow_status (6, FL07)   orders.status (3)
 *   ─────────────────────────────────────────────────────────────────
 *   bao-gia          →    draft                   →   draft
 *   cho-thu-tien     →    awaiting_payment        →   confirmed
 *   cho-xac-minh     →    awaiting_payment*       →   confirmed
 *   da-phat-hanh     →    issued                  →   confirmed
 *   da-ky            →    signed                  →   confirmed
 *   dang-hieu-luc    →    completed               →   confirmed
 *   da-huy           →    void                    →   cancelled
 *   tam-dung         →    (không có)
 * </pre>
 *
 * <p>* {@code cho-xac-minh} KHÔNG phải một trạng thái lưu trong bảng. Nó là
 * {@code awaiting_payment} cộng thêm điều kiện "có phiếu thu đang chờ xác minh". FL07 nói rõ:
 * <em>"Pending verification tính từ tình trạng phiếu và hiển thị trong bước thanh toán, không
 * coi là 'đã thu'"</em>. Thêm một cột DB cho nó sẽ tạo ra hai nguồn sự thật cho cùng một câu
 * hỏi, và chúng sẽ lệch nhau ở lần đầu có ai đó huỷ một phiếu thu.
 *
 * <p>{@code tam-dung} chưa có tương ứng ở backend. Nó là một nghiệp vụ tạm ngưng hợp đồng
 * chưa được thiết kế; ánh xạ bừa nó vào {@code void} sẽ biến "tạm dừng" thành "huỷ" — một
 * thao tác không hoàn tác được. Nên ở đây nó bị từ chối thẳng.
 */
public final class TrangThaiHopDong {

    public static final String BAO_GIA = "bao-gia";
    public static final String CHO_THU_TIEN = "cho-thu-tien";
    public static final String CHO_XAC_MINH = "cho-xac-minh";
    public static final String DA_PHAT_HANH = "da-phat-hanh";
    public static final String DA_KY = "da-ky";
    public static final String CHO_KICH_HOAT = "cho-kich-hoat";
    public static final String DANG_HIEU_LUC = "dang-hieu-luc";
    public static final String DA_HUY = "da-huy";
    public static final String TAM_DUNG = "tam-dung";

    private TrangThaiHopDong() {
    }

    /**
     * Trạng thái hiển thị cho frontend, suy từ tiến trình và tình trạng phiếu thu.
     *
     * @param workflowStatus {@code contracts.workflow_status}
     * @param coPhieuChoXacMinh có phiếu thu nào đang {@code pending} không
     */
    public static String choFrontend(String workflowStatus, boolean coPhieuChoXacMinh) {
        return choFrontend(workflowStatus, coPhieuChoXacMinh, false);
    }

    /**
     * @param coGoiChoKichHoat hợp đồng đã cấp gói nhưng còn gói nào chưa {@code active}
     */
    public static String choFrontend(String workflowStatus, boolean coPhieuChoXacMinh,
                                     boolean coGoiChoKichHoat) {
        return switch (workflowStatus == null ? ContractWorkflow.DRAFT : workflowStatus) {
            case ContractWorkflow.DRAFT -> BAO_GIA;
            // Cùng một workflow_status, hai cách hiển thị — khác nhau ở chỗ tiền đã được ghi
            // nhận chưa. Người thu ngân cần thấy sự khác biệt đó trên danh sách.
            case ContractWorkflow.AWAITING_PAYMENT -> coPhieuChoXacMinh ? CHO_XAC_MINH : CHO_THU_TIEN;
            case ContractWorkflow.ISSUED -> DA_PHAT_HANH;
            /* `signed` mang HAI nghĩa, phân biệt bằng việc đã cấp gói hay chưa:
                 · đã ký, chưa thu đủ / chưa cấp gói        → "Đã ký"
                 · đã thu đủ, đã cấp gói, gói chưa sống     → "Chờ kích hoạt"
               Nghĩa thứ hai ra đời từ quyết định 24/09 "Done hợp đồng = kích hoạt gói luôn":
               khi P02 chưa cho kích hoạt, hợp đồng dừng ở đây thay vì nhảy sang `completed`.
               Trước đó nó báo "Đang hiệu lực" trong khi gói vẫn "Chờ kích hoạt" — hai màn nói
               hai chuyện về cùng một sự việc.

               SUY RA, không lưu cột: cùng lý do với `cho-xac-minh`. Một trạng thái vừa được
               lưu vừa được suy là hai nguồn sự thật cho cùng một câu hỏi. */
            case ContractWorkflow.SIGNED -> coGoiChoKichHoat ? CHO_KICH_HOAT : DA_KY;
            case ContractWorkflow.COMPLETED -> DANG_HIEU_LUC;
            case ContractWorkflow.VOID -> DA_HUY;
            default -> BAO_GIA;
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
            case CHO_XAC_MINH, CHO_KICH_HOAT -> null;
            case DA_PHAT_HANH -> Command.ISSUE;
            case DA_KY -> Command.SIGN;
            case DANG_HIEU_LUC -> Command.COMPLETE;
            case DA_HUY -> Command.VOID_CONTRACT;
            case TAM_DUNG -> throw new FieldValidationException("den",
                    "Tạm dừng hợp đồng chưa được thiết kế ở backend. Không ánh xạ sang huỷ vì "
                            + "huỷ là thao tác không hoàn tác được.");
            case BAO_GIA -> throw new FieldValidationException("den",
                    "Không quay lại báo giá sau khi đã chốt bán.");
            default -> throw new FieldValidationException("den",
                    "Trạng thái đích không hợp lệ: " + den);
        };
    }

    /** Hành động frontend được phép hiện, suy từ tiến trình hiện tại. */
    public static java.util.List<String> hanhDongChoPhep(String workflowStatus) {
        java.util.List<String> ra = new java.util.ArrayList<>();
        String wf = workflowStatus == null ? ContractWorkflow.DRAFT : workflowStatus;
        if (ContractWorkflow.allows(wf, Command.UPDATE)) ra.add("sua");
        if (ContractWorkflow.allows(wf, Command.CONFIRM_SALE)) ra.add(CHO_THU_TIEN);
        if (ContractWorkflow.allows(wf, Command.ISSUE)) ra.add(DA_PHAT_HANH);
        if (ContractWorkflow.allows(wf, Command.SIGN)) ra.add(DA_KY);
        if (ContractWorkflow.allows(wf, Command.COMPLETE)) ra.add(DANG_HIEU_LUC);
        if (ContractWorkflow.allows(wf, Command.VOID_CONTRACT)) ra.add(DA_HUY);
        // Ghi phiếu thu không phải một bước tiến trình, nhưng màn cần biết có được ghi không.
        if (ContractWorkflow.AWAITING_PAYMENT.equals(wf)) ra.add("thu-tien");
        return ra;
    }
}
