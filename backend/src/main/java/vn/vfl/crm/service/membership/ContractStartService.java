package vn.vfl.crm.service.membership;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Director decision on a contract start date that is further out than the allowed days after
 * signing (bug log row 16).
 *
 * <p>The sale records the date; activation then stops the package in {@code pending} with
 * {@code START_DATE_APPROVAL} and marks the order line {@code pending}. Approving keeps the
 * date; rejecting drops it, so the package falls back to the automatic start. Either way the
 * activation is re-run at once.
 */
@Service
@RequiredArgsConstructor
public class ContractStartService {

    static final String PERMISSION = "CONTRACT_START_APPROVE";
    static final int MAX_NOTE = 500;

    private final PermissionEvaluator permissionEvaluator;
    private final MembershipRepository membershipRepository;
    private final MembershipActivationService activationService;
    private final AuditService auditService;

    @PersistenceContext
    private EntityManager em;

    /** Bell items "start date waiting for the director" ({@code duyet.ngay_bat_dau}, one per contract). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi bell;

    public record PendingItem(String orderItemId, String contractId, String contractNo, String customerName,
                              String customerPhone, String productName, String branchName,
                              String requestedStart, String signedAt, String soldBy) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}

    public record Decision(String note) {}

    /** Result of a decision: the line's new status and, when the package still waits, why. */
    public record DecisionResult(String status, String stillWaiting) {}

    /** Lines waiting for a director, oldest first, limited to the clubs where the caller may approve. */
    @Transactional(readOnly = true)
    public Paged<PendingItem> pending(int page, int pageSize) {
        TenantUserPrincipal principal = principal();
        int size = Math.max(1, Math.min(100, pageSize));
        int p = Math.max(1, page);
        List<Long> branches = approvableBranches(principal);
        String where = """
                from order_items i
                join orders o on o.id = i.order_id
                left join customers c on c.id = o.customer_id
                left join branches b on b.id = o.branch_id
                where i.tenant_id = :t and i.start_approval_status = 'pending' and o.status <> 'cancelled'
                  and not exists (select 1 from contracts x where x.order_id = o.id and x.status in ('terminated', 'void'))
                """ + (branches == null ? "" : " and o.branch_id in (:branches)");
        Map<String, Object> params = new HashMap<>();
        params.put("t", principal.getActiveTenantId());
        if (branches != null) params.put("branches", branches);

        var count = em.createNativeQuery("select count(*) " + where);
        params.forEach(count::setParameter);
        long total = ((Number) count.getSingleResult()).longValue();

        var q = em.createNativeQuery("""
                select i.id, k.id as contract_id, k.contract_no, c.full_name, c.phone, i.description_snapshot,
                       b.name, i.requested_start_at, k.signed_at, coalesce(e.full_name, u.login) as sold_by
                """ + where.replace("where i.tenant_id", """
                left join lateral (select x.id, x.contract_no, x.signed_at from contracts x
                                    where x.order_id = o.id order by x.id limit 1) k on true
                left join users u on u.id = o.created_by
                left join employees e on e.id = u.employee_id
                where i.tenant_id""") + " order by i.updated_at, i.id limit :lim offset :off");
        params.forEach(q::setParameter);
        q.setParameter("lim", size).setParameter("off", (p - 1) * size);
        List<PendingItem> items = new ArrayList<>();
        for (Object o : q.getResultList()) {
            Object[] r = (Object[]) o;
            items.add(new PendingItem(str(r[0]), str(r[1]), (String) r[2], (String) r[3], (String) r[4],
                    (String) r[5], (String) r[6], iso(r[7]), iso(r[8]), (String) r[9]));
        }
        return new Paged<>(items, p, size, total, (int) Math.ceil(total / (double) size));
    }

    @Transactional
    public DecisionResult approve(Long orderItemId, Decision in) {
        return decide(orderItemId, true, in == null ? null : in.note());
    }

    @Transactional
    public DecisionResult reject(Long orderItemId, Decision in) {
        String note = in == null || in.note() == null ? "" : in.note().trim();
        if (note.isEmpty()) {
            throw ProblemException.field(400, "Nhập lý do từ chối.", "note", "Nhập lý do từ chối.");
        }
        return decide(orderItemId, false, note);
    }

    private DecisionResult decide(Long orderItemId, boolean approve, String rawNote) {
        TenantUserPrincipal principal = principal();
        Long tenantId = principal.getActiveTenantId();
        String note = rawNote == null || rawNote.isBlank() ? null : rawNote.trim();
        if (note != null && note.length() > MAX_NOTE) {
            throw ProblemException.field(400, "Ghi chú quá dài.", "note", "Tối đa " + MAX_NOTE + " ký tự.");
        }
        OrderItem item = em.find(OrderItem.class, orderItemId);
        if (item == null || !tenantId.equals(item.getTenant() == null ? null : item.getTenant().getId())) {
            throw ProblemException.notFound("Không tìm thấy dòng hợp đồng.");
        }
        Long branch = item.getOrder() == null || item.getOrder().getBranch() == null
                ? null : item.getOrder().getBranch().getId();
        if (!permissionEvaluator.hasPermission(principal, PERMISSION, branch)) {
            throw new ProblemException(403, "Chỉ Giám đốc được duyệt ngày bắt đầu xa quá hạn cho phép.");
        }
        if (!StartApproval.PENDING.equals(item.getStartApprovalStatus())) {
            throw ProblemException.conflict("Ngày bắt đầu của dòng này không ở trạng thái chờ duyệt.");
        }
        OffsetDateTime requested = item.getRequestedStartAt();
        item.setStartApprovalStatus(approve ? StartApproval.APPROVED : StartApproval.REJECTED);
        item.setStartApprovalBy(principal.getUserId());
        item.setStartApprovalAt(OffsetDateTime.now());
        item.setStartApprovalNote(note);
        if (!approve) item.setRequestedStartAt(null);

        String stillWaiting = null;
        for (Membership m : membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, orderItemId)) {
            if (!"pending".equals(m.getStatus())) continue;
            String why = activationService.retryAfterStartDecision(principal, m);
            if (why != null && stillWaiting == null) stillWaiting = why;
        }
        Map<String, Object> detail = new HashMap<>();
        detail.put("decision", item.getStartApprovalStatus());
        detail.put("requestedStart", String.valueOf(requested));
        if (note != null) detail.put("note", note);
        auditService.log("OrderItem", orderItemId, approve ? "START_DATE_APPROVE" : "START_DATE_REJECT",
                StartApproval.PENDING, detail, branch);
        closeBellIfDone(tenantId, item.getOrder().getId());
        return new DecisionResult(item.getStartApprovalStatus(), stillWaiting);
    }

    /**
     * The bell job (SYS-05) opens one item per contract with a line waiting; once no line of the order waits any
     * more, close it now rather than at the job's next pass.
     */
    private void closeBellIfDone(Long tenantId, Long orderId) {
        if (bell == null || orderId == null) return;
        em.flush();
        Number waiting = (Number) em.createNativeQuery("""
                        select count(*) from order_items
                         where tenant_id = :t and order_id = :o and start_approval_status = 'pending'""")
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        if (waiting.longValue() > 0) return;
        for (Object id : em.createNativeQuery("select id from contracts where tenant_id = :t and order_id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList()) {
            bell.dongViecDuyet("contract", ((Number) id).longValue());
        }
    }

    /** {@code null} = every club (tenant-level grant); otherwise the clubs where the caller may approve. */
    private List<Long> approvableBranches(TenantUserPrincipal principal) {
        if (permissionEvaluator.hasPermission(principal, PERMISSION, null)) return null;
        List<Long> ids = new ArrayList<>();
        permissionEvaluator.resolveBranchPermissions(principal).forEach((branch, codes) -> {
            if (codes.contains(PERMISSION)) ids.add(Long.valueOf(branch));
        });
        if (ids.isEmpty()) {
            throw new ProblemException(403, "Chỉ Giám đốc được duyệt ngày bắt đầu xa quá hạn cho phép.");
        }
        return ids;
    }

    private static TenantUserPrincipal principal() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập đã hết hạn.");
        return p;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String iso(Object o) {
        if (o == null) return null;
        if (o instanceof java.time.Instant i) return i.toString();
        if (o instanceof OffsetDateTime t) return t.toInstant().toString();
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().toString();
        return String.valueOf(o);
    }
}
