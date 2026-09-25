package vn.vfl.crm.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.platform.AuditLog;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.AuditLogRepository;

import java.util.Map;
import java.util.Set;

/**
 * Append-only audit log service (ADM04).
 * Records tenant/actor/branch/entity/action/before-after with sensitive data masking.
 */
@Service
@Slf4j
public class AuditService {

    /* Tên trường nhạy cảm, so khớp CHÍNH XÁC. Đó là lý do các DTO tiếng Việt phải có tên
       riêng ở đây: `matKhau` không khớp "password", nên nếu thiếu dòng dưới thì mật khẩu thô
       của mọi lần tạo tài khoản sẽ nằm nguyên văn trong `audit_logs.after_data`. */
    private static final Set<String> SENSITIVE_FIELDS = Set.of(
            "passwordHash", "password", "cccd", "identity_number",
            "tokenHash", "secret", "token",
            "matKhau", "matKhauMoi");

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Audit cho việc do HỆ THỐNG làm (job theo lịch): không có người đăng nhập, nên tenant lấy
     * từ tham số và người thực hiện để trống ({@code actor_user_id} cho phép null).
     */
    public void logHeThong(Long tenantId, String entityType, Long entityId, String action,
                           Object beforeState, Object afterState) {
        try {
            Tenant tenant = new Tenant();
            tenant.setId(tenantId);
            auditLogRepository.save(AuditLog.builder()
                    .tenant(tenant)
                    .entityType(entityType)
                    .entityId(entityId)
                    .action(action)
                    .beforeData(maskAndSerialize(beforeState))
                    .afterData(maskAndSerialize(afterState))
                    .build());
        } catch (Exception e) {
            log.error("Failed to write system audit log: entity={}, id={}, action={}",
                    entityType, entityId, action, e);
        }
    }

    public void log(String entityType, Long entityId, String action,
                    Object beforeState, Object afterState) {
        log(entityType, entityId, action, beforeState, afterState, null);
    }

    public void log(String entityType, Long entityId, String action,
                    Object beforeState, Object afterState, Long branchId) {
        try {
            Long tenantId = TenantContext.getCurrentTenantId();
            Long userId = TenantContext.getCurrentUserId();

            Tenant tenant = new Tenant();
            tenant.setId(tenantId);
            User actor = new User();
            actor.setId(userId);

            AuditLog entry = AuditLog.builder()
                    .tenant(tenant)
                    .actorUser(actor)
                    .entityType(entityType)
                    .entityId(entityId)
                    .action(action)
                    .beforeData(maskAndSerialize(beforeState))
                    .afterData(maskAndSerialize(afterState))
                    .build();

            if (branchId != null) {
                Branch branch = new Branch();
                branch.setId(branchId);
                entry.setBranch(branch);
            }

            auditLogRepository.save(entry);
        } catch (Exception e) {
            log.error("Failed to write audit log: entity={}, id={}, action={}",
                    entityType, entityId, action, e);
        }
    }

    @SuppressWarnings("unchecked")
    private String maskAndSerialize(Object obj) {
        if (obj == null) return null;
        try {
            String json = objectMapper.writeValueAsString(obj);
            Map<String, Object> map = objectMapper.readValue(json, Map.class);
            maskSensitive(map);
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private void maskSensitive(Map<String, Object> map) {
        for (String key : map.keySet()) {
            if (SENSITIVE_FIELDS.contains(key)) {
                map.put(key, "***MASKED***");
            } else if (map.get(key) instanceof Map nested) {
                maskSensitive(nested);
            }
        }
    }
}
