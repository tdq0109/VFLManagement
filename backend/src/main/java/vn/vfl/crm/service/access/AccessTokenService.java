package vn.vfl.crm.service.access;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.access.TokenRequest;
import vn.vfl.crm.entity.access.AccessToken;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.AccessTokenRepository;
import vn.vfl.crm.service.AuditService;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class AccessTokenService {

    private final AccessTokenRepository tokenRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('ACCESS_MANAGE')")
    public AccessToken issueToken(TokenRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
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
        auditService.log("AccessToken", token.getId(), "ISSUE", null, req);
        return token;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('ACCESS_MANAGE')")
    public void revokeToken(Long tokenId) {
        AccessToken token = tokenRepository.findById(tokenId)
                .orElseThrow(() -> new IllegalArgumentException("Token not found"));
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
}
