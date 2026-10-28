package vn.vfl.crm.service.membership.apply;

import vn.vfl.crm.entity.membership.MembershipChange;

import java.util.List;

/**
 * What a handler did (BE-10A).
 *
 * <p>{@code change} is mandatory and is the <strong>source record</strong> of the mutation:
 * {@code ck_membership_change_requests_5} makes {@code applied} inseparable from a real
 * {@code membership_changes} row, so a handler that returns no change cannot mark the request
 * applied. That is what stops a fake "applied".
 *
 * @param change    the membership_changes row this application produced
 * @param followUps side effects the handler deliberately did NOT perform because they belong
 *                  to another owner (a SQL helper, another ticket) — reported so they are
 *                  visible rather than silently skipped
 */
public record ApplyResult(MembershipChange change, List<String> followUps) {

    public static ApplyResult of(MembershipChange change) {
        return new ApplyResult(change, List.of());
    }

    public static ApplyResult of(MembershipChange change, String... followUps) {
        return new ApplyResult(change, List.of(followUps));
    }
}
