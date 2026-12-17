package vn.vfl.crm.service.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.auth.*;
import vn.vfl.crm.entity.platform.*;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.tenant.TenantUserRole;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.TenantNotFoundException;
import vn.vfl.crm.exception.TokenRefreshException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.*;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@Slf4j
public class AuthService {

    private static final String REFRESH_KEY_PREFIX = "refresh:";
    private static final String FAMILY_KEY_PREFIX = "refresh_family:";

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final TenantUserRoleRepository tenantUserRoleRepository;
    private final UserBranchRoleRepository userBranchRoleRepository;
    private final AppRolePermissionRepository appRolePermissionRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final PermissionEvaluator permissionEvaluator;
    private final UserProfileService userProfileService;
    private final PhienDangNhap phienDangNhap;

    public AuthService(UserRepository userRepository,
                       TenantRepository tenantRepository,
                       TenantUserRoleRepository tenantUserRoleRepository,
                       UserBranchRoleRepository userBranchRoleRepository,
                       AppRolePermissionRepository appRolePermissionRepository,
                       JwtTokenProvider jwtTokenProvider,
                       PasswordEncoder passwordEncoder,
                       StringRedisTemplate redisTemplate,
                       ObjectMapper objectMapper,
                       PermissionEvaluator permissionEvaluator,
                       UserProfileService userProfileService,
                       PhienDangNhap phienDangNhap) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.tenantUserRoleRepository = tenantUserRoleRepository;
        this.userBranchRoleRepository = userBranchRoleRepository;
        this.appRolePermissionRepository = appRolePermissionRepository;
        this.jwtTokenProvider = jwtTokenProvider;
        this.passwordEncoder = passwordEncoder;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.permissionEvaluator = permissionEvaluator;
        this.userProfileService = userProfileService;
        this.phienDangNhap = phienDangNhap;
    }

    // ═══════════════════════════════════════════════════════════════
    // LOGIN
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public TokenResponse login(LoginRequest request, String ipAddress, String userAgent) {
        // 1. Find all users with this login across all tenants
        List<User> users = userRepository.findAllByLoginWithTenant(request.getLogin());
        if (users.isEmpty() && request.getLogin() != null && request.getLogin().contains("@")) {
            // Frontend vfl-web đăng nhập bằng email nhân viên
            users = userRepository.findAllByEmployeeEmailWithTenant(request.getLogin().trim());
        }
        if (users.isEmpty()) {
            throw new BadCredentialsException("Invalid login or password");
        }

        // 2. Verify password — try against each user (same person may exist in multiple tenants)
        List<User> validUsers = users.stream()
                .filter(u -> passwordEncoder.matches(request.getPassword(), u.getPasswordHash()))
                .toList();

        if (validUsers.isEmpty()) {
            throw new BadCredentialsException("Invalid login or password");
        }

        // 3. Select active tenant
        User activeUser;
        String tenantCode = request.getTenantCode() == null ? "" : request.getTenantCode().trim();
        if (!tenantCode.isEmpty()) {
            // Màn đăng nhập nhập mã doanh nghiệp
            activeUser = validUsers.stream()
                    .filter(u -> u.getTenant().getCode().equalsIgnoreCase(tenantCode))
                    .findFirst()
                    .orElseThrow(() -> new TenantNotFoundException(
                            "Tài khoản không thuộc doanh nghiệp " + tenantCode.toUpperCase() + "."));
        } else if (request.getTenantId() != null) {
            // User specified a tenant
            activeUser = validUsers.stream()
                    .filter(u -> u.getTenant().getId().equals(request.getTenantId()))
                    .findFirst()
                    .orElseThrow(() -> new TenantNotFoundException("User does not belong to this tenant"));
        } else {
            /* Cùng email + mật khẩu ở nhiều doanh nghiệp mà không nhập mã: ưu tiên
               doanh nghiệp còn dùng được, rồi nơi đăng nhập gần nhất. */
            activeUser = validUsers.stream()
                    .sorted(Comparator
                            .comparing((User u) -> !u.getTenant().dangHoatDong())
                            .thenComparing(User::getLastLoginAt,
                                    Comparator.nullsLast(Comparator.reverseOrder())))
                    .findFirst()
                    .orElseThrow();
        }

        // 4. Check if user and tenant are active
        if (!activeUser.getIsActive()) {
            throw new DisabledException("Account is disabled");
        }
        kiemTenantDungDuoc(activeUser.getTenant());

        // 5. Build principal with roles & permissions
        TenantUserPrincipal principal = buildPrincipal(activeUser, validUsers);

        // 6. Generate tokens — access token mang sid = family để thu hồi theo phiên (PhienDangNhap)
        String familyId = UUID.randomUUID().toString();
        String accessToken = jwtTokenProvider.generateAccessToken(principal, familyId);
        String refreshToken = jwtTokenProvider.generateRefreshToken();

        // 7. Store refresh token in Redis
        storeRefreshToken(refreshToken, activeUser.getId(), activeUser.getTenant().getId(),
                familyId, ipAddress, userAgent);

        // 8. Update last login
        activeUser.setLastLoginAt(OffsetDateTime.now());
        userRepository.save(activeUser);

        // 9. Build response
        return buildTokenResponse(accessToken, refreshToken, principal);
    }

    // ═══════════════════════════════════════════════════════════════
    // REFRESH
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public TokenResponse refresh(String refreshToken, String ipAddress, String userAgent) {
        String tokenHash = sha256(refreshToken);
        String redisKey = REFRESH_KEY_PREFIX + tokenHash;

        // 1. Lookup in Redis
        String json = redisTemplate.opsForValue().get(redisKey);
        if (json == null) {
            throw new TokenRefreshException("Refresh token is invalid or expired");
        }

        RefreshTokenData data = deserialize(json);

        // 2. Check if family has been revoked (theft detection)
        String familyKey = FAMILY_KEY_PREFIX + data.getFamilyId();
        String familyStatus = redisTemplate.opsForValue().get(familyKey);
        if ("revoked".equals(familyStatus)) {
            // Family was revoked — token theft detected
            redisTemplate.delete(redisKey);
            throw new TokenRefreshException("Token reuse detected. Please login again.");
        }

        // 3. Revoke old refresh token
        redisTemplate.delete(redisKey);

        /* 3b. Tài khoản đã bị thu hồi mọi phiên (đổi / đặt lại mật khẩu, khoá) sau khi token này
           được cấp: không cấp tiếp — phiên này phải đăng nhập lại. */
        if (phienDangNhap.biThuHoi(data.getUserId(), data.getFamilyId(), data.getCreatedAtEpochMs())) {
            throw new TokenRefreshException("Phiên đăng nhập đã bị thu hồi. Vui lòng đăng nhập lại.");
        }

        // 4. Load user and build new tokens
        User user = userRepository.findByTenantIdAndId(data.getTenantId(), data.getUserId())
                .orElseThrow(() -> new TokenRefreshException("User not found"));

        if (!user.getIsActive()) {
            throw new DisabledException("Account is disabled");
        }
        /* Doanh nghiệp bị tạm ngưng / hết hạn dùng thử giữa phiên: không cấp token mới. */
        try {
            kiemTenantDungDuoc(user.getTenant());
        } catch (TenantNotFoundException e) {
            throw new TokenRefreshException(e.getMessage());
        }

        // Load all tenant users for this login
        List<User> allUsers = userRepository.findAllByLoginWithTenant(user.getLogin());
        TenantUserPrincipal principal = buildPrincipal(user, allUsers);

        // 5. Generate new token pair (same family)
        String newAccessToken = jwtTokenProvider.generateAccessToken(principal, data.getFamilyId());
        String newRefreshToken = jwtTokenProvider.generateRefreshToken();
        storeRefreshToken(newRefreshToken, data.getUserId(), data.getTenantId(),
                data.getFamilyId(), ipAddress, userAgent);

        return buildTokenResponse(newAccessToken, newRefreshToken, principal);
    }

    // ═══════════════════════════════════════════════════════════════
    // LOGOUT
    // ═══════════════════════════════════════════════════════════════

    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;

        String tokenHash = sha256(refreshToken);
        String redisKey = REFRESH_KEY_PREFIX + tokenHash;

        // Read family before deleting
        String json = redisTemplate.opsForValue().get(redisKey);
        if (json != null) {
            RefreshTokenData data = deserialize(json);
            // Mark family as revoked (prevents any remaining tokens in this family)
            String familyKey = FAMILY_KEY_PREFIX + data.getFamilyId();
            redisTemplate.opsForValue().set(familyKey, "revoked",
                    jwtTokenProvider.getRefreshTokenExpiryMs(), TimeUnit.MILLISECONDS);
        }

        redisTemplate.delete(redisKey);
    }

    // ═══════════════════════════════════════════════════════════════
    // REGISTER (Admin only)
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public TokenResponse.UserInfo register(RegisterRequest request) {
        /* Tenant do PHIÊN quyết định, không do thân yêu cầu.
         *
         * Trước thay đổi này, một ADMIN của tenant A gửi tenantId của tenant B thì tài khoản
         * ra đời trong tenant B. Các bảng users / app_roles / tenant_user_roles KHÔNG bật RLS,
         * nên không có lưới đỡ nào ở tầng dưới. Giữ nguyên trường tenantId để không phá vỡ các
         * script đang gọi, nhưng nó chỉ còn được phép khẳng định lại tenant hiện tại.
         *
         * Đường được khuyến nghị cho việc cấp tài khoản là POST /api/v1/accounts
         * (TaiKhoanService): ở đó quyền là grant thật, và vai trò được kiểm thuộc tenant. */
        Long tenantHienTai = TenantContext.getCurrentTenantId();
        if (tenantHienTai != null
                && request.getTenantId() != null
                && !tenantHienTai.equals(request.getTenantId())) {
            throw new InsufficientScopeException("ACCOUNT_MANAGE", null);
        }
        Long tenantId = request.getTenantId() != null ? request.getTenantId() : tenantHienTai;
        if (tenantId == null) {
            throw new TenantNotFoundException("Tenant not found");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new TenantNotFoundException("Tenant not found"));

        // Check for duplicate login within tenant
        if (userRepository.findByTenantIdAndLogin(tenant.getId(), request.getLogin()).isPresent()) {
            throw new IllegalArgumentException("Login already exists in this tenant");
        }

        // Create user
        User user = User.builder()
                .tenant(tenant)
                .login(request.getLogin())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .isActive(true)
                .build();

        // Link employee if provided
        if (request.getEmployeeId() != null) {
            Employee employee = new Employee();
            employee.setId(request.getEmployeeId());
            user.setEmployee(employee);
        }

        user = userRepository.save(user);

        // Assign tenant-level roles
        if (request.getRoleIds() != null && !request.getRoleIds().isEmpty()) {
            for (Long roleId : request.getRoleIds()) {
                TenantUserRole tur = new TenantUserRole();
                tur.setTenant(tenant);
                tur.setUser(user);
                AppRole role = new AppRole();
                role.setId(roleId);
                tur.setRole(role);
                tenantUserRoleRepository.save(tur);
            }
        }

        return TokenResponse.UserInfo.builder()
                .id(user.getId())
                .login(user.getLogin())
                .activeTenantId(tenant.getId())
                .activeTenantCode(tenant.getCode())
                .tenants(List.of(TokenResponse.TenantSummary.builder()
                        .id(tenant.getId())
                        .code(tenant.getCode())
                        .name(tenant.getName())
                        .build()))
                .build();
    }

    // ═══════════════════════════════════════════════════════════════
    // INTERNAL HELPERS
    // ═══════════════════════════════════════════════════════════════

    /** Doanh nghiệp phải đang hoạt động và (nếu dùng thử) chưa hết hạn. */
    private static void kiemTenantDungDuoc(Tenant tenant) {
        if (!"active".equals(tenant.getStatus())) {
            throw new TenantNotFoundException("Doanh nghiệp " + tenant.getCode() + " đang tạm ngưng.");
        }
        if (tenant.hetHanDungThu()) {
            throw new TenantNotFoundException("Doanh nghiệp " + tenant.getCode() + " đã hết hạn dùng thử.");
        }
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /**
     * V60 — phiên của TÀI KHOẢN HỆ THỐNG gắn với một thiết bị (máy khuôn mặt), dựng từ DB, không qua mật
     * khẩu hay JWT. Webhook của thiết bị đã được xác thực bằng chữ ký HMAC; phiên này chỉ để các service
     * dùng chung (check-in quầy) kiểm quyền theo CLB và ghi người thực hiện đúng như một request thường.
     *
     * <p>Tài khoản bị khoá ({@code is_active = false}) hoặc không thuộc tenant → rỗng: gỡ quyền một máy
     * bằng cách khoá tài khoản của nó ở màn Tài khoản.
     */
    @Transactional(readOnly = true)
    public java.util.Optional<TenantUserPrincipal> principalHeThong(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) return java.util.Optional.empty();
        // Lớp này nằm ngoài TenantContextAspect (chạy lúc chưa có phiên): tự đặt tenant cho RLS.
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        em.createNativeQuery("SELECT set_config('crm.user_id', :u, true)")
                .setParameter("u", String.valueOf(userId)).getSingleResult();
        return userRepository.findById(userId)
                .filter(u -> u.getTenant() != null && tenantId.equals(u.getTenant().getId()))
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .map(u -> buildPrincipal(u, List.of(u)));
    }

    /**
     * Permission codes of a signed-in session, resolved from the DB exactly as at login (role permissions,
     * SRS code expansion, personal permissions, direct-manager permission). The access token no longer carries
     * them (see {@link vn.vfl.crm.security.SessionPermissions}). Unknown, inactive or foreign-tenant user → empty.
     */
    @Transactional(readOnly = true)
    public Set<String> sessionPermissions(Long tenantId, Long userId) {
        return principalHeThong(tenantId, userId)
                .map(TenantUserPrincipal::getPermissions)
                .orElse(Set.of());
    }

    /**
     * Build TenantUserPrincipal with roles, permissions, and tenant list.
     */
    /**
     * Xác thực tại chỗ một tài khoản khác trong CÙNG tenant, không cấp token, không đổi phiên đang
     * đăng nhập — dùng khi Quản lý CLB nhập tài khoản + mật khẩu của mình trên máy lễ tân để duyệt
     * một thao tác (CHK-07 cho vào ngoại lệ).
     *
     * <p>Mật khẩu chỉ được so với băm, không lưu, không ghi log. Sai tài khoản, sai mật khẩu, tài
     * khoản bị khoá hay tenant khác đều trả rỗng như nhau — bên gọi không phân biệt được để dò.
     *
     * @param login tên đăng nhập hoặc email nhân viên, như màn đăng nhập
     */
    @Transactional(readOnly = true)
    public java.util.Optional<TenantUserPrincipal> xacThucTaiCho(Long tenantId, String login, String password) {
        if (tenantId == null || login == null || login.isBlank() || password == null || password.isEmpty()) {
            return java.util.Optional.empty();
        }
        String l = login.trim();
        List<User> users = userRepository.findAllByLoginWithTenant(l);
        if (users.isEmpty() && l.contains("@")) {
            users = userRepository.findAllByEmployeeEmailWithTenant(l);
        }
        return users.stream()
                .filter(u -> u.getTenant().getId().equals(tenantId))
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .filter(u -> u.getPasswordHash() != null && passwordEncoder.matches(password, u.getPasswordHash()))
                .findFirst()
                .map(u -> buildPrincipal(u, List.of(u)));
    }

    private TenantUserPrincipal buildPrincipal(User activeUser, List<User> allTenantUsers) {
        Long tenantId = activeUser.getTenant().getId();

        // Tenant-level roles
        List<TenantUserRole> tenantRoles =
                tenantUserRoleRepository.findByTenantIdAndUserIdWithRole(tenantId, activeUser.getId());
        Set<String> roleCodes = tenantRoles.stream()
                .map(tur -> tur.getRole().getCode())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        /* Kept apart from roleCodes, which also receives the branch roles below: a role held both at
           tenant level and at a branch must still count as tenant-level (PermissionEvaluator). */
        Set<String> tenantRoleCodes = Set.copyOf(roleCodes);

        // Branch-level roles
        List<UserBranchRole> branchRoles =
                userBranchRoleRepository.findByTenantIdAndUserIdWithRoleAndBranch(tenantId, activeUser.getId());
        Map<Long, Set<String>> branchRoleMap = new LinkedHashMap<>();
        Set<Long> allRoleIds = new LinkedHashSet<>();

        for (TenantUserRole tr : tenantRoles) {
            allRoleIds.add(tr.getRole().getId());
        }
        for (UserBranchRole br : branchRoles) {
            branchRoleMap.computeIfAbsent(br.getBranch().getId(), k -> new LinkedHashSet<>())
                    .add(br.getRole().getCode());
            allRoleIds.add(br.getRole().getId());
            roleCodes.add(br.getRole().getCode()); // merge branch roles into total roles
        }

        /* V53 — "Làm việc ở mọi CLB" (cờ của vai trò ở màn Vai trò & quyền, hoặc ngoại lệ của nhân viên):
           vai trò được bật coi như có tại MỌI CLB đang hoạt động. Mở rộng ngay ở đây — mọi kiểm quyền theo CLB
           (PermissionEvaluator) và phạm vi CLB của màn đọc branchRoles — nên CLB mở thêm về sau tự có, tắt cờ là
           hết hiệu lực từ lần làm mới phiên kế tiếp, không phải cấp / gỡ từng dòng user_branch_roles. */
        Set<String> vaiTroTaiClb = new LinkedHashSet<>();
        branchRoleMap.values().forEach(vaiTroTaiClb::addAll);
        UserProfileService.PhamViMoiClb moiClb =
                userProfileService.phamViMoiClb(tenantId, activeUser.getId(), vaiTroTaiClb);
        if (moiClb.bat()) {
            for (Long clb : moiClb.clb()) {
                branchRoleMap.computeIfAbsent(clb, k -> new LinkedHashSet<>()).addAll(moiClb.vaiTro());
            }
        }

        // Resolve permissions from all roles
        Set<String> permissionCodes = new LinkedHashSet<>();
        if (!allRoleIds.isEmpty()) {
            List<AppRolePermission> rolePerms = appRolePermissionRepository
                    .findByTenantIdAndRoleIdInWithPermission(tenantId, List.copyOf(allRoleIds));
            rolePerms.forEach(rp -> permissionCodes.add(rp.getPermission().getCode()));
        }
        // GĐ 1 (SRS v1.0): giữ mã cũ = giữ luôn mã SRS thay thế nó, để service đã đổi sang mã SRS
        // vẫn mở cho đúng những người hôm nay đang làm được việc đó. Xem MaQuyenSrs.
        Set<String> daMoRong = MaQuyenSrs.moRong(permissionCodes);
        permissionCodes.clear();
        permissionCodes.addAll(daMoRong);

        /* V55 — quyền riêng của tài khoản (màn Tài khoản): cộng vào quyền phẳng (authority, FE) và mang riêng
           trong phiên để PermissionEvaluator cho qua tại các CLB tài khoản làm việc. */
        Set<String> quyenRieng = MaQuyenSrs.moRong(userProfileService.quyenRieng(tenantId, activeUser.getId()));
        permissionCodes.addAll(quyenRieng);
        /* Direct manager of someone: sees only those direct reports on the employee screen (MaQuyenSrs.HR_TEAM_VIEW).
           Assigning / removing a manager takes effect at the next session refresh. */
        if (userProfileService.managesDirectReports(tenantId, activeUser.getId())) {
            permissionCodes.add(MaQuyenSrs.HR_TEAM_VIEW);
        }

        // Build tenant list
        List<TenantUserPrincipal.TenantInfo> tenantList = allTenantUsers.stream()
                .map(u -> new TenantUserPrincipal.TenantInfo(
                        u.getTenant().getId(),
                        u.getTenant().getCode(),
                        u.getTenant().getName()))
                .toList();

        return new TenantUserPrincipal(
                activeUser.getId(),
                activeUser.getLogin(),
                activeUser.getPasswordHash(),
                activeUser.getIsActive(),
                tenantList,
                tenantId,
                activeUser.getTenant().getCode(),
                roleCodes,
                permissionCodes,
                branchRoleMap,
                moiClb.bat(),
                quyenRieng,
                tenantRoleCodes
        );
    }

    private void storeRefreshToken(String rawToken, Long userId, Long tenantId,
                                    String familyId, String ipAddress, String userAgent) {
        String hash = sha256(rawToken);
        RefreshTokenData data = RefreshTokenData.builder()
                .userId(userId)
                .tenantId(tenantId)
                .familyId(familyId)
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .createdAtEpochMs(System.currentTimeMillis())
                .build();

        String key = REFRESH_KEY_PREFIX + hash;
        redisTemplate.opsForValue().set(key, serialize(data),
                jwtTokenProvider.getRefreshTokenExpiryMs(), TimeUnit.MILLISECONDS);
    }

    private TokenResponse buildTokenResponse(String accessToken, String refreshToken,
                                              TenantUserPrincipal principal) {
        return TokenResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getAccessTokenExpiryMs() / 1000)
                .refreshExpiresIn(jwtTokenProvider.getRefreshTokenExpiryMs() / 1000)
                .user(userProfileService.enrich(TokenResponse.UserInfo.builder()
                        .id(principal.getUserId())
                        .login(principal.getLogin())
                        .activeTenantId(principal.getActiveTenantId())
                        .activeTenantCode(principal.getActiveTenantCode())
                        .tenants(principal.getTenants().stream()
                                .map(t -> TokenResponse.TenantSummary.builder()
                                        .id(t.id())
                                        .code(t.code())
                                        .name(t.name())
                                        .build())
                                .toList())
                        .roles(List.copyOf(principal.getRoles()))
                        .permissions(List.copyOf(principal.getPermissions()))
                        .branchPermissions(permissionEvaluator.resolveBranchPermissions(principal))
                        .build(), principal))
                .build();
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private String serialize(RefreshTokenData data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize refresh token data", e);
        }
    }

    private RefreshTokenData deserialize(String json) {
        try {
            return objectMapper.readValue(json, RefreshTokenData.class);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to deserialize refresh token data", e);
        }
    }
}
