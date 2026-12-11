package vn.vfl.crm.dto.membership;

import java.util.List;

/** Bulk extension (bug log #40): add days to every running package of the chosen clubs at once. */
public final class BulkExtensionViews {

    private BulkExtensionViews() {}

    /**
     * What to extend.
     *
     * @param packageKind membership | pt_package | all
     * @param branchIds   clubs that sold the packages; empty = every club
     */
    public record Input(String packageKind, List<String> branchIds, Integer days, String reason) {}

    /** Packages the order would extend right now. */
    public record Preview(long membershipCount, long ptPackageCount, long total) {}

    public record RevertInput(String reason) {}

    public record BulkExtension(String id, String packageKind, List<String> branchIds, List<String> branchNames,
                                int days, String reason, String status, int affectedCount,
                                String appliedBy, String appliedAt,
                                String revertedBy, String revertedAt, String revertReason, Integer revertedCount) {}
}
