package vn.vfl.crm.service.membership;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Đưa gói đã hẹn ngày sang {@code active} khi tới hạn.
 *
 * <h2>Vì sao là một job, không phải một trigger DB</h2>
 *
 * Chuyển trạng thái là một sự kiện nghiệp vụ: nó phải có dòng {@code audit_logs} nói ai/lúc nào,
 * và phải đếm được ở phần đối soát. Trigger làm được việc đổi cột nhưng không làm được hai thứ
 * đó, và nó còn giấu việc đổi trạng thái khỏi mọi người đọc mã ứng dụng.
 *
 * <h2>Vì sao không suy tại chỗ lúc đọc</h2>
 *
 * Cách rẻ hơn là để {@code status = 'scheduled'} mãi mãi và mọi chỗ đọc tự hiểu "scheduled +
 * đã tới hạn = active". Đó chính là cái bẫy mà {@code scheduled} sinh ra để thoát: hệ thống
 * hiện có hơn bốn mươi chỗ so {@code status} với chuỗi, và mỗi chỗ quên điều kiện phụ là một
 * chỗ trả lời sai. Một cột nói đúng sự thật rẻ hơn bốn mươi chỗ nhớ một quy tắc.
 *
 * <h2>Mỗi gói một transaction</h2>
 *
 * Một gói hỏng không được kéo theo cả lượt quét. Lỗi phổ biến nhất ở đây là ràng buộc DB trên
 * một bản ghi cá biệt; gom hết vào một transaction thì một bản ghi như vậy làm hỏng toàn bộ
 * lượt chạy, đêm nào cũng vậy, cho tới khi có người để ý.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipScheduleService {

    private final MembershipRepository membershipRepository;
    private final AuditService auditService;
    /** ĐIỂM MÓC ĐỢT C — ORD-02/AC-107: gói hẹn tới ngày → hợp đồng Đã kích hoạt (c_hopdong nghe). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;

    @PersistenceContext
    private EntityManager em;

    /** Số gói đã chuyển và số gói hỏng của một lượt quét. */
    public record KetQua(int daKichHoat, int hong) {}

    /**
     * Quét gói {@code scheduled} đã tới hạn và đưa sang {@code active}.
     *
     * <p>Không kiểm lại điều kiện P02: chúng đã được kiểm ĐỦ tại thời điểm hẹn, và gói ở
     * {@code scheduled} nghĩa là quyết định đã xong — thứ duy nhất còn thiếu là thời gian trôi
     * qua. Kiểm lại ở đây sẽ cho phép một thay đổi cấu hình sau ngày bán chặn một gói đã bán,
     * đúng thứ mà quy ước "chụp snapshot lúc bán" tồn tại để ngăn.
     *
     * @param tenantId tenant cần quét
     * @param tai      mốc thời gian coi là "bây giờ"; {@code null} = bây giờ
     */
    @Transactional
    public KetQua kichHoatDenHan(Long tenantId, OffsetDateTime tai) {
        /* Tự đặt tenant cho RLS: lớp này nằm ngoài TenantContextAspect vì job theo lịch gọi nó
           không có người đăng nhập. Đặt từ tham số, không từ phiên — cùng một giá trị với lượt
           chạy tay (DoiSoatService truyền tenant của chính người bấm). */
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId))
                .getSingleResult();
        OffsetDateTime bayGio = tai != null ? tai : OffsetDateTime.now();
        List<Membership> denHan = membershipRepository.scheduledDenHan(tenantId, bayGio);

        int xong = 0;
        int hong = 0;
        for (Membership m : denHan) {
            try {
                chuyenMotGoi(tenantId, m, bayGio);
                xong++;
            } catch (RuntimeException e) {
                hong++;
                log.warn("Không chuyển được gói {} sang active: {}",
                        m.getMembershipNo(), e.toString());
            }
        }
        if (xong > 0 || hong > 0) {
            log.info("Kích hoạt gói đã hẹn (tenant {}): {} thành công, {} hỏng",
                    tenantId, xong, hong);
        }
        return new KetQua(xong, hong);
    }

    /**
     * Một gói, một transaction riêng.
     *
     * <p>{@code REQUIRES_NEW} là lý do một bản ghi hỏng không cuốn theo cả lượt quét. Nó cũng
     * là lý do phương thức này phải {@code public}: gọi qua proxy Spring mới có transaction mới.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void chuyenMotGoi(Long tenantId, Membership m, OffsetDateTime bayGio) {
        /* Tích hợp đợt C: transaction REQUIRES_NEW là kết nối mới — GUC tenant do kichHoatDenHan đặt
           không sang đây. Đặt lại để RLS đúng và để các bean @Transactional nghe sự kiện GoiDaKichHoat
           (hợp đồng → Đã kích hoạt) chạy được trong ngữ cảnh hệ thống (TenantContextAspect). */
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId))
                .getSingleResult();
        m.setStatus("active");
        /* Xoá mốc hẹn: `ck_memberships_scheduled_at` buộc nó chỉ tồn tại cùng `scheduled`, và
           để lại sẽ khiến lượt quét sau nhặt đúng gói này lên lần nữa. */
        m.setScheduledActivationAt(null);
        membershipRepository.save(m);
        // ĐIỂM MÓC ĐỢT C — cùng transaction REQUIRES_NEW của gói: hợp đồng Chờ kích hoạt → Đã kích hoạt.
        vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien, new vn.vfl.crm.service.tien.GoiDaKichHoat(
                tenantId, m.getId(), m.getOrderItem() == null ? null : m.getOrderItem().getId()));

        /* Người thực hiện là HỆ THỐNG (lượt theo lịch không có người đăng nhập): ghi audit theo
           tenant của chính gói, actor để trống. */
        auditService.logHeThong(tenantId, "Membership", m.getId(), "ACTIVATE_SCHEDULED",
                "scheduled",
                Map.of("status", "active",
                        "validFrom", String.valueOf(m.getValidFrom()),
                        "at", String.valueOf(bayGio)));
    }
}
