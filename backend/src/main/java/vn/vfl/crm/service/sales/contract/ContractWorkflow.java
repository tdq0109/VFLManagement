package vn.vfl.crm.service.sales.contract;

import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.service.tien.TuVungDotC;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Máy trạng thái tiến trình hợp đồng (FL07).
 *
 * <h2>Bảng chuyển, không phải một chuỗi if</h2>
 *
 * Mỗi lệnh chỉ hợp lệ ở một số trạng thái. Viết luật đó thành dữ liệu thay vì rải các câu
 * {@code if} khắp service có hai cái lợi cụ thể: màn hình hỏi được "tôi làm gì tiếp theo"
 * ({@link #allowedActions}) bằng đúng nguồn mà lệnh dùng để từ chối, nên nút hiện ra và lệnh
 * chạy được không bao giờ lệch nhau; và thêm một bước mới là sửa một chỗ.
 *
 * <h2>Những đường KHÔNG có ở đây</h2>
 *
 * FL07: "Không cho nhảy draft → completed, sửa sau confirm-sale hoặc hủy sau phát hành bằng
 * endpoint đơn giản." Chúng vắng mặt trong bảng dưới đây là cố ý, không phải bỏ sót:
 *
 * <ul>
 *   <li>{@code draft → completed} — cấp gói mà chưa ai thu tiền hay ký;</li>
 *   <li>{@code UPDATE} sau {@code awaiting_payment} — sửa nội dung đã chốt bán;</li>
 *   <li>{@code VOID} sau {@code issued} — huỷ một chứng từ đã phát hành ra ngoài.</li>
 * </ul>
 *
 * Việc huỷ sau phát hành vẫn có thể cần, nhưng nó là một nghiệp vụ điều chỉnh có chứng từ
 * riêng, không phải cùng một nút.
 */
public final class ContractWorkflow {

    public static final String DRAFT = "draft";
    public static final String AWAITING_PAYMENT = "awaiting_payment";
    public static final String ISSUED = "issued";
    public static final String SIGNED = "signed";
    /**
     * Đã ký, gói đã cấp nhưng chưa sống (QĐ10, V35). TRẠNG THÁI LƯU — trước V35 nó được suy từ
     * {@code signed} + gói pending, nên hợp đồng có gói hẹn ngày lại mang {@code completed} ("Đang
     * hiệu lực") trong khi khách chưa vào cửa được. Không lệnh nào nhảy tay vào đây: nó là kết quả
     * của SIGN / xác nhận thanh toán khi còn gói {@code pending|scheduled}.
     */
    public static final String AWAITING_ACTIVATION = TuVungDotC.HD_AWAITING_ACTIVATION;
    /** "Đã kích hoạt" (FE {@code da-kich-hoat}) — tên DB giữ nguyên {@code completed}. */
    public static final String COMPLETED = "completed";
    public static final String VOID = "void";
    /**
     * Đã chấm dứt (CRM-12): MỌI gói sinh từ đơn đã huỷ. Điểm dừng — chỉ
     * {@link HopDongChamDutService} đưa hợp đồng tới đây, không lệnh FE nào.
     */
    public static final String TERMINATED = TuVungDotC.HD_TERMINATED;

    /** Lệnh của tiến trình. Tên khớp endpoint ở TK03. */
    public enum Command {
        UPDATE("update"),
        CONFIRM_SALE("confirm-sale"),
        ISSUE("issue"),
        SIGN("sign"),
        COMPLETE("complete"),
        VOID_CONTRACT("void");

        private final String wire;

        Command(String wire) {
            this.wire = wire;
        }

        /** Tên gửi cho FE trong {@code allowedActions}. */
        public String wire() {
            return wire;
        }
    }

    /**
     * Trạng thái hợp lệ để chạy từng lệnh, và trạng thái sau khi chạy.
     *
     * <p>{@code UPDATE} giữ nguyên {@code draft}: nó sửa nội dung, không đẩy tiến trình.
     */
    private static final Map<Command, Transition> TRANSITIONS = Map.of(
            Command.UPDATE, new Transition(Set.of(DRAFT), DRAFT),
            Command.CONFIRM_SALE, new Transition(Set.of(DRAFT), AWAITING_PAYMENT),
            Command.ISSUE, new Transition(Set.of(AWAITING_PAYMENT), ISSUED),
            Command.SIGN, new Transition(Set.of(ISSUED), SIGNED),
            /* COMPLETE = "kích hoạt / thử lại": từ `signed` (hợp đồng ký khi chưa cấp gói) hoặc
               `awaiting_activation` (gói còn vướng). Đích ghi `completed` nhưng lệnh chỉ thật sự
               đóng hợp đồng khi mọi gói đã sống — gói còn hẹn ngày thì hợp đồng ở lại
               `awaiting_activation` (ContractPaymentConfirmationService quyết). */
            Command.COMPLETE, new Transition(Set.of(SIGNED, AWAITING_ACTIVATION), COMPLETED),
            // Chỉ huỷ được khi chứng từ chưa ra khỏi hệ thống.
            Command.VOID_CONTRACT, new Transition(Set.of(DRAFT, AWAITING_PAYMENT), VOID));

    private record Transition(Set<String> from, String to) {
    }

    private ContractWorkflow() {
    }

    /**
     * Trạng thái sau khi chạy {@code command} từ {@code current}.
     *
     * @throws StateConflictException nếu lệnh không hợp lệ ở trạng thái hiện tại. Mã
     *         {@code INVALID_TRANSITION} theo TK04
     */
    public static String next(String current, Command command) {
        Transition t = TRANSITIONS.get(command);
        if (t == null || !t.from().contains(current)) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Không thực hiện được '" + command.wire() + "' khi hợp đồng đang ở trạng thái '"
                            + current + "'. Hợp lệ khi: "
                            + (t == null ? "—" : String.join(", ", t.from())) + ".");
        }
        return t.to();
    }

    /** {@code command} chạy được ở {@code current} không — không ném, dùng để dựng UI. */
    public static boolean allows(String current, Command command) {
        Transition t = TRANSITIONS.get(command);
        return t != null && t.from().contains(current);
    }

    /**
     * Các lệnh chạy được ở trạng thái này, theo thứ tự quy trình.
     *
     * <p>Trả về cho FE dưới tên {@code allowedActions}. UI01: "Chỉ hiện hành động theo
     * allowedActions BE; BE vẫn kiểm lại khi ghi" — danh sách này là gợi ý hiển thị, không
     * phải sự cho phép. Quyền vẫn được kiểm ở từng lệnh: một người thấy nút "hoàn tất" vì hợp
     * đồng đang ở đúng bước vẫn có thể thiếu grant để bấm nó.
     */
    public static List<String> allowedActions(String current) {
        return List.of(Command.UPDATE, Command.CONFIRM_SALE, Command.ISSUE,
                        Command.SIGN, Command.COMPLETE, Command.VOID_CONTRACT).stream()
                .filter(c -> allows(current, c))
                .map(Command::wire)
                .toList();
    }

    /**
     * Trạng thái CHỨNG TỪ ({@code contracts.status}) đi kèm một trạng thái tiến trình.
     *
     * <p>{@code ck_contracts_workflow_pair} bắt hai trường phải nhất quán, nên đây là nơi duy
     * nhất quyết định cặp đó — để không chỗ nào đặt một trường mà quên trường kia rồi nhận
     * một lỗi ràng buộc DB khó lần.
     */
    public static String documentStatusFor(String workflowStatus) {
        /* Đọc bảng chung của đợt C (TuVungDotC.HD_CHUNG_TU) thay vì tự viết switch: cùng một cặp
           giá trị mà ck_contracts_workflow_pair của V35 kiểm, nên không có đường nào để hai nơi
           nói khác nhau về `awaiting_activation` / `terminated`. */
        String chungTu = workflowStatus == null ? null : TuVungDotC.HD_CHUNG_TU.get(workflowStatus);
        return chungTu == null ? "draft" : chungTu;
    }

    /** Hợp đồng đã ra khỏi luồng: không lệnh nào chạy tiếp (đã huỷ / đã chấm dứt). */
    public static boolean laDiemDung(String workflowStatus) {
        return VOID.equals(workflowStatus) || TERMINATED.equals(workflowStatus);
    }

    /** Đã qua bước ký (đã ký / chờ kích hoạt / đã kích hoạt / đã chấm dứt sau khi kích hoạt). */
    public static boolean daQuaKy(String workflowStatus) {
        return SIGNED.equals(workflowStatus) || AWAITING_ACTIVATION.equals(workflowStatus)
                || COMPLETED.equals(workflowStatus) || TERMINATED.equals(workflowStatus);
    }
}
