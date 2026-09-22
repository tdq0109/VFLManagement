package vn.vfl.crm.service.sales.contract;

import vn.vfl.crm.exception.StateConflictException;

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
    public static final String COMPLETED = "completed";
    public static final String VOID = "void";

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
            Command.COMPLETE, new Transition(Set.of(SIGNED), COMPLETED),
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
        return switch (workflowStatus) {
            case SIGNED, COMPLETED -> "signed";
            case VOID -> "void";
            default -> "draft";
        };
    }
}
