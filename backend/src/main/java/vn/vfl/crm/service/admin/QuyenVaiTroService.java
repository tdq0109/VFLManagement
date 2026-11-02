package vn.vfl.crm.service.admin;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.admin.QuyenVaiTroViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * "Vai trò & quyền" (SYS-03): quản trị xem và sửa vai trò nào giữ mã quyền nào.
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Cần {@code ROLE_PERMISSION_MANAGE} cấp công ty (V45; tách khỏi {@code ACCOUNT_ROLE_ASSIGN}: sửa
 *       quyền một vai trò là đổi quyền của mọi tài khoản giữ vai trò đó). Migration không cấp mã này
 *       (cấp bằng {@code tools/srs_vai_tro_quyen.sql}); trong lúc chưa cấp, vai trò ADMIN cấp công ty vẫn
 *       vào được — không thì không ai mở được màn để tự cấp.</li>
 *   <li>Lưu là THAY TOÀN BỘ tập quyền của vai trò; mã lạ bị từ chối ({@code UNKNOWN_PERMISSION}).</li>
 *   <li>Chống tự khoá: vai trò ADMIN luôn giữ {@code ROLE_PERMISSION_MANAGE}; người sửa không gỡ được
 *       mã đó khỏi vai trò cuối cùng của chính mình đang giữ nó ({@code SELF_LOCKOUT}).</li>
 *   <li>Có hiệu lực ngay với phép kiểm theo CLB ({@code PermissionEvaluator} đọc quyền từ DB mỗi lần);
 *       tập quyền phẳng trong token (menu, {@code hasAuthority}) đổi khi người dùng đăng nhập lại.</li>
 *   <li>Nhật ký ghi mã thêm / gỡ.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class QuyenVaiTroService {

    static final String QUYEN = "ROLE_PERMISSION_MANAGE";
    static final String VAI_TRO_QUAN_TRI = "ADMIN";

    /** Nhóm hiển thị theo tiền tố mã — chỉ để dễ tìm trên màn, không ảnh hưởng phép kiểm. */
    private static final Map<String, String> NHOM = new LinkedHashMap<>();

    static {
        NHOM.put("ACCOUNT_", "Tài khoản & phân quyền");
        NHOM.put("ROLE_", "Tài khoản & phân quyền");
        NHOM.put("USER_ROLE_", "Tài khoản & phân quyền");
        NHOM.put("AUDIT_", "Tài khoản & phân quyền");
        NHOM.put("LEAD_", "Lead & CRM");
        NHOM.put("CRM_", "Lead & CRM");
        NHOM.put("APPOINTMENT_", "Lead & CRM");
        NHOM.put("TRIAL_", "Lead & CRM");
        NHOM.put("VISIT_", "Lead & CRM");
        NHOM.put("CUSTOMER_", "Khách hàng");
        NHOM.put("MEMBER", "Hội viên & gói");
        NHOM.put("PACKAGE_", "Hội viên & gói");
        NHOM.put("CONTRACT_", "Hợp đồng & đơn");
        NHOM.put("ORDER_", "Hợp đồng & đơn");
        NHOM.put("SALES_", "Hợp đồng & đơn");
        NHOM.put("DISCOUNT_", "Giảm giá & khuyến mại");
        NHOM.put("PROMOTION_", "Giảm giá & khuyến mại");
        NHOM.put("VOUCHER_", "Giảm giá & khuyến mại");
        NHOM.put("PAYMENT_", "Tiền & ca thu ngân");
        NHOM.put("REFUND_", "Tiền & ca thu ngân");
        NHOM.put("DEBT_", "Tiền & ca thu ngân");
        NHOM.put("CREDIT_", "Tiền & ca thu ngân");
        NHOM.put("INSTALLMENT_", "Tiền & ca thu ngân");
        NHOM.put("RECEIPT_", "Tiền & ca thu ngân");
        NHOM.put("SHIFT_", "Tiền & ca thu ngân");
        NHOM.put("POS_", "Tiền & ca thu ngân");
        NHOM.put("FINANCE_", "Tiền & ca thu ngân");
        NHOM.put("RECONCILIATION_", "Tiền & ca thu ngân");
        NHOM.put("CHECKIN_", "Check-in");
        NHOM.put("ACCESS_", "Check-in");
        NHOM.put("BOOKING_", "Lịch PT & lớp");
        NHOM.put("PT_", "Lịch PT & lớp");
        NHOM.put("SCHEDULE_", "Lịch PT & lớp");
        NHOM.put("PRODUCT_", "Sản phẩm");
        NHOM.put("CATALOG_", "Sản phẩm");
        NHOM.put("PRICE_", "Sản phẩm");
        NHOM.put("EMPLOYEE_", "Nhân sự");
        NHOM.put("STAFF_", "Nhân sự");
        NHOM.put("HR_", "Nhân sự");
        NHOM.put("REPORT_", "Báo cáo");
        NHOM.put("DASHBOARD_", "Báo cáo");
        NHOM.put("BRANCH_", "CLB & cài đặt");
        NHOM.put("CLUB_", "CLB & cài đặt");
        NHOM.put("SETTINGS_", "CLB & cài đặt");
        NHOM.put("DATA_", "CLB & cài đặt");
        NHOM.put("PLATFORM_", "Nền tảng");
        NHOM.put("COMPANY_", "Nền tảng");
    }

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public QuyenVaiTroViews.BangQuyen xem() {
        long tenantId = kiemQuyen().getActiveTenantId();
        return bang(tenantId);
    }

    @Transactional
    public QuyenVaiTroViews.BangQuyen sua(Long vaiTroId, QuyenVaiTroViews.SuaQuyen in) {
        TenantUserPrincipal p = kiemQuyen();
        long tenantId = p.getActiveTenantId();

        List<?> vt = em.createNativeQuery("select code from app_roles where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", vaiTroId).getResultList();
        if (vt.isEmpty()) throw ProblemException.notFound("Không tìm thấy vai trò.");
        String maVaiTro = (String) vt.getFirst();

        Set<String> moi = new TreeSet<>();
        if (in != null && in.quyen() != null) {
            for (String m : in.quyen()) if (m != null && !m.isBlank()) moi.add(m.trim());
        }
        @SuppressWarnings("unchecked")
        List<Object[]> danhMuc = em.createNativeQuery("select code, id from permissions").getResultList();
        Map<String, Long> idTheoMa = new LinkedHashMap<>();
        for (Object[] r : danhMuc) idTheoMa.put((String) r[0], ((Number) r[1]).longValue());
        List<String> la = moi.stream().filter(m -> !idTheoMa.containsKey(m)).toList();
        if (!la.isEmpty()) {
            throw ProblemException.field(400, "Mã quyền không có trong danh mục: " + String.join(", ", la),
                    "quyen", "Mã quyền không hợp lệ.");
        }

        Set<String> cu = quyenCua(tenantId, vaiTroId);
        if (!moi.contains(QUYEN) && cu.contains(QUYEN)) {
            if (VAI_TRO_QUAN_TRI.equals(maVaiTro)) {
                throw new ProblemException(409, "Vai trò ADMIN phải giữ quyền sửa quyền của vai trò.",
                        null, "SELF_LOCKOUT");
            }
            if (p.getRoles() != null && p.getRoles().contains(maVaiTro) && !laQuanTriCongTy(p)
                    && !conVaiTroKhacGiuQuyen(tenantId, p, maVaiTro)) {
                throw new ProblemException(409, "Gỡ quyền này khỏi " + maVaiTro
                        + " sẽ khoá chính bạn khỏi màn Vai trò & quyền.", null, "SELF_LOCKOUT");
            }
        }

        Set<String> them = new TreeSet<>(moi);
        them.removeAll(cu);
        Set<String> bo = new TreeSet<>(cu);
        bo.removeAll(moi);
        if (them.isEmpty() && bo.isEmpty()) return bang(tenantId);

        if (!bo.isEmpty()) {
            em.createNativeQuery("""
                            delete from app_role_permissions x using permissions p
                             where x.permission_id = p.id and x.tenant_id = :t and x.role_id = :r
                               and p.code in (:ma)""")
                    .setParameter("t", tenantId).setParameter("r", vaiTroId).setParameter("ma", bo)
                    .executeUpdate();
        }
        for (String m : them) {
            em.createNativeQuery("""
                            insert into app_role_permissions (tenant_id, role_id, permission_id)
                            values (:t, :r, :p) on conflict do nothing""")
                    .setParameter("t", tenantId).setParameter("r", vaiTroId).setParameter("p", idTheoMa.get(m))
                    .executeUpdate();
        }
        auditService.log("AppRole", vaiTroId, "ROLE_PERMISSIONS_UPDATE", Map.of("vaiTro", maVaiTro),
                Map.of("them", List.copyOf(them), "bo", List.copyOf(bo)));
        return bang(tenantId);
    }

    /**
     * V53 — bật / tắt "Làm việc ở mọi CLB" của một vai trò. Người giữ vai trò này (ở CLB nào cũng vậy) được tính
     * là có vai trò tại mọi CLB đang hoạt động và chọn được "Tất cả CLB"; ngoại lệ của từng nhân viên (màn Nhân
     * viên) vẫn thắng. Có hiệu lực từ lần đăng nhập / làm mới phiên kế tiếp của từng người.
     */
    @Transactional
    public QuyenVaiTroViews.BangQuyen doiMoiClb(Long vaiTroId, QuyenVaiTroViews.DoiMoiClb in) {
        long tenantId = kiemQuyen().getActiveTenantId();
        if (in == null || in.moiClb() == null) {
            throw ProblemException.field(400, "Thiếu giá trị.", "moiClb", "Chọn bật hoặc tắt.");
        }
        @SuppressWarnings("unchecked")
        List<Object[]> vt = em.createNativeQuery(
                        "select code, all_branches from app_roles where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", vaiTroId).getResultList();
        if (vt.isEmpty()) throw ProblemException.notFound("Không tìm thấy vai trò.");
        String maVaiTro = (String) vt.getFirst()[0];
        boolean cu = Boolean.TRUE.equals(vt.getFirst()[1]);
        boolean moi = in.moiClb();
        if (cu != moi) {
            em.createNativeQuery("update app_roles set all_branches = :b, updated_at = now() where tenant_id = :t and id = :id")
                    .setParameter("b", moi).setParameter("t", tenantId).setParameter("id", vaiTroId).executeUpdate();
            auditService.log("AppRole", vaiTroId, "ROLE_ALL_BRANCHES_UPDATE",
                    Map.of("vaiTro", maVaiTro, "moiClb", cu), Map.of("vaiTro", maVaiTro, "moiClb", moi));
        }
        return bang(tenantId);
    }

    /** V54 — màn không được ẩn với vai trò quản trị: chính màn này (ẩn đi là tự khoá khỏi chỗ bật lại). */
    static final String MAN_VAI_TRO_QUYEN = "/vai-tro-quyen";
    private static final java.util.regex.Pattern DUONG_DAN = java.util.regex.Pattern.compile("^/[a-z0-9\\-/]{1,99}$");

    /**
     * V54 — đặt màn ẩn và màn mở đầu của một vai trò. Đường dẫn là href của mục menu (frontend giữ danh mục
     * màn); ở đây chỉ kiểm hình dạng. Lớp hiển thị — không đổi quyền. Có hiệu lực khi người dùng tải lại trang.
     */
    @Transactional
    public QuyenVaiTroViews.BangQuyen doiManHinh(Long vaiTroId, QuyenVaiTroViews.DoiManHinh in) {
        long tenantId = kiemQuyen().getActiveTenantId();
        @SuppressWarnings("unchecked")
        List<Object[]> vt = em.createNativeQuery("""
                        select code, array_to_string(hidden_screens, E'\\n'), home_screen
                          from app_roles where tenant_id = :t and id = :id""")
                .setParameter("t", tenantId).setParameter("id", vaiTroId).getResultList();
        if (vt.isEmpty()) throw ProblemException.notFound("Không tìm thấy vai trò.");
        String maVaiTro = (String) vt.getFirst()[0];

        Set<String> an = new TreeSet<>();
        if (in != null && in.anManHinh() != null) {
            for (String m : in.anManHinh()) {
                if (m == null || m.isBlank()) continue;
                String x = m.trim();
                if (!DUONG_DAN.matcher(x).matches()) {
                    throw ProblemException.field(400, "Đường dẫn màn không hợp lệ: " + x, "anManHinh", "Giá trị lạ.");
                }
                an.add(x);
            }
        }
        if (an.size() > 100) {
            throw ProblemException.field(400, "Quá nhiều màn.", "anManHinh", "Tối đa 100 màn.");
        }
        if (VAI_TRO_QUAN_TRI.equals(maVaiTro) && an.contains(MAN_VAI_TRO_QUYEN)) {
            throw new ProblemException(409, "Vai trò ADMIN phải giữ màn Vai trò & quyền.", null, "SELF_LOCKOUT");
        }
        String moDau = in == null || in.manMoDau() == null || in.manMoDau().isBlank() ? null : in.manMoDau().trim();
        if (moDau != null && !DUONG_DAN.matcher(moDau).matches()) {
            throw ProblemException.field(400, "Màn mở đầu không hợp lệ.", "manMoDau", "Giá trị lạ.");
        }
        if (moDau != null && an.contains(moDau)) {
            throw ProblemException.field(400, "Màn mở đầu đang bị ẩn.", "manMoDau", "Chọn một màn đang hiện.");
        }

        Set<String> cu = new TreeSet<>();
        String s = (String) vt.getFirst()[1];
        if (s != null) for (String x : s.split("\n")) if (!x.isBlank()) cu.add(x);
        String moDauCu = (String) vt.getFirst()[2];
        if (cu.equals(an) && java.util.Objects.equals(moDauCu, moDau)) return bang(tenantId);

        em.createNativeQuery("""
                        update app_roles set hidden_screens = cast(:an as text[]), home_screen = :md, updated_at = now()
                         where tenant_id = :t and id = :id""")
                .setParameter("an", "{" + String.join(",", an.stream().map(x -> "\"" + x + "\"").toList()) + "}")
                .setParameter("md", moDau)
                .setParameter("t", tenantId).setParameter("id", vaiTroId).executeUpdate();
        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("vaiTro", maVaiTro);
        truoc.put("anManHinh", List.copyOf(cu));
        truoc.put("manMoDau", moDauCu);
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("vaiTro", maVaiTro);
        sau.put("anManHinh", List.copyOf(an));
        sau.put("manMoDau", moDau);
        auditService.log("AppRole", vaiTroId, "ROLE_SCREENS_UPDATE", truoc, sau);
        return bang(tenantId);
    }

    /* ─────────────── nội bộ ─────────────── */

    private TenantUserPrincipal kiemQuyen() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        if (laQuanTriCongTy(p)) return p;
        permissionEvaluator.requirePermission(p, QUYEN, null);
        return p;
    }

    /** Vai trò ADMIN gán cấp công ty (không gắn CLB nào) — cùng luật phạm vi với PermissionEvaluator. */
    private static boolean laQuanTriCongTy(TenantUserPrincipal p) {
        if (p.getRoles() == null || !p.getRoles().contains(VAI_TRO_QUAN_TRI)) return false;
        return p.getBranchRoles() == null
                || p.getBranchRoles().values().stream().noneMatch(s -> s.contains(VAI_TRO_QUAN_TRI));
    }

    private boolean conVaiTroKhacGiuQuyen(long tenantId, TenantUserPrincipal p, String boQua) {
        return !em.createNativeQuery("""
                        select 1 from app_role_permissions x
                          join app_roles r on r.id = x.role_id join permissions q on q.id = x.permission_id
                         where x.tenant_id = :t and q.code = :q and r.code in (:roles) and r.code <> :bo limit 1""")
                .setParameter("t", tenantId).setParameter("q", QUYEN)
                .setParameter("roles", p.getRoles()).setParameter("bo", boQua)
                .getResultList().isEmpty();
    }

    private Set<String> quyenCua(long tenantId, long vaiTroId) {
        @SuppressWarnings("unchecked")
        List<String> ds = em.createNativeQuery("""
                        select p.code from app_role_permissions x join permissions p on p.id = x.permission_id
                         where x.tenant_id = :t and x.role_id = :r""")
                .setParameter("t", tenantId).setParameter("r", vaiTroId).getResultList();
        return new TreeSet<>(ds);
    }

    private QuyenVaiTroViews.BangQuyen bang(long tenantId) {
        @SuppressWarnings("unchecked")
        List<Object[]> vaiTro = em.createNativeQuery("""
                        select r.id, r.code, r.name, r.all_branches,
                               array_to_string(r.hidden_screens, E'\\n') as an_man_hinh, r.home_screen,
                               (select count(distinct u.user_id) from (
                                    select user_id from tenant_user_roles where tenant_id = r.tenant_id and role_id = r.id
                                    union select user_id from user_branch_roles where tenant_id = r.tenant_id and role_id = r.id
                               ) u) as so_tai_khoan
                          from app_roles r where r.tenant_id = :t order by r.code""")
                .setParameter("t", tenantId).getResultList();
        @SuppressWarnings("unchecked")
        List<Object[]> gan = em.createNativeQuery("""
                        select x.role_id, p.code from app_role_permissions x join permissions p on p.id = x.permission_id
                         where x.tenant_id = :t""")
                .setParameter("t", tenantId).getResultList();
        Map<Long, Set<String>> quyenTheoVaiTro = new LinkedHashMap<>();
        for (Object[] r : gan) {
            quyenTheoVaiTro.computeIfAbsent(((Number) r[0]).longValue(), k -> new TreeSet<>()).add((String) r[1]);
        }
        List<QuyenVaiTroViews.VaiTro> dsVaiTro = new ArrayList<>();
        for (Object[] r : vaiTro) {
            long id = ((Number) r[0]).longValue();
            dsVaiTro.add(new QuyenVaiTroViews.VaiTro(String.valueOf(id), (String) r[1], (String) r[2],
                    ((Number) r[6]).intValue(), List.copyOf(quyenTheoVaiTro.getOrDefault(id, Set.of())),
                    VAI_TRO_QUAN_TRI.equals(r[1]), Boolean.TRUE.equals(r[3]),
                    r[4] == null || ((String) r[4]).isBlank() ? List.of()
                            : java.util.Arrays.stream(((String) r[4]).split("\n")).filter(x -> !x.isBlank()).toList(),
                    (String) r[5]));
        }
        @SuppressWarnings("unchecked")
        List<Object[]> danhMuc = em.createNativeQuery("select code, description from permissions order by code")
                .getResultList();
        List<QuyenVaiTroViews.Quyen> dsQuyen = new ArrayList<>();
        Set<String> nhom = new LinkedHashSet<>(NHOM.values());
        for (Object[] r : danhMuc) {
            dsQuyen.add(new QuyenVaiTroViews.Quyen((String) r[0], (String) r[1], nhomCua((String) r[0])));
        }
        nhom.add("Khác");
        return new QuyenVaiTroViews.BangQuyen(dsVaiTro, dsQuyen, List.copyOf(nhom));
    }

    static String nhomCua(String ma) {
        for (Map.Entry<String, String> e : NHOM.entrySet()) {
            if (ma.startsWith(e.getKey())) return e.getValue();
        }
        return "Khác";
    }
}
