package vn.vfl.crm.service.membership;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Values of {@code order_items.start_approval_status} (V89). */
public final class StartApproval {

    public static final String PENDING = "pending";
    public static final String APPROVED = "approved";
    public static final String REJECTED = "rejected";

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private StartApproval() {}

    /** A date as staff read it: dd/MM/yyyy, Vietnam time. */
    public static String ngay(OffsetDateTime t) {
        return t.atZoneSameInstant(VN).format(DATE);
    }
}
