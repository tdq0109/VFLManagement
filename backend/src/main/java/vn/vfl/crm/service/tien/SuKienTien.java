package vn.vfl.crm.service.tien;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Điểm phát sự kiện tiền của đợt C (giám sát sở hữu).
 *
 * <h2>Vì sao bên gọi tiêm bằng trường {@code @Autowired(required = false)} chứ không qua constructor</h2>
 *
 * Các lớp được móc (PaymentService, ContractPaymentConfirmationService, MembershipScheduleService...)
 * có test {@code @InjectMocks} dựng bằng constructor; thêm tham số constructor làm test nhận
 * {@code null} rồi NPE ở đúng dòng phát. Trường tuỳ chọn + {@link #phat(SuKienTien, Object)}
 * kiểm null giữ test cũ chạy nguyên, còn ứng dụng thật luôn có bean này.
 */
@Component
@RequiredArgsConstructor
public class SuKienTien {

    private final ApplicationEventPublisher publisher;

    public void phat(Object suKien) {
        publisher.publishEvent(suKien);
    }

    /** Phát nếu có bean (test dựng tay thì bỏ qua). */
    public static void phat(SuKienTien s, Object suKien) {
        if (s != null && suKien != null) s.phat(suKien);
    }
}
