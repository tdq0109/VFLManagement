package vn.vfl.crm.service.ungdung;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.ungdung.UngDungViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.auth.AuthService;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Ai đang dùng Mini App và chạy dưới tài khoản ERP nào.
 *
 * <ul>
 *   <li><b>Hội viên</b> không có tài khoản ERP: thao tác chạy dưới TÀI KHOẢN HỆ THỐNG của ứng dụng
 *       ({@code app.ung-dung.tai-khoan}), còn "khách nào" lấy từ token. Tài khoản này không được có
 *       quyền override, nếu không hội viên sẽ vượt được hạn đổi lịch.</li>
 *   <li><b>HLV</b> chạy dưới chính tài khoản ERP gắn với nhân viên, đúng quyền của họ.</li>
 * </ul>
 * Chưa khai {@code app.ung-dung.tenant} và {@code tai-khoan} thì toàn bộ ứng dụng tắt.
 * Đăng nhập Zalo làm sau; hiện chỉ có đăng nhập thử, tắt khi không đặt {@code ma-dang-nhap-thu}.
 *
 * <p>Chạy trước khi có phiên nên nằm ngoài TenantContextAspect và tự đặt {@code crm.tenant_id}.
 */
@Service
public class UngDungDanhTinh {

    public static final String HOI_VIEN = "hoi-vien";
    public static final String HLV = "hlv";

    private static final int MA_TOI_THIEU = 24;
    private static final Duration HAN_TOKEN = Duration.ofHours(12);
    private static final Set<String> VAI_TRO_CAM = Set.of("ADMIN", "DIRECTOR", "MANAGER");

    /** {@code id}: customers.id (hội viên) hoặc employees.id (HLV). */
    public record NguoiDung(String vaiTro, long id) {}

    public record PhienUngDung(NguoiDung nguoiDung, TenantUserPrincipal principal) {}

    @PersistenceContext
    private EntityManager em;

    private final AuthService authService;
    private final SecretKey khoa;
    private final String tenantCode;
    private final String taiKhoan;
    private final String maThu;

    public UngDungDanhTinh(AuthService authService,
                           @Value("${app.jwt.secret}") String jwtSecret,
                           @Value("${app.ung-dung.tenant:}") String tenantCode,
                           @Value("${app.ung-dung.tai-khoan:}") String taiKhoan,
                           @Value("${app.ung-dung.ma-dang-nhap-thu:}") String maThu) {
        this.authService = authService;
        this.khoa = khoaRieng(jwtSecret);
        this.tenantCode = tenantCode.trim();
        this.taiKhoan = taiKhoan.trim();
        this.maThu = maThu.trim();
    }

    @Transactional(readOnly = true)
    public UngDungViews.Phien dangNhapThu(UngDungViews.DangNhapThu in) {
        if (maThu.length() < MA_TOI_THIEU || !daBat()) throw ProblemException.notFound("Không có chức năng này.");
        if (in == null || in.ma() == null || !MessageDigest.isEqual(
                maThu.getBytes(StandardCharsets.UTF_8), in.ma().getBytes(StandardCharsets.UTF_8))) {
            throw new ProblemException(401, "Mã đăng nhập thử không đúng.");
        }
        String so = chuanSo(in.soDienThoai());
        if (so == null) {
            throw ProblemException.field(400, "Số điện thoại không hợp lệ.", "soDienThoai", "Nhập số điện thoại.");
        }
        if (!HOI_VIEN.equals(in.vaiTro()) && !HLV.equals(in.vaiTro())) {
            throw ProblemException.field(400, "Vai trò không hợp lệ.", "vaiTro", "Chọn hoi-vien hoặc hlv.");
        }
        long tenant = datTenant();
        boolean hlv = HLV.equals(in.vaiTro());
        /* Số lưu trong DB có thể có khoảng trắng, dấu chấm hoặc đầu +84. */
        String sql = hlv
                ? "select e.id, e.full_name from employees e where e.tenant_id = :t and e.employment_status <> 'terminated'"
                        + " and regexp_replace(regexp_replace(coalesce(e.phone, ''), '\\D', '', 'g'), '^84', '0') = :so"
                : "select c.id, c.full_name from customers c where c.tenant_id = :t and c.archived_at is null"
                        + " and regexp_replace(regexp_replace(coalesce(c.phone, ''), '\\D', '', 'g'), '^84', '0') = :so";
        List<?> ds = em.createNativeQuery(sql).setParameter("t", tenant).setParameter("so", so).getResultList();
        if (ds.size() != 1) {
            throw new ProblemException(403, "Số điện thoại chưa gắn đúng một hồ sơ. Hãy liên hệ CLB.", null,
                    "CHUA_CO_TAI_KHOAN");
        }
        Object[] r = (Object[]) ds.getFirst();
        long id = ((Number) r[0]).longValue();
        if (hlv && taiKhoanNhanVien(tenant, id).isEmpty()) {
            throw new ProblemException(403, "Nhân viên chưa có tài khoản ERP đang hoạt động. Hãy liên hệ quản lý.",
                    null, "CHUA_CO_TAI_KHOAN");
        }
        Instant bayGio = Instant.now();
        String token = Jwts.builder()
                .subject(String.valueOf(id))
                .claim("vaiTro", in.vaiTro())
                .claim("tid", tenant)
                .issuedAt(Date.from(bayGio))
                .expiration(Date.from(bayGio.plus(HAN_TOKEN)))
                .signWith(khoa, Jwts.SIG.HS256)
                .compact();
        return new UngDungViews.Phien(token, HAN_TOKEN.toSeconds(), in.vaiTro(), (String) r[1]);
    }

    /** Token hỏng / hết hạn, hồ sơ đã lưu trữ, tài khoản bị khoá: rỗng (→ 401). */
    @Transactional(readOnly = true)
    public Optional<PhienUngDung> xacThuc(String token) {
        if (!daBat()) return Optional.empty();
        Claims c;
        try {
            c = Jwts.parser().verifyWith(khoa).build().parseSignedClaims(token).getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
        long id = Long.parseLong(c.getSubject());
        String vaiTro = c.get("vaiTro", String.class);
        long tenant = datTenant();
        if (!Long.valueOf(tenant).equals(c.get("tid", Long.class))) return Optional.empty();

        Optional<Long> user;
        if (HLV.equals(vaiTro)) {
            user = taiKhoanNhanVien(tenant, id);
        } else if (HOI_VIEN.equals(vaiTro) && !em.createNativeQuery(
                        "select 1 from customers where tenant_id = :t and id = :c and archived_at is null")
                .setParameter("t", tenant).setParameter("c", id).getResultList().isEmpty()) {
            user = motSo(em.createNativeQuery("select id from users where tenant_id = :t and login = :l and is_active")
                    .setParameter("t", tenant).setParameter("l", taiKhoan));
        } else {
            user = Optional.empty();
        }
        Optional<TenantUserPrincipal> p = user.flatMap(u -> authService.principalHeThong(tenant, u));
        if (HOI_VIEN.equals(vaiTro) && p.isPresent() && coQuyenOverride(p.get())) {
            throw new IllegalStateException("Tài khoản hệ thống của Mini App đang có quyền Quản lý / override. "
                    + "Gỡ quyền đó trước khi dùng.");
        }
        return p.map(principal -> new PhienUngDung(new NguoiDung(vaiTro, id), principal));
    }

    private static boolean coQuyenOverride(TenantUserPrincipal p) {
        return p.getRoles().stream().anyMatch(VAI_TRO_CAM::contains)
                || p.getPermissions().contains(MaQuyenSrs.PT_SESSION_OVERRIDE);
    }

    private boolean daBat() {
        return !tenantCode.isEmpty() && !taiKhoan.isEmpty();
    }

    private long datTenant() {
        long id = motSo(em.createNativeQuery("select id from tenants where upper(code) = upper(:c) and status = 'active'")
                .setParameter("c", tenantCode))
                .orElseThrow(() -> new IllegalStateException("app.ung-dung.tenant không khớp doanh nghiệp nào."));
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(id)).getSingleResult();
        return id;
    }

    private Optional<Long> taiKhoanNhanVien(long tenant, long employee) {
        return motSo(em.createNativeQuery("""
                        select u.id from users u join employees e on e.id = u.employee_id
                         where u.tenant_id = :t and u.employee_id = :e and u.is_active
                           and e.employment_status <> 'terminated'
                         order by u.id limit 1
                        """).setParameter("t", tenant).setParameter("e", employee));
    }

    private static Optional<Long> motSo(Query q) {
        return q.getResultList().stream().findFirst().map(o -> ((Number) o).longValue());
    }

    static String chuanSo(String so) {
        if (so == null) return null;
        String d = so.replaceAll("\\D", "");
        if (d.startsWith("84")) d = "0" + d.substring(2);
        return d.matches("0\\d{9}") ? d : null;
    }

    /** Khoá dẫn xuất từ app.jwt.secret nhưng khác khoá ký token CRM. */
    private static SecretKey khoaRieng(String jwtSecret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Decoders.BASE64.decode(jwtSecret), "HmacSHA256"));
            return Keys.hmacShaKeyFor(mac.doFinal("a-one-ung-dung".getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
