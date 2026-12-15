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

    /**
     * Thứ tự từ cao xuống thấp — khớp ROLE_RANK của lib/auth/permissions.ts (FE).
     *
     * <p>GĐ 1 (SRS v1.0, 13/10/2026) thêm 6 vai trò: Kế toán trưởng, Quản lý PT, Marketing, Sale,
     * Lễ tân, Thu ngân. Bậc chỉ để FE ẩn/hiện; quyền thật vẫn do grant quyết định.
     */
    private static final List<Map.Entry<String, String>> ROLE_MAP = List.of(
            Map.entry("ADMIN", "ceo"),
            Map.entry("CEO", "ceo"),
            Map.entry("DIRECTOR", "director"),
            Map.entry("MANAGER", "manager"),
            Map.entry("CHIEF_ACCOUNTANT", "chief_accountant"),
            Map.entry("ACCOUNTANT", "accountant"),
            Map.entry("PT_MANAGER", "pt_manager"),
            Map.entry("LEADER", "leader"),
            Map.entry("MARKETING", "marketing"),
            Map.entry("SALE", "sale"),
            Map.entry("RECEPTION", "reception"),
            Map.entry("CASHIER", "cashier"),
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

    /** Kết quả {@link #phamViMoiClb}: vai trò được mở ra mọi CLB, và các CLB đang hoạt động. */
    public record PhamViMoiClb(Set<String> vaiTro, List<Long> clb) {
        public boolean bat() {
            return !vaiTro.isEmpty() && !clb.isEmpty();
        }
    }

    /**
     * V53 — "Làm việc ở mọi CLB". Trong các vai trò người dùng đang giữ tại CLB ({@code vaiTroTaiClb}), vai trò
     * nào được mở ra MỌI CLB đang hoạt động:
     * <ul>
     *   <li>ngoại lệ của nhân viên {@code employees.all_branches_override = true} → mọi vai trò;</li>
     *   <li>ngoại lệ {@code = false} → không vai trò nào;</li>
     *   <li>không có ngoại lệ → các vai trò bật {@code app_roles.all_branches} (màn Vai trò &amp; quyền).</li>
     * </ul>
     * Gọi lúc dựng phiên (AuthService) — chưa có SecurityContext nên tự đặt ngữ cảnh tenant như {@link #enrich}.
     */
    @Transactional(readOnly = true)
    public PhamViMoiClb phamViMoiClb(Long tenantId, Long userId, Set<String> vaiTroTaiClb) {
        if (tenantId == null || userId == null || vaiTroTaiClb == null || vaiTroTaiClb.isEmpty()) {
            return new PhamViMoiClb(Set.of(), List.of());
        }
        datNgetCanh(tenantId, userId);
        /* Danh sách chứ không stream: dòng có thật nhưng cột NULL (theo vai trò) là phần tử null — findFirst() ném. */
        List<?> dongNgoaiLe = em.createNativeQuery("""
                        select e.all_branches_override from users u join employees e on e.id = u.employee_id
                         where u.id = :u and u.tenant_id = :t""")
                .setParameter("u", userId).setParameter("t", tenantId)
                .getResultList();
        Object ngoaiLe = dongNgoaiLe.isEmpty() ? null : dongNgoaiLe.get(0);
        Set<String> vaiTro;
        if (Boolean.TRUE.equals(ngoaiLe)) {
            vaiTro = new java.util.LinkedHashSet<>(vaiTroTaiClb);
        } else if (Boolean.FALSE.equals(ngoaiLe)) {
            vaiTro = Set.of();
        } else {
            @SuppressWarnings("unchecked")
            List<String> bat = em.createNativeQuery("""
                            select code from app_roles where tenant_id = :t and all_branches and code in (:ma)""")
                    .setParameter("t", tenantId).setParameter("ma", vaiTroTaiClb).getResultList();
            vaiTro = new java.util.LinkedHashSet<>(bat);
        }
        if (vaiTro.isEmpty()) return new PhamViMoiClb(Set.of(), List.of());
        List<Long> clb = em.createQuery(
                        "select b.id from Branch b where b.tenant.id = :t and b.isActive = true order by b.id", Long.class)
                .setParameter("t", tenantId).getResultList();
        return new PhamViMoiClb(Set.copyOf(vaiTro), List.copyOf(clb));
    }

    /**
     * V55 — quyền riêng của tài khoản ({@code user_permissions}), cộng thêm ngoài quyền của vai trò. Có hiệu lực ở
     * mọi CLB tài khoản làm việc (xem PermissionEvaluator). Gọi lúc dựng phiên như {@link #phamViMoiClb}.
     */
    @Transactional(readOnly = true)
    public Set<String> quyenRieng(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) return Set.of();
        datNgetCanh(tenantId, userId);
        @SuppressWarnings("unchecked")
        List<String> ma = em.createNativeQuery("""
                        select p.code from user_permissions up join permissions p on p.id = up.permission_id
                         where up.tenant_id = :t and up.user_id = :u order by p.code""")
                .setParameter("t", tenantId).setParameter("u", userId).getResultList();
        return new java.util.LinkedHashSet<>(ma);
    }

    /** True when the account's employee is the direct manager of someone's active primary position. */
    public boolean managesDirectReports(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) return false;
        datNgetCanh(tenantId, userId);
        return !em.createNativeQuery("""
                        select 1 from users u
                          join employee_job_roles j on j.tenant_id = u.tenant_id and j.manager_employee_id = u.employee_id
                          join employees e on e.tenant_id = j.tenant_id and e.id = j.employee_id
                         where u.tenant_id = :t and u.id = :u and j.is_primary and j.valid_to is null
                           and e.employment_status <> 'terminated'
                         limit 1""")
                .setParameter("t", tenantId).setParameter("u", userId).getResultList().isEmpty();
    }

    /** V54 — màn ẩn và màn mở đầu của người dùng, gộp từ các vai trò đang giữ. */
    public record ManHinh(List<String> an, String moDau) {
    }

    /**
     * V54 — bật / tắt màn hình theo vai trò (màn Vai trò &amp; quyền). Người giữ nhiều vai trò: màn bị ẩn chỉ khi
     * MỌI vai trò đều ẩn nó (hiện là cộng dồn, như quyền). Màn mở đầu: của vai trò cao nhất có khai, theo
     * {@link #ROLE_MAP}. Lớp hiển thị — quyền thật vẫn do mã quyền.
     */
    ManHinh manHinh(Long tenantId, java.util.Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) return new ManHinh(List.of(), null);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select code, array_to_string(hidden_screens, E'\\n'), home_screen
                          from app_roles where tenant_id = :t and code in (:ma)""")
                .setParameter("t", tenantId).setParameter("ma", roleCodes).getResultList();
        if (rows.isEmpty()) return new ManHinh(List.of(), null);
        Set<String> an = null;
        Map<String, String> moDauTheoVaiTro = new java.util.HashMap<>();
        for (Object[] r : rows) {
            Set<String> cua = new java.util.LinkedHashSet<>();
            String s = (String) r[1];
            if (s != null && !s.isBlank()) {
                for (String x : s.split("\n")) if (!x.isBlank()) cua.add(x.trim());
            }
            if (an == null) an = cua;
            else an.retainAll(cua);
            if (r[2] != null && !((String) r[2]).isBlank()) moDauTheoVaiTro.put((String) r[0], ((String) r[2]).trim());
        }
        String moDau = null;
        for (Map.Entry<String, String> e : ROLE_MAP) {
            if (moDauTheoVaiTro.containsKey(e.getKey())) {
                moDau = moDauTheoVaiTro.get(e.getKey());
                break;
            }
        }
        if (moDau == null && !moDauTheoVaiTro.isEmpty()) moDau = moDauTheoVaiTro.values().iterator().next();
        return new ManHinh(List.copyOf(an), moDau);
    }

    /** Dữ liệu CLB đưa vào hồ sơ phiên, gồm cả tài khoản nhận để frontend dựng VietQR. */
    static TokenResponse.LocationSummary locationSummary(Branch branch) {
        TokenResponse.ReceivingAccount receivingAccount = branch.getBankBin() == null ? null
                : TokenResponse.ReceivingAccount.builder()
                        .bin(branch.getBankBin())
                        .soTaiKhoan(branch.getBankAccountNo())
                        .tenChuTaiKhoan(branch.getBankAccountName())
                        .build();
        return TokenResponse.LocationSummary.builder()
                .id(String.valueOf(branch.getId()))
                .name(branch.getName())
                .shortName(branch.getCode())
                .taiKhoanNhanTien(receivingAccount)
                .build();
    }

    /**
     * Đặt {@code crm.tenant_id} / {@code crm.user_id} cho transaction hiện tại.
     *
     * <p>Cùng việc {@code TenantContextAspect} làm, chỉ khác nguồn giá trị: ở đây lấy từ
     * principal được truyền vào chứ không từ SecurityContext. {@code set_config(..., true)} là
     * phạm vi LOCAL — tự xoá khi commit hoặc rollback, không rò sang request dùng lại kết nối
     * này sau đó.
     */
    private void datNgetCanh(Long tenantId, Long userId) {
        if (tenantId == null) {
            throw new IllegalStateException("Thiếu tenant trong principal khi dựng hồ sơ người dùng.");
        }
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :tid, true)")
                .setParameter("tid", String.valueOf(tenantId))
                .getSingleResult();
        em.createNativeQuery("SELECT set_config('crm.user_id', :uid, true)")
                .setParameter("uid", String.valueOf(userId))
                .getSingleResult();
    }

    /**
     * Bổ sung các trường FE vào {@code info} (đã có id/login/roles…).
     *
     * <h3>Tự đặt ngữ cảnh tenant</h3>
     *
     * Phương thức này chạy ở HAI thời điểm khác nhau:
     *
     * <ul>
     *   <li>trong {@code AuthService.login()} — lúc đó CHƯA có SecurityContext, vì người dùng
     *       vừa mới đăng nhập xong;</li>
     *   <li>trong {@code AuthController.me()} — lúc đó đã có.</li>
     * </ul>
     *
     * {@code TenantContextAspect} fail-closed khi không có principal, nên ở lối vào thứ nhất
     * nó ném {@code IllegalStateException} và mọi lần đăng nhập trả về 500. Vì vậy lớp này
     * được loại khỏi pointcut của aspect và tự đặt GUC từ chính principal được truyền vào.
     *
     * <p>Không phải là bỏ kiểm tra: {@code crm.tenant_id} và {@code crm.user_id} vẫn được đặt,
     * với đúng giá trị aspect sẽ dùng, nên RLS vẫn lọc như thường.
     */
    /** V87: personal screens a shared desk account does not show (they need an employee profile). */
    static final List<String> DESK_HIDDEN_SCREENS = List.of("/lead/cua-toi", "/lead/cua-toi/lam-viec", "/me");

    @Transactional(readOnly = true)
    public TokenResponse.UserInfo enrich(TokenResponse.UserInfo info, TenantUserPrincipal principal) {
        Long tenantId = principal.getActiveTenantId();
        datNgetCanh(tenantId, principal.getUserId());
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

        /* "Toàn hệ thống": vai trò cấp điều hành, HOẶC cờ "Làm việc ở mọi CLB" (V53 — của vai trò hoặc
           ngoại lệ của nhân viên, tính lúc đăng nhập: TenantUserPrincipal.moiClb). */
        boolean all = isAllLocations(principal.getRoles()) || principal.isMoiClb();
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

        info.setEmployeeId(user == null || user.getEmployee() == null
                ? null : String.valueOf(user.getEmployee().getId()));
        info.setFullName(fullName);
        info.setEmail(email);
        info.setRole(feRole(principal.getRoles()));
        info.setAllLocations(all);
        /* V54 — màn ẩn / màn mở đầu theo vai trò (lớp hiển thị). */
        ManHinh mh = manHinh(tenantId, principal.getRoles());
        info.setAnManHinh(mh.an());
        info.setManMoDau(mh.moDau());
        info.setLocations(branches.stream().map(UserProfileService::locationSummary).toList());
        Long desk = user == null ? null : user.getDeskBranchId();
        if (desk != null) {
            /* V87: the desk account is shared — no personal screens, and it shows as "Quầy <club>". */
            info.setDeskLocationId(String.valueOf(desk));
            branches.stream().filter(b -> desk.equals(b.getId())).findFirst()
                    .ifPresent(b -> info.setFullName("Quầy " + b.getName()));
            List<String> hidden = new java.util.ArrayList<>(mh.an() == null ? List.of() : mh.an());
            hidden.addAll(DESK_HIDDEN_SCREENS);
            info.setAnManHinh(hidden.stream().distinct().toList());
        }
        return info;
    }
}
