package vn.vfl.crm.dto.membership;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Transfers, upgrades and freezes of packages, handled from Bán hàng › Đơn phí dịch vụ (15/12/2026) instead of
 * the package's Requests tab.
 */
public final class PackageServiceViews {

    private PackageServiceViews() {}

    /** A running membership / PT package found by customer name, phone or package number. */
    public record PackageOption(String id, String membershipNo, String productName, String productType,
                                String status, OffsetDateTime validUntil, String customerName, String customerPhone,
                                String branchId, String branchName) {}

    /**
     * One transfer / upgrade / freeze. {@code changeRequest} or {@code freeze} carries the full detail and the
     * actions the caller may take, exactly as the package screens return them.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Row(String kind, String id, String membershipId, String membershipNo, String productName,
                      String customerName, String customerPhone, String status, OffsetDateTime createdAt,
                      ChangeRequestResponse changeRequest, MembershipFreezeResponse freeze) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}
}
