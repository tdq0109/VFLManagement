package vn.vfl.crm.service.membership;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gói hết hạn (SRS PTP-07, 03_Status Flow "Gói PT: Active → Expired khi ngày hiện tại &gt; ngày hết hạn").
 *
 * <p>Đưa gói {@code active} đã qua {@code valid_until} sang {@code expired}. Số buổi chưa dùng
 * KHÔNG bị xoá — sổ {@code usage_ledger} giữ nguyên để báo cáo; chỉ là gói không dùng được nữa
 * (đặt lịch PT, check-in đều đòi {@code active}).
 *
 * <p>Không đụng gói {@code frozen}: đang bảo lưu thì ngày hết hạn sẽ được dời khi mở lại, quét
 * lúc này là kết thúc oan một gói khách đã trả tiền giữ chỗ.
 *
 * <p>Mỗi gói một dòng {@code audit_logs} (người thực hiện = hệ thống), như lượt kích hoạt gói hẹn.
 *
 * <p>MEM-11: lịch PT / lịch lớp tương lai dùng gói bị huỷ ngay trong cùng giao dịch, không trừ buổi
 * ({@code LichPtTuDong.huyLichTuongLai}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipExpiryService {

    private final AuditService auditService;
    private final vn.vfl.crm.service.lichpt.LichPtTuDong lichPtTuDong;

    @PersistenceContext
    private EntityManager em;

    /**
     * @param tenantId tenant cần quét
     * @param tai      mốc coi là "bây giờ"; {@code null} = bây giờ
     * @return số gói đã chuyển sang expired
     */
    /* REQUIRES_NEW: mỗi tenant một transaction — tenant hỏng không kéo lượt quét của tenant khác rollback. */
    /* Không @Transactional: chạy trong transaction REQUIRES_NEW do job mở (xem job — TenantContextAspect). */
    public int hetHanDenHan(Long tenantId, OffsetDateTime tai) {
        /* Job theo lịch không có người đăng nhập: tự đặt tenant cho RLS, trong cùng transaction. */
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId))
                .getSingleResult();
        OffsetDateTime bayGio = tai != null ? tai : OffsetDateTime.now();

        List<Long> ids = new ArrayList<>();
        Map<Long, Object[]> thongTin = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select id, membership_no, cast(valid_until as varchar) as het_han
                          from memberships
                         where tenant_id = :t and status = 'active'
                           and valid_until is not null and valid_until <= :bay
                         order by id
                         for update skip locked
                        """)
                .setParameter("t", tenantId).setParameter("bay", bayGio).getResultList()) {
            Object[] r = (Object[]) row;
            long id = ((Number) r[0]).longValue();
            ids.add(id);
            thongTin.put(id, r);
        }
        if (ids.isEmpty()) return 0;

        em.createNativeQuery("""
                        update memberships set status = 'expired', updated_at = now()
                         where tenant_id = :t and id in (:ids) and status = 'active'
                        """)
                .setParameter("t", tenantId).setParameter("ids", ids).executeUpdate();

        for (Long id : ids) {
            Object[] r = thongTin.get(id);
            auditService.logHeThong(tenantId, "Membership", id, "EXPIRE",
                    Map.of("status", "active"),
                    Map.of("status", "expired",
                            "membershipNo", String.valueOf(r[1]),
                            "validUntil", String.valueOf(r[2]),
                            "at", String.valueOf(bayGio)));
        }
        /* MEM-11 / PTP-07: hết hạn thì huỷ lịch tương lai dùng gói, không trừ buổi. */
        int huy = lichPtTuDong.huyLichTuongLai(tenantId, ids,
                "[tự động] Gói đã hết hạn (MEM-11) — huỷ lịch, không trừ buổi");
        log.info("Gói hết hạn (tenant {}): {} gói chuyển sang expired, huỷ {} lịch tương lai", tenantId, ids.size(), huy);
        return ids.size();
    }
}
