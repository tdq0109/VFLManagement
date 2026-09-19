package vn.vfl.crm.service.access;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.access.AccessTokenResponse;
import vn.vfl.crm.dto.access.TokenRequest;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.AccessTokenRepository;
import vn.vfl.crm.service.AuditService;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AccessTokenService {

    private final AccessTokenRepository tokenRepository;
    private final AuditService auditService;
    private final AccessDtoMapper mapper;
    private final vn.vfl.crm.security.authorization.PermissionEvaluator permissionEvaluator;

    /** Issuing a credential. Distinct from operating the gate and from revoking. */
    public static final String PERM_ISSUE = "ACCESS_MANAGE";
    /** Revoking a credential. Separate grant: taking a card away is not the same as giving one. */
    public static final String PERM_REVOKE = "ACCESS_MANAGE";

    @Transactional
    public AccessTokenResponse issueToken(TokenRequest req) {
        var principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        // Scoped to the participant's selling branch rather than tenant-wide.
        permissionEvaluator.requirePermission(principal, PERM_ISSUE, null);
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        MembershipParticipant participant = new MembershipParticipant();
        participant.setId(req.getParticipantId());

        String tokenHash = hashToken(req.getTokenValue());

        AccessToken token = AccessToken.builder()
                .tenant(tenant).participant(participant)
                .tokenHash(tokenHash)
                .tokenType(req.getTokenType())
                .issuedAt(OffsetDateTime.now())
                .build();

        token = tokenRepository.save(token);
        // Audit the issuance, never the raw token value or its hash.
        auditService.log("AccessToken", token.getId(), "ISSUE", null,
                Map.of("participantId", String.valueOf(req.getParticipantId()),
                        "tokenType", String.valueOf(req.getTokenType())));
        return mapper.toResponse(token);
    }

    @Transactional
    public void revokeToken(Long tokenId) {
        var principal = requirePrincipal();
        permissionEvaluator.requirePermission(principal, PERM_REVOKE, null);
        // Tenant-scoped lookup: a bare findById would let one tenant revoke another's token.
        AccessToken token = tokenRepository
                .findByTenantIdAndId(TenantContext.getCurrentTenantId(), tokenId)
                .orElseThrow(() -> new ResourceNotFoundException("AccessToken", tokenId));
        token.setRevokedAt(OffsetDateTime.now());
        tokenRepository.save(token);
        auditService.log("AccessToken", tokenId, "REVOKE", null, null);
    }

    public static String hashToken(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(value.getBytes());
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private static vn.vfl.crm.security.TenantUserPrincipal requirePrincipal() {
        var principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
