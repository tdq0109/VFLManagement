package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * Gói đã hẹn ngày được đưa sang {@code active} khi tới hạn.
 *
 * <h2>Vì sao có lớp này thay vì suy tại chỗ lúc đọc</h2>
 *
 * Cách rẻ hơn là để {@code status = 'scheduled'} mãi và mọi chỗ đọc tự hiểu "scheduled + đã
 * tới hạn = active". Hệ thống có hơn bốn mươi chỗ so {@code status} với chuỗi; mỗi chỗ quên
 * điều kiện phụ là một chỗ trả lời sai. Các ca dưới đây giữ cho một cột nói đúng sự thật.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Kích hoạt gói đã hẹn ngày")
class MembershipScheduleServiceTest {

    private static final long TENANT = 7L;
    private static final OffsetDateTime BAY_GIO =
            OffsetDateTime.parse("2026-10-01T09:00:00+07:00");

    @Mock private MembershipRepository membershipRepository;
    @Mock private AuditService auditService;
    /* Service tự đặt crm.tenant_id (nằm ngoài TenantContextAspect) — deep stubs để chuỗi
       createNativeQuery().setParameter().getSingleResult() chạy được. */
    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS) private jakarta.persistence.EntityManager em;

    @org.junit.jupiter.api.BeforeEach
    void ganEntityManager() {
        // @InjectMocks dùng constructor nên bỏ qua trường @PersistenceContext.
        org.springframework.test.util.ReflectionTestUtils.setField(service, "em", em);
    }
    @InjectMocks private MembershipScheduleService service;

    private Membership daHen(long id, OffsetDateTime moc) {
        Membership m = new Membership();
        m.setId(id);
        m.setMembershipNo("MEM-%06d".formatted(id));
        m.setStatus("scheduled");
        m.setScheduledActivationAt(moc);
        m.setValidFrom(moc);
        m.setValidUntil(moc.plusMonths(12));
        return m;
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("gói tới hạn chuyển sang active và mốc hẹn bị XOÁ")
    void toiHanThiKichHoat() {
        /* Xoá mốc hẹn không phải dọn dẹp cho gọn: `ck_memberships_scheduled_at` buộc nó chỉ
           tồn tại cùng `scheduled`, và để lại sẽ khiến lượt quét sau nhặt đúng gói này lên
           lần nữa. */
        Membership m = daHen(1L, BAY_GIO.minusDays(1));
        given(membershipRepository.scheduledDenHan(eq(TENANT), any())).willReturn(List.of(m));

        var ra = service.kichHoatDenHan(TENANT, BAY_GIO);

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getScheduledActivationAt()).isNull();
        assertThat(ra.daKichHoat()).isEqualTo(1);
        assertThat(ra.hong()).isZero();
        verify(membershipRepository).save(m);
    }

    @Test
    @DisplayName("hạn dùng KHÔNG bị tính lại — gói đã bán giữ nguyên ngày kết thúc")
    void khongTinhLaiHanDung() {
        /* Tính lại từ thời điểm job chạy sẽ dời ngày kết thúc của một gói đã bán, phụ thuộc
           vào lúc nào job kịp chạy. Ngày kết thúc được chốt từ lúc hẹn. */
        OffsetDateTime moc = BAY_GIO.minusDays(3);
        Membership m = daHen(2L, moc);
        given(membershipRepository.scheduledDenHan(eq(TENANT), any())).willReturn(List.of(m));

        service.kichHoatDenHan(TENANT, BAY_GIO);

        assertThat(m.getValidFrom()).isEqualTo(moc);
        assertThat(m.getValidUntil()).isEqualTo(moc.plusMonths(12));
    }

    @Test
    @DisplayName("một gói hỏng không kéo theo cả lượt quét")
    void motGoiHongKhongKeoTheoCaLuot() {
        /* Lỗi hay gặp nhất ở đây là ràng buộc DB trên một bản ghi cá biệt. Gom hết vào một
           transaction thì bản ghi như vậy làm hỏng toàn bộ lượt chạy, đêm nào cũng vậy, cho
           tới khi có người để ý. */
        Membership hong = daHen(3L, BAY_GIO.minusDays(1));
        Membership lanh = daHen(4L, BAY_GIO.minusDays(1));
        given(membershipRepository.scheduledDenHan(eq(TENANT), any()))
                .willReturn(List.of(hong, lanh));
        given(membershipRepository.save(hong)).willThrow(new IllegalStateException("ràng buộc"));

        var ra = service.kichHoatDenHan(TENANT, BAY_GIO);

        assertThat(ra.daKichHoat()).isEqualTo(1);
        assertThat(ra.hong()).isEqualTo(1);
        assertThat(lanh.getStatus()).isEqualTo("active");
    }

    @Test
    @DisplayName("không có gói nào tới hạn thì không ghi gì")
    void khongCoGoiNaoToiHan() {
        given(membershipRepository.scheduledDenHan(eq(TENANT), any())).willReturn(List.of());

        var ra = service.kichHoatDenHan(TENANT, BAY_GIO);

        assertThat(ra.daKichHoat()).isZero();
        verify(membershipRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("mốc thời gian được TRUYỀN xuống truy vấn, không phải now() ở tầng dưới")
    void truyenMocThoiGianXuongTruyVan() {
        /* Job phải kiểm được: gọi với một mốc trong quá khứ hay tương lai đều phải cho ra
           đúng tập gói của mốc ấy. Nếu truy vấn tự gọi now() thì không ca nào kiểm được biên. */
        given(membershipRepository.scheduledDenHan(eq(TENANT), any())).willReturn(List.of());

        service.kichHoatDenHan(TENANT, BAY_GIO);

        verify(membershipRepository).scheduledDenHan(TENANT, BAY_GIO);
    }
}
