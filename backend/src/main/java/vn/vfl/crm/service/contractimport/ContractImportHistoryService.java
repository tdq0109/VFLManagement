package vn.vfl.crm.service.contractimport;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.sales.contract.QuyenHopDong;

import java.time.Instant;
import java.util.List;

/**
 * History of contract imports (V88, 16/12/2026): every "Nhập" is saved with the rows as sent and the result of
 * each group, so the import window can show what was imported and reopen it to fix failed rows.
 * Who may see a club's history: whoever may create contracts there (same right as importing).
 */
@Service
@RequiredArgsConstructor
public class ContractImportHistoryService {

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper objectMapper;
    private final PermissionEvaluator permissionEvaluator;

    /** Saves one import; its own transaction, so the history never undoes what was imported. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String save(Long branchId, String fileName, List<ContractImportViews.ImportRow> rows,
                       ContractImportViews.CommitResult result) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        try {
            Object id = em.createNativeQuery("""
                            insert into contract_import_batches (tenant_id, branch_id, file_name, created_by, total_rows,
                                   created_count, updated_count, kept_count, failed_count, rows, results)
                            values (:t, :b, :f, :u, :n, :c, :up, :k, :x, cast(:rows as jsonb), cast(:res as jsonb))
                            returning id
                            """)
                    .setParameter("t", p.getActiveTenantId())
                    .setParameter("b", branchId)
                    .setParameter("f", fileName == null || fileName.isBlank() ? "" : trim(fileName.trim(), 255))
                    .setParameter("u", p.getUserId())
                    .setParameter("n", rows == null ? 0 : rows.size())
                    .setParameter("c", result.created())
                    .setParameter("up", result.updated())
                    .setParameter("k", result.kept())
                    .setParameter("x", result.failed())
                    .setParameter("rows", objectMapper.writeValueAsString(rows == null ? List.of() : rows))
                    .setParameter("res", objectMapper.writeValueAsString(result.groups()))
                    .getSingleResult();
            return String.valueOf(id);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise the import", e);
        }
    }

    /** Imports of a club, newest first. */
    @Transactional(readOnly = true)
    public ContractImportViews.Paged<ContractImportViews.BatchSummary> list(Long branchId, Integer page,
                                                                          Integer pageSize) {
        if (branchId == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        QuyenHopDong.doiHoi(permissionEvaluator, TenantContext.getCurrentPrincipal(), QuyenHopDong.TAO, branchId);
        int size = pageSize == null ? 20 : Math.max(1, Math.min(100, pageSize));
        int p = page == null || page < 1 ? 1 : page;
        long total = ((Number) em.createNativeQuery(
                        "select count(*) from contract_import_batches where tenant_id = :t and branch_id = :b")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("b", branchId)
                .getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SUMMARY_SQL + """
                         where x.tenant_id = :t and x.branch_id = :b
                         order by x.created_at desc, x.id desc
                         limit :lim offset :off
                        """)
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("b", branchId)
                .setParameter("lim", size)
                .setParameter("off", (p - 1) * size)
                .getResultList();
        return new ContractImportViews.Paged<>(rows.stream().map(ContractImportHistoryService::summary).toList(), p,
                size, total, (int) ((total + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public ContractImportViews.BatchDetail detail(Long id) {
        @SuppressWarnings("unchecked")
        List<Object[]> found = em.createNativeQuery(SUMMARY_SQL.replaceFirst("select ", "select cast(x.rows as text), cast(x.results as text), ")
                        + " where x.tenant_id = :t and x.id = :id")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("id", id)
                .getResultList();
        if (found.isEmpty()) throw ProblemException.notFound("Không thấy lần nhập này.");
        Object[] r = found.get(0);
        Object[] head = java.util.Arrays.copyOfRange(r, 2, r.length);
        ContractImportViews.BatchSummary summary = summary(head);
        QuyenHopDong.doiHoi(permissionEvaluator, TenantContext.getCurrentPrincipal(), QuyenHopDong.TAO,
                Long.valueOf(summary.locationId()));
        try {
            return new ContractImportViews.BatchDetail(summary,
                    objectMapper.readValue(String.valueOf(r[0]), new TypeReference<List<ContractImportViews.ImportRow>>() {}),
                    objectMapper.readValue(String.valueOf(r[1]), new TypeReference<List<ContractImportViews.GroupResult>>() {}));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot read import " + id, e);
        }
    }

    private static final String SUMMARY_SQL = """
            select x.id, x.branch_id, b.name, x.file_name, coalesce(e.full_name, u.login),
                   cast(extract(epoch from x.created_at) * 1000 as bigint), x.total_rows, x.created_count,
                   x.updated_count, x.kept_count, x.failed_count
              from contract_import_batches x
              join branches b on b.tenant_id = x.tenant_id and b.id = x.branch_id
              left join users u on u.id = x.created_by
              left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
            """;

    private static ContractImportViews.BatchSummary summary(Object[] r) {
        return new ContractImportViews.BatchSummary(String.valueOf(r[0]), String.valueOf(r[1]), (String) r[2],
                (String) r[3], (String) r[4], Instant.ofEpochMilli(((Number) r[5]).longValue()).toString(),
                ((Number) r[6]).intValue(), ((Number) r[7]).intValue(), ((Number) r[8]).intValue(),
                ((Number) r[9]).intValue(), ((Number) r[10]).intValue());
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
