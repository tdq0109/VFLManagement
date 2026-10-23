package vn.vfl.crm.dto.hoivien;

import java.util.Optional;

/**
 * Member profile status — the only three values the domain has.
 *
 * <p>Locked by membership-decisions.md § 2 and enforced in the database by
 * {@code ck_members_1 CHECK (status IN ('active','blocked','archived'))}.
 *
 * <p>A member profile is <strong>not</strong> a membership package: {@code frozen},
 * {@code expired} and {@code cancelled} are package states and must never be written to
 * {@code members.status}. The pre-BE-03 service mapped the FE slugs {@code tam-dung},
 * {@code het-han} and {@code huy} onto exactly those three values, which the check
 * constraint rejects.
 */
public enum MemberStatus {

    ACTIVE("active", "dang-hoat-dong"),
    /** SYS-09 / SYS-15 (V38): tự theo gói — có gói Tạm khoá, không có gói Đang hiệu lực. */
    FROZEN("frozen", "tam-khoa"),
    /** SYS-09 / SYS-15 (V38): tự theo gói — Hội viên cũ, không còn gói hiệu lực. */
    EXPIRED("expired", "het-han"),
    BLOCKED("blocked", "bi-khoa"),
    ARCHIVED("archived", "luu-tru");

    private final String dbValue;
    private final String feSlug;

    MemberStatus(String dbValue, String feSlug) {
        this.dbValue = dbValue;
        this.feSlug = feSlug;
    }

    public String dbValue() {
        return dbValue;
    }

    public String feSlug() {
        return feSlug;
    }

    /** True when the status means the profile is locked out of new activity. */
    public boolean requiresReason() {
        return this == BLOCKED || this == ARCHIVED;
    }

    /** Trạng thái tự tính theo gói (SYS-09: nhân viên không sửa tay). */
    public boolean theoGoi() {
        return this == FROZEN || this == EXPIRED;
    }

    /**
     * Resolve an FE slug. Empty when the slug is not a member-profile status — including
     * the retired package slugs {@code tam-dung}/{@code het-han}/{@code huy}, which callers
     * must reject as a field error rather than pass through to the database.
     */
    public static Optional<MemberStatus> fromFeSlug(String slug) {
        if (slug == null) {
            return Optional.empty();
        }
        for (MemberStatus status : values()) {
            if (status.feSlug.equalsIgnoreCase(slug)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolve a stored value. Empty when the row holds something outside the domain,
     * which BE-03 surfaces as a reconciliation item instead of silently calling it active.
     */
    public static Optional<MemberStatus> fromDbValue(String value) {
        if (value == null) {
            return Optional.empty();
        }
        for (MemberStatus status : values()) {
            if (status.dbValue.equals(value)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }

    /** Accepted FE slugs, for field-error messages. */
    public static String acceptedFeSlugs() {
        return ACTIVE.feSlug + ", " + BLOCKED.feSlug + ", " + ARCHIVED.feSlug;
    }
}
