package vn.vfl.crm.exception;

import lombok.Getter;

/**
 * Thrown when an entity is not found within the current tenant scope.
 * Mapped to 404 by GlobalExceptionHandler.
 * <p>
 * Replaces {@code IllegalArgumentException("Member not found")} pattern
 * to properly distinguish 404 from 400.
 */
@Getter
public class ResourceNotFoundException extends RuntimeException {

    private final String resourceType;
    private final String resourceId;

    public ResourceNotFoundException(String resourceType, Object resourceId) {
        super(resourceType + " " + resourceId + " not found");
        this.resourceType = resourceType;
        this.resourceId = String.valueOf(resourceId);
    }

    public ResourceNotFoundException(String resourceType, Object resourceId, String detail) {
        super(detail);
        this.resourceType = resourceType;
        this.resourceId = String.valueOf(resourceId);
    }

    /**
     * Derives machine-readable code: "Member" → "MEMBER_NOT_FOUND".
     */
    public String getCode() {
        return resourceType.toUpperCase()
                .replaceAll("[^A-Z0-9]", "_")
                + "_NOT_FOUND";
    }
}
