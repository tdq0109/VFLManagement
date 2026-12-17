package vn.vfl.crm.dto.lichpt;

/** Company-gifted PT packages (FOC, V90). Ids are strings, times are ISO-8601 UTC. */
public final class FocViews {

    private FocViews() {}

    /** Grant {@code sessions} FOC sessions to a member at {@code branchId}. */
    public record GrantInput(String customerId, String branchId, Integer sessions, String reason) {}

    /** Set the FOC package's total sessions to {@code sessions}. */
    public record AdjustInput(Integer sessions, String reason) {}

    /**
     * One FOC package. {@code sessions} = current total, {@code available} = sessions still bookable,
     * {@code canManage} = the caller may adjust it.
     */
    public record FocGrant(String id, String membershipId, String membershipNo, String customerId,
                           String branchId, String branchName, int sessions, int used, int reserved, int available,
                           String status, String validUntil, String reason, String grantedByName, String grantedAt,
                           boolean canManage) {}
}
