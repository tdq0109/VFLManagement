package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.customer.CustomerReach;
import vn.vfl.crm.service.customer.CustomerScopeResolver;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Công nợ — SRS PAY-12 (tính công nợ), PAY-04 (thu một phần), việc 13 đợt C.
 *
 * <p>Nguồn DUY NHẤT là view {@code v_cong_no_don} (V35):
 * <pre>còn phải trả = phải trả − giảm công nợ đã duyệt − (thu đã xác nhận − hoàn ĐÃ CHI lý do thu nhầm)</pre>
 * Hoàn do huỷ gói KHÔNG làm tăng còn phải trả (kỳ chưa trả đã đóng khi huỷ). Chỉ đơn {@code confirmed} có
 * công nợ. Không tự tính lại ở Java: hai công thức song song là hai con số lệch nhau.
 *
 * <p>Quyền: công nợ một hợp đồng — người xem được hợp đồng hoặc tiền của CLB bán (ngoài phạm vi → 404,
 * không lộ là có); công nợ một khách — đúng luật xem khách của màn Khách hàng ({@link CustomerScopeResolver}).
 */
@Service
public class CongNoService {

    /** Xem được công nợ hợp đồng: xem hợp đồng (mã chính + mã cũ) hoặc làm việc với tiền tại CLB. */
    static final List<String> QUYEN_XEM_HOP_DONG = List.of("CONTRACT_VIEW", "ORDER_CREATE", "SALES_WRITE",
            "FINANCE_WRITE", "MEMBER_FINANCE_READ", "PAYMENT_COLLECT", "PAYMENT_CONFIRM", "RECEIPT_PRINT",
            "REFUND_REQUEST", "REFUND_APPROVE", "REFUND_APPROVE_EXEC", "REFUND_PAY");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final CustomerScopeResolver customerScope;

    public CongNoService(PermissionEvaluator permissionEvaluator, CustomerScopeResolver customerScope) {
        this.permissionEvaluator = permissionEvaluator;
        this.customerScope = customerScope;
    }

    private static final String SQL = """
            select v.order_id, v.order_no, k.id, k.contract_no, v.branch_id, b.name,
                   v.phai_tra, v.giam_cong_no, v.da_thu, v.hoan_thu_nham, v.hoan_huy_goi, v.cho_xac_minh,
                   v.thu_thuan, v.con_phai_tra, v.tinh_trang
              from v_cong_no_don v
              join branches b on b.tenant_id = v.tenant_id and b.id = v.branch_id
              left join contracts k on k.tenant_id = v.tenant_id and k.order_id = v.order_id
             where v.tenant_id = :t
            """;

    @Transactional(readOnly = true)
    public TienViews.CongNoDon theoHopDong(String contractId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Long id = LeadFlow.parseIdOrNull(contractId);
        if (id == null) throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        List<?> k = em.createNativeQuery("""
                        select o.id, o.branch_id from contracts c join orders o on o.tenant_id = c.tenant_id and o.id = c.order_id
                         where c.tenant_id = :t and c.id = :c
                        """)
                .setParameter("t", p.getActiveTenantId()).setParameter("c", id).getResultList();
        if (k.isEmpty()) throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        Object[] r = (Object[]) k.getFirst();
        long branch = ((Number) r[1]).longValue();
        if (QUYEN_XEM_HOP_DONG.stream().noneMatch(q -> permissionEvaluator.hasPermission(p, q, branch))) {
            throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        }
        return theoDon(p.getActiveTenantId(), ((Number) r[0]).longValue());
    }

    /** Công nợ một đơn (không kiểm quyền — người gọi đã kiểm). */
    public TienViews.CongNoDon theoDon(long tenantId, long orderId) {
        List<?> rows = em.createNativeQuery(SQL + " and v.order_id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy đơn.");
        return dong((Object[]) rows.getFirst());
    }

    /**
     * Số còn có thể lập phiếu thu cho một đơn = còn phải trả − đang chờ xác minh, không âm. Dùng ở chỗ
     * lập phiếu do nhóm Tiền sở hữu (API thanh toán cũ) để cắt phần trả thừa (PAY-19).
     */
    public BigDecimal conThuDuoc(long tenantId, long orderId) {
        List<?> rows = em.createNativeQuery("""
                        select con_phai_tra - cho_xac_minh from v_cong_no_don where tenant_id = :t and order_id = :o
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        if (rows.isEmpty() || rows.getFirst() == null) return BigDecimal.ZERO;
        BigDecimal v = (BigDecimal) rows.getFirst();
        return v.signum() < 0 ? BigDecimal.ZERO : v;
    }

    /** Công nợ theo khách: mọi đơn đã chốt còn chênh (còn nợ, hoặc âm = thu vượt cần đối soát). */
    @Transactional(readOnly = true)
    public TienViews.CongNoKhach theoKhachHang(String customerId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Long id = LeadFlow.parseIdOrNull(customerId);
        if (id == null) throw ProblemException.notFound("Không tìm thấy khách hàng.");
        CustomerReach reach = customerScope.requireReadReach(p);
        customerScope.requireCustomerInReach(p, id, reach, CustomerScopeResolver.PERM_READ);

        List<TienViews.CongNoDon> ds = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL + """
                         and v.customer_id = :c and v.order_status = 'confirmed' and v.con_phai_tra <> 0
                         order by v.order_id desc
                        """)
                .setParameter("t", p.getActiveTenantId()).setParameter("c", id).getResultList()) {
            ds.add(dong((Object[]) row));
        }
        return new TienViews.CongNoKhach(String.valueOf(id),
                ds.stream().mapToLong(TienViews.CongNoDon::phaiTra).sum(),
                ds.stream().mapToLong(TienViews.CongNoDon::thuThuan).sum(),
                ds.stream().mapToLong(TienViews.CongNoDon::conPhaiTra).sum(),
                ds.stream().mapToLong(TienViews.CongNoDon::choXacMinh).sum(), ds);
    }

    private static TienViews.CongNoDon dong(Object[] r) {
        long con = BienNhanService.vnd(r[13]);
        long cho = BienNhanService.vnd(r[11]);
        return new TienViews.CongNoDon(
                String.valueOf(((Number) r[0]).longValue()), (String) r[1],
                r[2] == null ? null : String.valueOf(((Number) r[2]).longValue()), (String) r[3],
                String.valueOf(((Number) r[4]).longValue()), (String) r[5],
                BienNhanService.vnd(r[6]), BienNhanService.vnd(r[7]), BienNhanService.vnd(r[8]),
                BienNhanService.vnd(r[9]), BienNhanService.vnd(r[10]), cho, BienNhanService.vnd(r[12]), con,
                Math.max(0, con - cho), (String) r[14]);
    }
}
