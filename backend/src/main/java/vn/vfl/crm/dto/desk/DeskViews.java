package vn.vfl.crm.dto.desk;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Front-desk account (V87): who is on duty at a club's desk. Times are ISO-8601 instants. */
public final class DeskViews {

    private DeskViews() {
    }

    /** A receptionist whose scheduled shift at the club is running now (or starts within 30 minutes). */
    public record OnShift(String employeeId, String name, String shiftStart, String shiftEnd) {
    }

    /** The receptionist on duty on this desk computer, until the end of their shift. */
    public record Operator(String employeeId, String name, String until) {
    }

    /** Desk header: the club, who is on duty here (null = nobody), and who may take over now. */
    public record Roster(String locationId, String locationName, Operator operator, List<OnShift> onShift) {
    }

    /** The receptionist's own sign-in, typed at the start of the shift. */
    public record StartInput(
            @NotBlank(message = "Nhập tên đăng nhập hoặc email của bạn") @Size(max = 254) String login,
            @NotBlank(message = "Nhập mật khẩu của bạn") @Size(max = 128) String password) {
    }

    /** {@code token} goes back in the X-Desk-Operator header on every later call from this computer. */
    public record Started(String token, Operator operator) {
    }
}
