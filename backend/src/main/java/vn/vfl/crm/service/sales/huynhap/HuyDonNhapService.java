package vn.vfl.crm.service.sales.huynhap;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ORD-03 — đơn Nháp không ai xử lý quá {@code soNgay} ngày thì hệ thống tự huỷ (RV-Q33, RV-T23).
 *
 * <ul>
 *   <li>Hợp đồng ở bước nháp (báo giá: {@code workflow_status = 'draft'}) của đơn {@code draft}:
 *       hợp đồng → {@code void}, đơn → {@code cancelled}.</li>
 *   <li>Đơn {@code draft} không có hợp đồng (quầy): đơn → {@code cancelled}.</li>
 *   <li>"Không ai xử lý" = cả đơn lẫn hợp đồng không được cập nhật trong {@code soNgay} ngày.</li>
 *   <li>Đơn có phiếu thu chờ xác minh hoặc đã xác minh KHÔNG bao giờ bị huỷ ở đây — huỷ đơn đã
 *       có thu phải qua huỷ gói + hoàn tiền (AC-025).</li>
 * </ul>
 *
 * Không xoá gì. Chạy lại không huỷ hai lần (chỉ chọn đơn còn {@code draft}). Mỗi đơn một dòng
 * nhật ký hệ thống. Đợt C (PAY-10): lượt voucher của đơn được trả qua
 * {@code TraLuotVoucherService.traLuotChoDon} (V35 có cột đảo {@code reversed_*}), cùng transaction.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HuyDonNhapService {

    public static final String LY_DO = "Tự huỷ: đơn nháp quá %d ngày không ai xử lý (ORD-03)";

    private final AuditService auditService;
    /** Transaction lập trình: job không có người đăng nhập, xem HuyDonNhapJob. */
    private final org.springframework.transaction.PlatformTransactionManager transactionManager;
    /** ĐIỂM MÓC ĐỢT C — PAY-10/ORD-03: đơn nháp tự huỷ thì trả lượt voucher (c_donhang). */
    private final vn.vfl.crm.service.catalog.voucher.TraLuotVoucherService traLuotVoucher;

    @PersistenceContext
    private EntityManager em;

    /**
     * @param tenantId tenant cần quét
     * @param soNgay   số ngày không ai xử lý (tham số RV-T23, mặc định 7)
     * @param tai      mốc coi là "bây giờ"; {@code null} = bây giờ
     * @return số đơn đã huỷ
     */
    public int huyQuaHan(Long tenantId, int soNgay, OffsetDateTime tai) {
        /* Mỗi tenant một transaction riêng (REQUIRES_NEW): tenant hỏng không kéo lùi tenant khác.
           Không dùng @Transactional — TenantContextAspect chặn nó khi không có người đăng nhập. */
        org.springframework.transaction.support.TransactionTemplate tt =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tt.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Integer n = tt.execute(tx -> huyTrongGiaoDich(tenantId, soNgay, tai));
        return n == null ? 0 : n;
    }

    private int huyTrongGiaoDich(Long tenantId, int soNgay, OffsetDateTime tai) {
        /* Job không có người đăng nhập: tự đặt tenant cho RLS, trong cùng transaction. */
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId))
                .getSingleResult();
        OffsetDateTime moc = (tai != null ? tai : OffsetDateTime.now()).minusDays(soNgay);
        String lyDo = String.format(LY_DO, soNgay);

        List<Long> donIds = new ArrayList<>();
        List<Long> hopDongIds = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select o.id as don_id, c.id as hop_dong_id
                          from orders o
                          left join contracts c on c.order_id = o.id and c.tenant_id = o.tenant_id
                         where o.tenant_id = :t and o.status = 'draft'
                           and (c.id is null or c.workflow_status = 'draft')
                           and o.updated_at < :moc
                           and (c.id is null or c.updated_at < :moc)
                           and not exists (select 1 from payments p where p.tenant_id = o.tenant_id
                                            and p.order_id = o.id and p.status in ('pending', 'confirmed'))
                         order by o.id
                         for update of o skip locked
                        """)
                .setParameter("t", tenantId).setParameter("moc", moc).getResultList()) {
            Object[] r = (Object[]) row;
            donIds.add(((Number) r[0]).longValue());
            if (r[1] != null) hopDongIds.add(((Number) r[1]).longValue());
        }
        if (donIds.isEmpty()) return 0;

        if (!hopDongIds.isEmpty()) {
            em.createNativeQuery("""
                            update contracts
                               set status = 'void', workflow_status = 'void', cancelled_at = now(),
                                   cancellation_reason = :ly, updated_at = now()
                             where tenant_id = :t and id in (:ids) and workflow_status = 'draft'
                            """)
                    .setParameter("t", tenantId).setParameter("ids", hopDongIds).setParameter("ly", lyDo)
                    .executeUpdate();
        }
        em.createNativeQuery("""
                        update orders set status = 'cancelled', updated_at = now()
                         where tenant_id = :t and id in (:ids) and status = 'draft'
                        """)
                .setParameter("t", tenantId).setParameter("ids", donIds).executeUpdate();

        for (Long id : donIds) {
            // ĐIỂM MÓC ĐỢT C — trả lượt voucher, cùng transaction; hệ thống huỷ nên actor = null.
            traLuotVoucher.traLuotChoDon(tenantId, id, lyDo, null);
            auditService.logHeThong(tenantId, "Order", id, "AUTO_CANCEL_DRAFT",
                    Map.of("status", "draft"), Map.of("status", "cancelled", "reason", lyDo));
        }
        log.info("Tự huỷ đơn nháp (tenant {}): {} đơn, {} hợp đồng", tenantId, donIds.size(), hopDongIds.size());
        return donIds.size();
    }
}
