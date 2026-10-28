package vn.vfl.crm.dto.access;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * Access token response — contract schema {@code AccessTokenResponse}
 * (membership.openapi.yaml). Replaces direct serialization of
 * {@link vn.vfl.crm.entity.access.AccessToken}.
 * <p>
 * Whitelist: never exposes {@code tokenHash} (credential material) nor the
 * tenant/participant object graph.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccessTokenResponse {
    private String id;
    private String participantId;
    private String tokenType;
    private OffsetDateTime issuedAt;
    private OffsetDateTime expiresAt;
}
