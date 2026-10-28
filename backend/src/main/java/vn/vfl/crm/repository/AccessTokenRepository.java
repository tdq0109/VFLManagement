package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import vn.vfl.crm.entity.access.AccessToken;
import java.util.Optional;

public interface AccessTokenRepository extends JpaRepository<AccessToken, Long> {
    Optional<AccessToken> findByTenantIdAndTokenHash(Long tenantId, String tokenHash);

    /** Tenant-scoped lookup — required before any mutation addressed by raw id. */
    Optional<AccessToken> findByTenantIdAndId(Long tenantId, Long id);

    /**
     * Tokens that still work for a participant (BE-10B): not revoked and not expired.
     * Used to revoke a transferred-away member's card so it stops opening the gate.
     */
    @Query("""
            SELECT t FROM AccessToken t
            WHERE t.tenant.id = :tenantId
              AND t.participant.id = :participantId
              AND t.revokedAt IS NULL
              AND (t.expiresAt IS NULL OR t.expiresAt > :at)
            """)
    List<AccessToken> findActiveByTenantIdAndParticipantId(@Param("tenantId") Long tenantId,
                                                           @Param("participantId") Long participantId,
                                                           @Param("at") OffsetDateTime at);
}
