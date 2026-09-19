package vn.vfl.crm.exception;

import lombok.Getter;

/**
 * Thrown when an authenticated user lacks the required permission at the required scope.
 * Maps to HTTP 403 with structured error code {@code INSUFFICIENT_PERMISSION}.
 */
@Getter
public class InsufficientScopeException extends RuntimeException {

    private final String permissionCode;
    private final Long resourceBranchId;

    public InsufficientScopeException(String permissionCode, Long resourceBranchId) {
        super(String.format("Permission '%s' not granted at branch %s",
                permissionCode, resourceBranchId != null ? resourceBranchId : "(tenant)"));
        this.permissionCode = permissionCode;
        this.resourceBranchId = resourceBranchId;
    }

    public InsufficientScopeException(String permissionCode) {
        this(permissionCode, null);
    }
}
