package vn.vfl.crm.service.quantri;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.quantri.TenantAdminViews.*;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;

import java.sql.Timestamp;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Quản trị doanh nghiệp (tenant) — chỉ dành cho quản trị nền tảng: tài khoản có
 * {@code users.is_platform_admin} đang đăng nhập ở tenant nền tảng
 * ({@code tenants.is_platform}).
 *
 * <p>Tạo doanh nghiệp mới = một lệnh {@code fn_khoi_tao_tenant} trong DB: sao chép
 * vai trò + quyền, danh mục nền (nguồn lead, loại dịch vụ, chức danh, kết quả tập
 * thử), tuỳ chọn cài đặt và sản phẩm đang bán từ tenant nền tảng; tạo CLB và tài
 * khoản quản trị đầu tiên. Dữ liệu nghiệp vụ (khách, lead, đơn…) KHÔNG sao chép —
 * doanh nghiệp mới bắt đầu trống, tách hẳn dữ liệu dev.
 *
 * <p>Xoá dữ liệu / xoá doanh nghiệp đi qua {@code fn_xoa_du_lieu_tenant}; DB tự
 * chặn tenant nền tảng, ở đây chặn thêm và bắt gõ lại mã để xác nhận.
 */
@Service
public class TenantAdminService {

    private static final Pattern MA_TENANT = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,29}$");
    private static final Pattern MA_CLB = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{0,29}$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern TIEN_TE = Pattern.compile("^[A-Z]{3}$");
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAT_KHAU_TOI_THIEU = 8;
    private static final int TOI_DA_CLB = 20;

    @PersistenceContext
    private EntityManager em;

    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final ObjectMapper objectMapper;

    public TenantAdminService(PasswordEncoder passwordEncoder, AuditService audit, ObjectMapper objectMapper) {
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    /* ═════════════════════════ đọc ═════════════════════════ */

    /** Điều kiện SQL của từng bộ lọc nhanh — cùng luật với {@code tinhTrang} của màn (types.ts). */
    private static final Map<String, String> LOC_TENANT = Map.of(
            "tat-ca", "true",
            "dung-thu", "t.is_trial",
            "hoat-dong", "(t.status <> 'suspended' and not (t.is_trial and t.trial_ends_at < now()))",
            "dung", "(t.status = 'suspended' or (t.is_trial and t.trial_ends_at < now()))");

    /** Một trang doanh nghiệp: nền tảng trước, rồi mới tạo trước (ổn định theo id). {@code q}: tên hoặc mã. */
    @Transactional(readOnly = true)
    public DanhSachTenant danhSach(String q, String loc, Integer page, Integer pageSize) {
        kiemQuyen();
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        String l = loc == null || loc.isBlank() ? "tat-ca" : loc.trim();
        String dkLoc = LOC_TENANT.get(l);
        if (dkLoc == null) throw ProblemException.field(400, "Bộ lọc không hợp lệ.", "loc",
                "Chọn tat-ca, dung-thu, hoat-dong hoặc dung.");
        String tim = trim(q);
        String dk = " where " + dkLoc + " and (:q = '' or vfl_fold(t.name) like vfl_fold(:tim) or t.code ilike :tim)";
        long total = ((Number) em.createNativeQuery("select count(*) from tenants t" + dk)
                .setParameter("q", tim == null ? "" : tim).setParameter("tim", "%" + (tim == null ? "" : tim) + "%")
                .getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SQL_TENANT + dk
                        + " order by t.is_platform desc, t.created_at desc, t.id desc limit :lim offset :off")
                .setParameter("q", tim == null ? "" : tim).setParameter("tim", "%" + (tim == null ? "" : tim) + "%")
                .setParameter("lim", co).setParameter("off", Paged.boQua(trang, co))
                .getResultList();
        List<TenantTomTat> items = rows.stream().map(r -> new TenantTomTat(
                str(r[0]), (String) r[1], (String) r[2], (String) r[3], bool(r[4]), bool(r[5]),
                iso(r[6]), hetHan(r), iso(r[7]), iso(r[8]), soLieu(r))).toList();
        Object[] d = (Object[]) em.createNativeQuery("select count(*), count(*) filter (where "
                        + LOC_TENANT.get("dung-thu") + "), count(*) filter (where " + LOC_TENANT.get("hoat-dong")
                        + "), count(*) filter (where " + LOC_TENANT.get("dung") + ") from tenants t")
                .getSingleResult();
        Map<String, Long> dem = new java.util.LinkedHashMap<>();
        dem.put("tat-ca", ((Number) d[0]).longValue());
        dem.put("dung-thu", ((Number) d[1]).longValue());
        dem.put("hoat-dong", ((Number) d[2]).longValue());
        dem.put("dung", ((Number) d[3]).longValue());
        return new DanhSachTenant(items, trang, co, total, Paged.soTrang(total, co), dem);
    }

    @Transactional(readOnly = true)
    public TenantChiTiet chiTiet(String id) {
        kiemQuyen();
        return docChiTiet(parseId(id));
    }

    /* ═════════════════════════ ghi ═════════════════════════ */

    @Transactional
    public TenantChiTiet tao(TaoTenant in) {
        kiemQuyen();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin doanh nghiệp.");
        ProblemException.Errors loi = new ProblemException.Errors();

        String ma = in.ma() == null ? "" : in.ma().trim().toUpperCase();
        if (!MA_TENANT.matcher(ma).matches()) {
            loi.add("ma", "Mã 2–30 ký tự, chỉ chữ in hoa, số, gạch ngang hoặc gạch dưới.");
        } else if (dem("select count(*) from tenants where upper(code) = :m", Map.of("m", ma)) > 0) {
            loi.add("ma", "Mã này đã có doanh nghiệp dùng.");
        }
        String ten = trim(in.ten());
        if (ten == null || ten.length() < 2 || ten.length() > 200) loi.add("ten", "Nhập tên doanh nghiệp (2–200 ký tự).");

        String muiGio = trim(in.muiGio()) == null ? VN.getId() : trim(in.muiGio());
        try {
            ZoneId.of(muiGio);
        } catch (DateTimeException e) {
            loi.add("muiGio", "Múi giờ không hợp lệ.");
        }
        String tienTe = trim(in.tienTe()) == null ? "VND" : trim(in.tienTe()).toUpperCase();
        if (!TIEN_TE.matcher(tienTe).matches()) loi.add("tienTe", "Tiền tệ là mã 3 chữ cái (VD: VND).");

        boolean dungThu = in.dungThu() == null || in.dungThu();
        int soNgay = in.soNgayDungThu() == null ? 30 : in.soNgayDungThu();
        if (dungThu && (soNgay < 1 || soNgay > 365)) loi.add("soNgayDungThu", "Thời hạn dùng thử từ 1 đến 365 ngày.");
        String ghiChu = trim(in.ghiChu());
        if (ghiChu != null && ghiChu.length() > 1000) loi.add("ghiChu", "Ghi chú tối đa 1000 ký tự.");

        List<Map<String, String>> clb = new ArrayList<>();
        List<ClbInput> dsClb = in.clb() == null ? List.of() : in.clb();
        if (dsClb.isEmpty()) loi.add("clb", "Cần ít nhất một CLB.");
        if (dsClb.size() > TOI_DA_CLB) loi.add("clb", "Tối đa " + TOI_DA_CLB + " CLB khi tạo.");
        Set<String> maDaCo = new HashSet<>();
        for (int i = 0; i < dsClb.size(); i++) {
            ClbInput c = dsClb.get(i);
            String maClb = c == null || c.ma() == null ? "" : c.ma().trim().toUpperCase();
            String tenClb = c == null ? null : trim(c.ten());
            if (!MA_CLB.matcher(maClb).matches()) loi.add("clb." + i + ".ma", "Mã CLB tối đa 30 ký tự, chữ in hoa / số / - / _.");
            else if (!maDaCo.add(maClb)) loi.add("clb." + i + ".ma", "Trùng mã CLB khác trong danh sách.");
            if (tenClb == null || tenClb.length() > 150) loi.add("clb." + i + ".ten", "Nhập tên CLB (tối đa 150 ký tự).");
            String dt = c == null ? null : trim(c.dienThoai());
            if (dt != null && dt.length() > 30) loi.add("clb." + i + ".dienThoai", "Số điện thoại tối đa 30 ký tự.");
            Map<String, String> m = new LinkedHashMap<>();
            m.put("code", maClb);
            m.put("name", tenClb);
            m.put("address", c == null ? null : trim(c.diaChi()));
            m.put("phone", dt);
            clb.add(m);
        }

        QuanTriInput qt = in.quanTri();
        String hoTen = qt == null ? null : trim(qt.hoTen());
        String email = qt == null || qt.email() == null ? "" : qt.email().trim().toLowerCase();
        String matKhau = qt == null ? null : qt.matKhau();
        if (hoTen == null || hoTen.length() > 150) loi.add("quanTri.hoTen", "Nhập họ tên người quản trị (tối đa 150 ký tự).");
        if (!EMAIL.matcher(email).matches() || email.length() > 254) loi.add("quanTri.email", "Email không hợp lệ.");
        String dienThoai = qt == null ? null : trim(qt.dienThoai());
        if (dienThoai != null && dienThoai.length() > 30) loi.add("quanTri.dienThoai", "Số điện thoại tối đa 30 ký tự.");
        kiemMatKhau(matKhau, "quanTri.matKhau", loi);
        loi.throwIfAny("Thông tin doanh nghiệp chưa hợp lệ.");

        Map<String, String> admin = new LinkedHashMap<>();
        admin.put("fullName", hoTen);
        admin.put("email", email);
        admin.put("phone", dienThoai);
        admin.put("passwordHash", passwordEncoder.encode(matKhau));

        SaoChepInput sc = in.saoChep();
        Map<String, Boolean> tuyChon = Map.of(
                "cauHinh", sc == null || sc.caiDat() == null || sc.caiDat(),
                "sanPham", sc == null || sc.sanPham() == null || sc.sanPham());

        String hetDungThu = dungThu
                ? LocalDate.now(VN).plusDays(soNgay).atTime(23, 59, 59).atZone(VN).toOffsetDateTime().toString()
                : "";

        Number id = (Number) em.createNativeQuery("""
                        select fn_khoi_tao_tenant(:mau, :ma, :ten, :muiGio, :tienTe, :dungThu,
                               cast(nullif(:het, '') as timestamptz), nullif(:ghiChu, ''),
                               cast(:clb as jsonb), cast(:admin as jsonb), cast(:tuyChon as jsonb), :nguoiTao)""")
                .setParameter("mau", TenantContext.getCurrentTenantId())
                .setParameter("ma", ma)
                .setParameter("ten", ten)
                .setParameter("muiGio", muiGio)
                .setParameter("tienTe", tienTe)
                .setParameter("dungThu", dungThu)
                .setParameter("het", hetDungThu)
                .setParameter("ghiChu", ghiChu == null ? "" : ghiChu)
                .setParameter("clb", json(clb))
                .setParameter("admin", json(admin))
                .setParameter("tuyChon", json(tuyChon))
                .setParameter("nguoiTao", TenantContext.getCurrentUserId())
                .getSingleResult();

        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("ma", ma);
        sau.put("ten", ten);
        sau.put("dungThu", dungThu);
        sau.put("soClb", clb.size());
        sau.put("quanTri", email);
        sau.put("saoChep", tuyChon);
        audit.log("TENANT", id.longValue(), "CREATE", null, sau);
        return docChiTiet(id.longValue());
    }

    @Transactional
    public TenantChiTiet sua(String id, SuaTenant in) {
        kiemQuyen();
        long tid = parseId(id);
        Object[] t = dongTenant(tid);
        boolean nenTang = bool(t[4]);
        ProblemException.Errors loi = new ProblemException.Errors();
        String ten = trim(in.ten());
        if (ten == null || ten.length() < 2 || ten.length() > 200) loi.add("ten", "Nhập tên doanh nghiệp (2–200 ký tự).");
        String ghiChu = trim(in.ghiChu());
        if (ghiChu != null && ghiChu.length() > 1000) loi.add("ghiChu", "Ghi chú tối đa 1000 ký tự.");
        boolean dungThu = Boolean.TRUE.equals(in.dungThu());
        if (dungThu && nenTang) loi.add("dungThu", "Doanh nghiệp nền tảng không thể là bản dùng thử.");
        String het = "";
        if (dungThu) {
            LocalDate ngay = null;
            try {
                ngay = in.dungThuDen() == null ? null : LocalDate.parse(in.dungThuDen().trim());
            } catch (DateTimeParseException e) {
                // báo lỗi bên dưới
            }
            if (ngay == null) loi.add("dungThuDen", "Chọn ngày hết hạn dùng thử.");
            else het = ngay.atTime(23, 59, 59).atZone(VN).toOffsetDateTime().toString();
        }
        loi.throwIfAny("Thông tin doanh nghiệp chưa hợp lệ.");

        em.createNativeQuery("""
                        update tenants set name = :ten, note = nullif(:ghiChu, ''), is_trial = :dungThu,
                               trial_ends_at = cast(nullif(:het, '') as timestamptz), updated_at = now()
                         where id = :id""")
                .setParameter("ten", ten)
                .setParameter("ghiChu", ghiChu == null ? "" : ghiChu)
                .setParameter("dungThu", dungThu)
                .setParameter("het", het)
                .setParameter("id", tid)
                .executeUpdate();
        audit.log("TENANT", tid, "UPDATE",
                Map.of("ten", String.valueOf(t[2]), "dungThu", bool(t[5]), "dungThuDen", String.valueOf(iso(t[6]))),
                Map.of("ten", ten, "dungThu", dungThu, "dungThuDen", het));
        return docChiTiet(tid);
    }

    @Transactional
    public TenantChiTiet doiTrangThai(String id, DoiTrangThai in) {
        kiemQuyen();
        long tid = parseId(id);
        Object[] t = dongTenant(tid);
        String moi = in == null ? null : in.trangThai();
        if (!"active".equals(moi) && !"suspended".equals(moi)) {
            throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai", "Chỉ nhận active hoặc suspended.");
        }
        if (bool(t[4]) && "suspended".equals(moi)) {
            throw ProblemException.badRequest("Không thể tạm ngưng doanh nghiệp nền tảng.");
        }
        em.createNativeQuery("update tenants set status = :s, updated_at = now() where id = :id")
                .setParameter("s", moi).setParameter("id", tid).executeUpdate();
        audit.log("TENANT", tid, "suspended".equals(moi) ? "SUSPEND" : "ACTIVATE",
                Map.of("trangThai", String.valueOf(t[3])), Map.of("trangThai", moi));
        return docChiTiet(tid);
    }

    @Transactional
    public void datLaiMatKhau(String id, DatLaiMatKhau in) {
        kiemQuyen();
        long tid = parseId(id);
        dongTenant(tid);
        ProblemException.Errors loi = new ProblemException.Errors();
        Long uid = null;
        try {
            uid = in == null || in.taiKhoanId() == null ? null : Long.valueOf(in.taiKhoanId().trim());
        } catch (NumberFormatException e) {
            // báo lỗi bên dưới
        }
        if (uid == null) loi.add("taiKhoanId", "Chọn tài khoản.");
        kiemMatKhau(in == null ? null : in.matKhau(), "matKhau", loi);
        loi.throwIfAny("Chưa đặt lại được mật khẩu.");
        int n = em.createNativeQuery("""
                        update users set password_hash = :h, is_active = true, updated_at = now()
                         where id = :u and tenant_id = :t""")
                .setParameter("h", passwordEncoder.encode(in.matKhau()))
                .setParameter("u", uid)
                .setParameter("t", tid)
                .executeUpdate();
        if (n == 0) throw ProblemException.notFound("Không tìm thấy tài khoản trong doanh nghiệp này.");
        audit.log("TENANT", tid, "RESET_PASSWORD", null, Map.of("taiKhoanId", uid));
    }

    /** Xoá dữ liệu nghiệp vụ, giữ CLB / nhân sự / tài khoản / danh mục / sản phẩm / cài đặt. */
    @Transactional
    public KetQuaXoa xoaDuLieu(String id, XacNhanXoa in) {
        kiemQuyen();
        long tid = parseId(id);
        Object[] t = dongTenant(tid);
        if (bool(t[4])) throw ProblemException.badRequest("Không được xoá dữ liệu của doanh nghiệp nền tảng.");
        kiemXacNhan(t, in);
        KetQuaXoa kq = xoa(tid, true);
        audit.log("TENANT", tid, "PURGE_DATA", null, Map.of("tongDong", kq.tongDong()));
        return kq;
    }

    /** Xoá hẳn doanh nghiệp — chỉ bản dùng thử. */
    @Transactional
    public KetQuaXoa xoaTenant(String id, XacNhanXoa in) {
        kiemQuyen();
        long tid = parseId(id);
        Object[] t = dongTenant(tid);
        if (bool(t[4])) throw ProblemException.badRequest("Không được xoá doanh nghiệp nền tảng.");
        if (!bool(t[5])) {
            throw ProblemException.badRequest("Chỉ xoá được doanh nghiệp dùng thử. Doanh nghiệp chính thức hãy tạm ngưng.");
        }
        kiemXacNhan(t, in);
        KetQuaXoa kq = xoa(tid, false);
        audit.log("TENANT", tid, "DELETE", Map.of("ma", String.valueOf(t[1]), "ten", String.valueOf(t[2])),
                Map.of("tongDong", kq.tongDong()));
        return kq;
    }

    /* ═════════════════════════ nội bộ ═════════════════════════ */

    private static final String SQL_TENANT = """
            select t.id, t.code, t.name, t.status, t.is_platform, t.is_trial, t.trial_ends_at, t.created_at,
                   (select max(u.last_login_at) from users u where u.tenant_id = t.id),
                   (select count(*) from branches b where b.tenant_id = t.id and b.is_active),
                   (select count(*) from users u where u.tenant_id = t.id and u.is_active),
                   (select count(*) from employees e where e.tenant_id = t.id),
                   (select count(*) from customers c where c.tenant_id = t.id),
                   (select count(*) from leads l where l.tenant_id = t.id),
                   (select count(*) from orders o where o.tenant_id = t.id),
                   (select count(*) from products p where p.tenant_id = t.id and p.is_active),
                   t.timezone, t.currency, t.note
              from tenants t""";

    /** Chỉ quản trị nền tảng, đang đăng nhập ở tenant nền tảng. */
    private void kiemQuyen() {
        Object ok = em.createNativeQuery("""
                        select (u.is_platform_admin and u.is_active and t.is_platform)
                          from users u join tenants t on t.id = u.tenant_id
                         where u.id = :u and u.tenant_id = :t""")
                .setParameter("u", TenantContext.getCurrentUserId())
                .setParameter("t", TenantContext.getCurrentTenantId())
                .getResultStream().findFirst().orElse(Boolean.FALSE);
        if (!bool(ok)) throw new ProblemException(403, "Chỉ quản trị nền tảng mới dùng được chức năng này.");
    }

    private Object[] dongTenant(long id) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SQL_TENANT + " where t.id = :id")
                .setParameter("id", id).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy doanh nghiệp.");
        return rows.getFirst();
    }

    private TenantChiTiet docChiTiet(long id) {
        Object[] r = dongTenant(id);
        @SuppressWarnings("unchecked")
        List<Object[]> clb = em.createNativeQuery("""
                        select id, code, name, address, phone, is_active from branches
                         where tenant_id = :t order by id""")
                .setParameter("t", id).getResultList();
        @SuppressWarnings("unchecked")
        List<Object[]> qt = em.createNativeQuery("""
                        select u.id, u.login, e.full_name, u.is_active, u.last_login_at
                          from users u left join employees e on e.id = u.employee_id
                         where u.tenant_id = :t
                           and exists (select 1 from tenant_user_roles r join app_roles a on a.id = r.role_id
                                        where r.user_id = u.id and r.tenant_id = :t and a.code = 'ADMIN')
                         order by u.id""")
                .setParameter("t", id).getResultList();
        return new TenantChiTiet(
                str(r[0]), (String) r[1], (String) r[2], (String) r[3], bool(r[4]), bool(r[5]), iso(r[6]),
                hetHan(r), (String) r[16], (String) r[17], (String) r[18], iso(r[7]), iso(r[8]), soLieu(r),
                clb.stream().map(c -> new Clb(str(c[0]), (String) c[1], (String) c[2], (String) c[3],
                        (String) c[4], bool(c[5]))).toList(),
                qt.stream().map(u -> new TaiKhoanQuanTri(str(u[0]), (String) u[1], (String) u[2], bool(u[3]),
                        iso(u[4]))).toList());
    }

    private KetQuaXoa xoa(long tid, boolean giuCauHinh) {
        Object raw = em.createNativeQuery("select cast(fn_xoa_du_lieu_tenant(:t, :giu) as text)")
                .setParameter("t", tid).setParameter("giu", giuCauHinh)
                .getSingleResult();
        Map<String, Long> theoBang;
        try {
            theoBang = objectMapper.readValue(String.valueOf(raw), new TypeReference<Map<String, Long>>() {});
        } catch (JsonProcessingException e) {
            theoBang = Map.of();
        }
        long tong = theoBang.values().stream().mapToLong(Long::longValue).sum();
        return new KetQuaXoa(tong, theoBang);
    }

    private static void kiemXacNhan(Object[] t, XacNhanXoa in) {
        String go = in == null || in.ma() == null ? "" : in.ma().trim();
        if (!go.equalsIgnoreCase(String.valueOf(t[1]))) {
            throw ProblemException.field(400, "Mã xác nhận không khớp.", "ma", "Gõ đúng mã doanh nghiệp " + t[1] + ".");
        }
    }

    private static void kiemMatKhau(String matKhau, String field, ProblemException.Errors loi) {
        if (matKhau == null || matKhau.length() < MAT_KHAU_TOI_THIEU) {
            loi.add(field, "Mật khẩu tối thiểu " + MAT_KHAU_TOI_THIEU + " ký tự.");
        } else if (matKhau.length() > 72) {
            loi.add(field, "Mật khẩu tối đa 72 ký tự.");
        } else if (matKhau.chars().noneMatch(Character::isLetter) || matKhau.chars().noneMatch(Character::isDigit)) {
            loi.add(field, "Mật khẩu cần có cả chữ và số.");
        }
    }

    private long dem(String sql, Map<String, Object> thamSo) {
        var q = em.createNativeQuery(sql);
        thamSo.forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    private String json(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static SoLieu soLieu(Object[] r) {
        return new SoLieu(num(r[9]), num(r[10]), num(r[11]), num(r[12]), num(r[13]), num(r[14]), num(r[15]));
    }

    /** Dùng thử và đã quá ngày hết hạn. */
    private static boolean hetHan(Object[] r) {
        Instant het = instant(r[6]);
        return bool(r[5]) && het != null && het.isBefore(Instant.now());
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id.trim());
        } catch (RuntimeException e) {
            throw ProblemException.notFound("Không tìm thấy doanh nghiệp.");
        }
    }

    private static String trim(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b && b;
    }

    private static Instant instant(Object o) {
        if (o == null) return null;
        if (o instanceof Instant i) return i;
        if (o instanceof OffsetDateTime odt) return odt.toInstant();
        if (o instanceof ZonedDateTime zdt) return zdt.toInstant();
        if (o instanceof Timestamp ts) return ts.toInstant();
        try {
            return OffsetDateTime.parse(String.valueOf(o)).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String iso(Object o) {
        Instant i = instant(o);
        return i == null ? null : i.toString();
    }
}
