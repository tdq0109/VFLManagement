package vn.vfl.crm.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.TenantRepository;
import vn.vfl.crm.service.AuditService;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class TenantSettingsService {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode getSettings() {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Tenant not found"));

        String settings = tenant.getSettings();
        if (settings == null || settings.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(settings);
        } catch (JsonProcessingException e) {
            return objectMapper.createObjectNode();
        }
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode updateSettings(Map<String, Object> patch) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Tenant not found"));

        try {
            ObjectNode current;
            if (tenant.getSettings() != null && !tenant.getSettings().isBlank()) {
                current = (ObjectNode) objectMapper.readTree(tenant.getSettings());
            } else {
                current = objectMapper.createObjectNode();
            }

            String beforeJson = objectMapper.writeValueAsString(current);

            // Merge patch into current
            ObjectNode patchNode = objectMapper.valueToTree(patch);
            patchNode.fields().forEachRemaining(entry -> current.set(entry.getKey(), entry.getValue()));

            String newSettings = objectMapper.writeValueAsString(current);
            tenant.setSettings(newSettings);
            tenantRepository.save(tenant);

            auditService.log("TenantSettings", tenantId, "UPDATE_SETTINGS", beforeJson, newSettings);

            return current;
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to process settings JSON", e);
        }
    }
}
