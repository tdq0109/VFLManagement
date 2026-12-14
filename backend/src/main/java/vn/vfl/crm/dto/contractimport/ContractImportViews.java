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

    public record PreviewRequest(String branchId, List<ImportRow> rows) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Customer(String id, String code, String name, String phone, boolean isNew) {}

    public record Product(String versionId, String code, String name, long listPrice, String type) {}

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
                             Product product, List<Seller> sellers, Duplicate duplicate) {}

    public record EmployeeOption(String id, String name) {}

    public record Preview(String branchId, int total, int ready, int duplicates, int errors, int skipped,
                          List<PreviewRow> rows, List<EmployeeOption> employees) {}

    /**
     * Import the checked rows. sellers: sheet seller name → employee id chosen for names the preview could not
     * match. duplicates: contract number → "file" to apply the file's sellers to the existing contract, anything
     * else keeps the system version.
     */
    public record CommitRequest(String branchId, List<ImportRow> rows, java.util.Map<String, String> sellers,
                                java.util.Map<String, String> duplicates) {}

    /** status: created | updated | kept | failed | blocked. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    /** @param kind contract / deposit / retail / fee — retail and fee are a sale order, not a contract */
    public record GroupResult(String groupKey, String kind, String contractNo, List<Integer> rowNos, String status,
                              String contractId, String message) {}

    public record CommitResult(int created, int updated, int kept, int failed, List<GroupResult> groups) {}
}
