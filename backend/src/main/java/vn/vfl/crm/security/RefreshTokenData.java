package vn.vfl.crm.security;

import lombok.*;

import java.io.Serializable;

/**
 * Refresh token data stored in Redis.
 * Key pattern: "refresh:{tokenHash}"
 * TTL: app.jwt.refresh-token-expiry-days
 */
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class RefreshTokenData implements Serializable {

    private Long userId;
    private Long tenantId;
    private String familyId; // UUID string — used for theft detection
    private String ipAddress;
    private String userAgent;
    private long createdAtEpochMs;
}
