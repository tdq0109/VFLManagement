package vn.vfl.crm.service.contractimport;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.dto.contractimport.ContractImportViews.GroupResult;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.contractimport.ContractImportPreviewService.Draft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Imports the checked rows of a "DOANH SỐ" sheet. The rows are checked again exactly as on the preview,
 * then each group is written by {@link ContractImportWriter} in its own transaction:
 * <ul>
 *   <li>ready → a new contract, finished as sold (receipts confirmed by the import, signed on paper);</li>
 *   <li>retail / fee row → one paid sale order (wave 2);</li>
 *   <li>duplicate → kept as in the system, or with "file" chosen the file's sellers are applied;</li>
 *   <li>a contract number with any row in error is not imported at all.</li>
 * </ul>
 * Not transactional itself on purpose: one group failing must not undo the others.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ContractImportService {

    private final ContractImportPreviewService checker;
    private final ContractImportWriter writer;
    private final PermissionEvaluator permissionEvaluator;
    private final ContractImportHistoryService history;

    @PreAuthorize("isAuthenticated()")
    public ContractImportViews.CommitResult commit(ContractImportViews.CommitRequest req) {
        if (req == null) throw new ProblemException(400, "Thiếu dữ liệu nhập.");
        var a = checker.analyse(req.branchId(), req.rows(), req.sellers(), req.customers());
        Long branchId = a.branchId();
        if (!permissionEvaluator.hasPermission(TenantContext.getCurrentPrincipal(), "PAYMENT_COLLECT", branchId)) {
            throw new ProblemException(403, "Nhập hợp đồng ghi cả phiếu thu — cần quyền thu tiền tại CLB này.");
        }
        Map<String, String> sellers = new HashMap<>();
        if (req.sellers() != null) {
            req.sellers().forEach((k, v) -> sellers.put(ContractImportPreviewService.norm(k), v));
        }
        Map<String, String> duplicates = new HashMap<>();
        if (req.duplicates() != null) {
            req.duplicates().forEach((k, v) -> duplicates.put(k.trim().toUpperCase(Locale.ROOT), v));
        }

        /* A contract number with any line in error stays out entirely: half a contract is worse than none. */
        Set<String> blockedNos = new HashSet<>();
        for (Draft d : a.drafts()) {
            if (!d.errors.isEmpty() && d.contractNo != null) blockedNos.add(d.contractNo.toUpperCase(Locale.ROOT));
        }
        /* Grouped rows, including those that failed a group-level check (discount, mixed customers), so the
           result lists them too; rows refused before grouping have no group and stay on the preview. */
        Map<String, List<Draft>> groups = new LinkedHashMap<>();
        for (Draft d : a.drafts()) {
            if (!d.skipped && d.groupKey != null) groups.computeIfAbsent(d.groupKey, k -> new ArrayList<>()).add(d);
        }

        List<GroupResult> out = new ArrayList<>();
        for (List<Draft> g : groups.values()) {
            Draft first = g.get(0);
            String no = first.contractNo == null ? null : first.contractNo.toUpperCase(Locale.ROOT);
            var error = g.stream().flatMap(d -> d.errors.stream()).findFirst();
            if (error.isPresent()) {
                out.add(result(g, "blocked", null, error.get()));
                continue;
            }
            if (no != null && blockedNos.contains(no)) {
                out.add(result(g, "blocked", null, "Số hợp đồng có dòng lỗi — sửa sheet rồi nhập lại cả hợp đồng."));
                continue;
            }
            try {
                if (first.duplicate != null) {
                    GroupResult activated = "awaiting_payment".equals(first.duplicate.status())
                            ? writer.activateEarlier(g) : null;
                    if ("file".equals(duplicates.get(no))) out.add(writer.applySellers(g, sellers));
                    else out.add(activated != null ? activated
                            : result(g, "kept", first.duplicate.contractId(), "Giữ bản trong hệ thống."));
                    continue;
                }
                boolean sale = "retail".equals(first.kind) || "fee".equals(first.kind);
                out.add(sale ? writer.createSale(branchId, first, sellers) : writer.create(branchId, g, sellers));
            } catch (RuntimeException e) {
                log.info("Contract import group {} failed: {}", first.groupKey, e.toString());
                out.add(result(g, "failed", null, message(e)));
            }
        }
        int created = (int) out.stream().filter(r -> "created".equals(r.status())).count();
        int updated = (int) out.stream().filter(r -> "updated".equals(r.status())).count();
        int kept = (int) out.stream().filter(r -> "kept".equals(r.status())).count();
        int failed = out.size() - created - updated - kept;
        var result = new ContractImportViews.CommitResult(created, updated, kept, failed, out);
        /* 16/12/2026: every import is kept (history), so the result survives leaving the screen. */
        String batchId = null;
        try {
            batchId = history.save(branchId, req.fileName(), req.rows(), result);
        } catch (RuntimeException e) {
            log.warn("Contract import history not saved: {}", e.toString());
        }
        return new ContractImportViews.CommitResult(created, updated, kept, failed, out, batchId);
    }

    private static GroupResult result(List<Draft> g, String status, String contractId, String message) {
        Draft first = g.get(0);
        return new GroupResult(first.groupKey, first.kind, first.contractNo, ContractImportWriter.rowNos(g), status, contractId,
                message);
    }

    /** The business message of a refusal (ProblemException title + field errors); a generic line otherwise. */
    private static String message(RuntimeException e) {
        if (e instanceof ProblemException p) {
            StringBuilder b = new StringBuilder(p.getMessage() == null ? "Không nhập được." : p.getMessage());
            if (p.getErrors() != null) {
                p.getErrors().values().forEach(v -> v.forEach(m -> b.append(' ').append(m)));
            }
            return b.toString();
        }
        if (e.getMessage() != null && e.getClass().getName().startsWith("vn.vfl.crm.exception")) return e.getMessage();
        return "Không nhập được hợp đồng này (lỗi hệ thống) — thử lại hoặc nhập tay.";
    }
}
