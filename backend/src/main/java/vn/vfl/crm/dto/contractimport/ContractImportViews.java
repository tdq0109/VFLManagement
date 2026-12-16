package vn.vfl.crm.dto.contractimport;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * Shapes of the contract import (Excel, sheet "DOANH SỐ"). Contract: frontend/src/features/contract-import/types.ts.
 * The browser reads the workbook and sends one {@link ImportRow} per sheet row; text values are as typed in the
 * sheet, dates are ISO {@code yyyy-MM-dd} (null when the cell is not a date).
 */
public final class ContractImportViews {

    private ContractImportViews() {}

    public record ImportRow(int rowNo, String soldOn, String fullName, String phone, String idNumber,
                            String customerCode, String source, String sourceDetail, String receiptNo,
                            String contractNo, String cardType, String productCode, String contractType,
                            String paymentStatus, String paymentMethod, BigDecimal listPrice, BigDecimal revenue,
                            String sale1, String sale2, String pt1, String pt2, Integer bonusSessions,
                            Integer bonusDays, Integer bonusMonths, String startOn, String endOn, String note,
                            String contractStatus, String dateOfBirth, String address, String staffNote) {}

    /**
     * sellers: sheet seller name → employee id picked on the screen (16/12/2026: checked like the commit does).
     * customers: row number → id of the existing customer to use when the phone belongs to someone with another
     * name, or "new" to create a customer sharing the phone.
     */
    public record PreviewRequest(String branchId, List<ImportRow> rows, java.util.Map<String, String> sellers,
                                 java.util.Map<String, String> customers) {
        public PreviewRequest(String branchId, List<ImportRow> rows) {
            this(branchId, rows, null, null);
        }
    }

    /** A problem of one sheet cell. field = ImportRow field (null = the whole row); level = error | warning. */
    public record Issue(String field, String level, String message) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Customer(String id, String code, String name, String phone, boolean isNew) {}

    /** listPrice is before VAT (QĐ1); taxRate e.g. 0.08. The sheet's DOANH SỐ includes VAT. */
    public record Product(String versionId, String code, String name, long listPrice, String type,
                          java.math.BigDecimal taxRate) {}

    /** role: sale | pt. employeeId null = no employee matched the name in the sheet. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Seller(String name, String role, String employeeId, String employeeName) {}

    public record Field(String label, String system, String file, boolean same) {}

    public record Duplicate(String contractId, String contractNo, String status, List<Field> fields) {}

    /**
     * status: ready | duplicate | error | skipped. kind: contract (one sale row) | deposit | completion.
     * groupKey: rows with the same key become one contract (same contract number, or a deposit and its completion).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PreviewRow(int rowNo, String kind, String status, String groupKey, String contractNo,
                             String contractType, List<String> errors, List<String> warnings, Customer customer,
                             Product product, List<Seller> sellers, Duplicate duplicate,
                             String change, List<PackageOption> packages, Suggestion suggestion,
                             List<Issue> issues, List<Customer> customerOptions) {}

    /**
     * A package of the row's customer, to pick the one a transfer / upgrade / freeze applies to (15/12/2026).
     */
    public record PackageOption(String id, String membershipNo, String productName, String status,
                                String validFrom, String validUntil, String contractNo) {}

    /**
     * What the import proposes for a change row; the person importing may change it on the screen.
     * freezeFrom / freezeTo / validUntil are dates (yyyy-MM-dd).
     */
    public record Suggestion(String membershipId, String freezeFrom, String freezeTo, String validUntil) {}

    /** A membership / PT package on sale at the club: the target of an upgrade. */
    public record ProductOption(String versionId, String code, String name, String type) {}

    public record EmployeeOption(String id, String name) {}

    public record Preview(String branchId, int total, int ready, int duplicates, int errors, int skipped,
                          List<PreviewRow> rows, List<EmployeeOption> employees, List<ProductOption> upgradeProducts) {}

    /**
     * The change chosen for one row (key = row number), 15/12/2026. Unset parts take the suggestion.
     * <ul>
     *   <li>transfer: membershipId (package of the person on the row) + recipientCustomerId, or a new
     *       recipient (recipientName + recipientPhone);</li>
     *   <li>upgrade (fee row NC / NÂNG CẤP): membershipId (old package) + targetVersionId (new package);
     *       validUntil = end of the new package (empty = the row's end date, else the old package's end);</li>
     *   <li>upgrade contract (LOẠI HĐ UPGRADE): membershipId = old package to close (empty = leave it);</li>
     *   <li>freeze (BL): membershipId + freezeFrom / freezeTo.</li>
     * </ul>
     * skip = true: record only the money of the row, no change on any package.
     */
    public record RowAction(String membershipId, String recipientCustomerId, String recipientName,
                            String recipientPhone, String targetVersionId, String validUntil, String freezeFrom,
                            String freezeTo, Boolean skip) {}

    /**
     * Import the checked rows. sellers: sheet seller name → employee id chosen for names the preview could not
     * match. duplicates: contract number → "file" to apply the file's sellers to the existing contract, anything
     * else keeps the system version.
     */
    public record CommitRequest(String branchId, List<ImportRow> rows, java.util.Map<String, String> sellers,
                                java.util.Map<String, String> duplicates, java.util.Map<String, RowAction> actions,
                                java.util.Map<String, String> customers, String fileName) {
        public CommitRequest(String branchId, List<ImportRow> rows, java.util.Map<String, String> sellers,
                             java.util.Map<String, String> duplicates, java.util.Map<String, RowAction> actions) {
            this(branchId, rows, sellers, duplicates, actions, null, null);
        }

        public CommitRequest(String branchId, List<ImportRow> rows, java.util.Map<String, String> sellers,
                             java.util.Map<String, String> duplicates) {
            this(branchId, rows, sellers, duplicates, null, null, null);
        }
    }

    /** status: created | updated | kept | failed | blocked. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    /** @param kind contract / deposit / retail / fee — retail and fee are a sale order, not a contract */
    public record GroupResult(String groupKey, String kind, String contractNo, List<Integer> rowNos, String status,
                              String contractId, String message) {}

    /** batchId: the saved import (history, 16/12/2026). */
    public record CommitResult(int created, int updated, int kept, int failed, List<GroupResult> groups,
                               String batchId) {
        public CommitResult(int created, int updated, int kept, int failed, List<GroupResult> groups) {
            this(created, updated, kept, failed, groups, null);
        }
    }

    /** One import as listed in the history. */
    public record BatchSummary(String id, String locationId, String locationName, String fileName, String createdBy,
                               String createdAt, int totalRows, int created, int updated, int kept, int failed) {}

    /** One import with the rows sent and the result of each group, to reopen it in the import window. */
    public record BatchDetail(BatchSummary summary, List<ImportRow> rows, List<GroupResult> groups) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}
}
