package vn.vfl.crm.service.auth;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.auth.TokenResponse;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dựng hồ sơ người dùng theo hợp đồng frontend vfl-web: họ tên, vai trò FE
 * (chữ thường), danh sách CLB được phép và cờ toàn hệ thống.
 *
 * Vai trò DB (app_roles.code) → vai trò FE, lấy vai trò cấp cao nhất.
 * Toàn hệ thống: ADMIN hoặc DIRECTOR. Còn lại: các chi nhánh trong user_branch_roles.
 */
@Service
public class UserProfileService {

    /** Thứ tự từ cao xuống thấp. */
    private static final List<Map.Entry<String, String>> ROLE_MAP = List.of(
            Map.entry("ADMIN", "ceo"),
            Map.entry("CEO", "ceo"),
            Map.entry("DIRECTOR", "director"),
            Map.entry("MANAGER", "manager"),
            Map.entry("ACCOUNTANT", "accountant"),
            Map.entry("LEADER", "leader"),
            Map.entry("STAFF", "staff"),
            Map.entry("COACH", "coach"),
            Map.entry("CTV", "ctv")
    );

    public static final Set<String> ALL_LOCATION_ROLES = Set.of("ADMIN", "CEO", "DIRECTOR");

    @PersistenceContext
    private EntityManager em;

    public static String feRole(Set<String> dbRoles) {
        for (Map.Entry<String, String> e : ROLE_MAP) {
            if (dbRoles.contains(e.getKey())) return e.getValue();
        }
        return "ctv";
    }

    public static boolean isAllLocations(Set<String> dbRoles) {
        return dbRoles.stream().anyMatch(ALL_LOCATION_ROLES::contains);
    }

    /** Bổ sung các trường FE vào {@code info} (đã có id/login/roles…). */
    @Transactional(readOnly = true)
    public TokenResponse.UserInfo enrich(TokenResponse.UserInfo info, TenantUserPrincipal principal) {
        Long tenantId = principal.getActiveTenantId();
        User user = em.createQuery(
                        "select u from User u left join fetch u.employee where u.id = :id and u.tenant.id = :t",
                        User.class)
                .setParameter("id", principal.getUserId())
                .setParameter("t", tenantId)
                .getResultStream().findFirst().orElse(null);

        String fullName = principal.getLogin();
        String email = null;
        if (user != null && user.getEmployee() != null) {
            fullName = user.getEmployee().getFullName();
            email = user.getEmployee().getEmail();
        }
        if (email == null && principal.getLogin() != null && principal.getLogin().contains("@")) {
            email = principal.getLogin();
        }

        boolean all = isAllLocations(principal.getRoles());
        List<Branch> branches;
        if (all) {
            branches = em.createQuery(
                            "select b from Branch b where b.tenant.id = :t and b.isActive = true order by b.id",
                            Branch.class)
                    .setParameter("t", tenantId)
                    .getResultList();
        } else if (principal.getBranchRoles().isEmpty()) {
            branches = List.of();
        } else {
            branches = em.createQuery(
                            "select b from Branch b where b.tenant.id = :t and b.id in :ids order by b.id",
                            Branch.class)
                    .setParameter("t", tenantId)
                    .setParameter("ids", principal.getBranchRoles().keySet())
                    .getResultList();
        }

        Tenant tenant = em.find(Tenant.class, tenantId);
        if (tenant != null) {
            info.setTenantName(tenant.getName());
            info.setTenantTrial(Boolean.TRUE.equals(tenant.getIsTrial()));
            info.setTrialEndsAt(tenant.getTrialEndsAt() == null ? null : tenant.getTrialEndsAt().toInstant().toString());
        }
        info.setPlatformAdmin(user != null && Boolean.TRUE.equals(user.getIsPlatformAdmin())
                && tenant != null && Boolean.TRUE.equals(tenant.getIsPlatform()));

        info.setFullName(fullName);
        info.setEmail(email);
        info.setRole(feRole(principal.getRoles()));
        info.setAllLocations(all);
        info.setLocations(branches.stream()
                .map(b -> TokenResponse.LocationInfo.builder()
                        .id(String.valueOf(b.getId()))
                        .name(b.getName())
                        .shortName(b.getCode())
                        .build())
                .toList());
        return info;
    }
}
