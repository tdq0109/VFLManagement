package vn.vfl.crm.service.admin;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.hibernate.query.TypedParameterValue;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.admin.ClbViews;
import vn.vfl.crm.dto.nhanvien.XepCaViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Quản lý CLB (SRS SYS-02 "Danh mục CLB", màn hình số 2): danh mục CLB (mã, tên, địa chỉ, điện
 * thoại, múi giờ, bật / tắt), tài khoản nhận chuyển khoản theo CLB (VietQR, cột V28
 * {@code branches.bank_*}), giờ hoạt động (đọc ở đây, lưu qua Xếp ca), gói / dịch vụ đang bán
 * được ở CLB ({@code plan_branch_access}, sửa ở màn Sản phẩm) và phạm vi truy cập (tài khoản có
 * vai trò ở CLB, sửa ở màn Tài khoản).
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Mã CLB duy nhất trong doanh nghiệp ({@code ix_v2_002}), viết hoa, không đổi sau khi tạo
 *       (mã dùng trong số hợp đồng, đồng bộ Google Sheets).</li>
 *   <li>Tắt CLB: không được khi còn ca làm / buổi tập sắp tới ở CLB, hoặc là CLB đang hoạt động
 *       cuối cùng. CLB tắt không nhận giao dịch mới (các màn chỉ liệt kê CLB đang hoạt động).</li>
 *   <li>Tài khoản nhận: đủ cả BIN 6 số + số tài khoản + tên chủ tài khoản, hoặc bỏ trống cả ba
 *       ({@code ck_branches_bank_account}).</li>
 *   <li>Lỗi CLB không tồn tại: 404 {@code INVALID_CLUB}.</li>
 * </ul>
 *
 * <h2>Quyền</h2>
 * Quản trị viên (vai trò ADMIN) hoặc quyền {@code CLUB_MANAGE} (SRS v1.0; ai giữ mã cũ
 * {@code BRANCH_MANAGE} vẫn được tính — xem MaQuyenSrs) — đúng tác nhân SYS-02.
 */
@Service
public class ClbService {

    static final String QUYEN = "hasRole('ADMIN') or hasAuthority('CLUB_MANAGE')";

    @PersistenceContext
    private EntityManager em;

    private final AuditService audit;

    public ClbService(AuditService audit) {
        this.audit = audit;
    }

    private static long tenant() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return p.getActiveTenantId();
    }

    private static ProblemException clbSai() {
        return new ProblemException(404, "Không tìm thấy CLB.", null, "INVALID_CLUB");
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    private static final String SQL_DONG = """
            select b.id, b.code, b.name, b.address, b.phone, b.timezone, b.is_active,
                   (select count(*) from employees e
                     where e.tenant_id = b.tenant_id and e.employment_status <> 'terminated'
                       and (e.home_branch_id = b.id
                            or exists (select 1 from employee_job_roles x where x.employee_id = e.id and x.branch_id = b.id
                                          and (x.valid_to is null or x.valid_to >= current_date)))) as so_nv,
                   (select count(distinct u.user_id) from user_branch_roles u where u.tenant_id = b.tenant_id and u.branch_id = b.id) as so_tk,
                   (select count(*) from branch_operating_hours h where h.tenant_id = b.tenant_id and h.branch_id = b.id) as so_gio,
                   (select count(*) from plan_branch_access a join product_versions v on v.id = a.product_version_id
                      join products p on p.id = v.product_id
                     where a.tenant_id = b.tenant_id and a.branch_id = b.id and p.is_active
                       and v.valid_from <= now() and (v.valid_to is null or v.valid_to > now())) as so_goi,
                   b.bank_bin is not null as co_tk_nhan, b.latitude, b.longitude, b.punch_radius_m
              from branches b
             where b.tenant_id = :t
            """;

    private static ClbViews.Dong dong(Object[] r) {
        return new ClbViews.Dong(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                (String) r[5], Boolean.TRUE.equals(r[6]), num(r[7]), num(r[8]), num(r[9]), num(r[10]), Boolean.TRUE.equals(r[11]),
                r[12] == null ? null : ((Number) r[12]).doubleValue(), r[13] == null ? null : ((Number) r[13]).doubleValue(),
                num(r[14]));
    }

    @Transactional(readOnly = true)
    @PreAuthorize(QUYEN)
    public List<ClbViews.Dong> danhSach() {
        List<ClbViews.Dong> out = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_DONG + " order by b.is_active desc, b.id")
                .setParameter("t", tenant()).getResultList()) {
            out.add(dong((Object[]) row));
        }
        return out;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(QUYEN)
    public ClbViews.ChiTiet chiTiet(String id) {
        long t = tenant();
        long b = idClb(id);
        Object row = em.createNativeQuery(SQL_DONG + " and b.id = :b").setParameter("t", t).setParameter("b", b)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (row == null) throw clbSai();
        Object[] nh = (Object[]) em.createNativeQuery(
                        "select bank_bin, bank_account_no, bank_account_name from branches where tenant_id = :t and id = :b")
                .setParameter("t", t).setParameter("b", b).getSingleResult();

        List<XepCaViews.GioMoCua> gio = new ArrayList<>();
        for (Object o : em.createNativeQuery("""
                        select day_of_week, is_closed, cast(opens_at as varchar), cast(closes_at as varchar), closes_next_day
                          from branch_operating_hours where tenant_id = :t and branch_id = :b order by day_of_week
                        """)
                .setParameter("t", t).setParameter("b", b).getResultList()) {
            Object[] r = (Object[]) o;
            gio.add(new XepCaViews.GioMoCua(((Number) r[0]).intValue(), Boolean.TRUE.equals(r[1]),
                    hhmm((String) r[2]), hhmm((String) r[3]), Boolean.TRUE.equals(r[4])));
        }

        List<ClbViews.GoiKhaDung> goi = new ArrayList<>();
        for (Object o : em.createNativeQuery("""
                        select v.id, p.code, p.name, p.product_type, v.version_no,
                               p.is_active and v.valid_from <= now() and (v.valid_to is null or v.valid_to > now()) as dang_ban
                          from plan_branch_access a
                          join product_versions v on v.id = a.product_version_id
                          join products p on p.id = v.product_id
                         where a.tenant_id = :t and a.branch_id = :b
                         order by dang_ban desc, p.name, v.version_no desc
                         limit 200
                        """)
                .setParameter("t", t).setParameter("b", b).getResultList()) {
            Object[] r = (Object[]) o;
            goi.add(new ClbViews.GoiKhaDung(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], (String) r[3],
                    num(r[4]), Boolean.TRUE.equals(r[5])));
        }

        List<ClbViews.TaiKhoan> tk = new ArrayList<>();
        for (Object o : em.createNativeQuery("""
                        select u.id, u.login, string_agg(distinct r.code, ', ' order by r.code), u.is_active
                          from user_branch_roles ubr
                          join users u on u.id = ubr.user_id
                          join app_roles r on r.id = ubr.role_id
                         where ubr.tenant_id = :t and ubr.branch_id = :b
                         group by u.id, u.login, u.is_active
                         order by u.login
                         limit 200
                        """)
                .setParameter("t", t).setParameter("b", b).getResultList()) {
            Object[] r = (Object[]) o;
            tk.add(new ClbViews.TaiKhoan(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], Boolean.TRUE.equals(r[3])));
        }
        ClbViews.NganHang nganHang = nh[0] == null ? null
                : new ClbViews.NganHang((String) nh[0], (String) nh[1], (String) nh[2]);
        return new ClbViews.ChiTiet(dong((Object[]) row), nganHang, gio, goi, tk);
    }

    /* ════════════════════════ Ghi ════════════════════════ */

    @Transactional
    @PreAuthorize(QUYEN)
    public ClbViews.ChiTiet tao(ClbViews.TaoClb in) {
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin CLB.");
        long t = tenant();
        ProblemException.Errors errors = new ProblemException.Errors();
        String ma = LeadFlow.trimToNull(in.ma());
        if (ma == null || !ma.toUpperCase().matches("^[A-Z0-9_-]{2,30}$")) {
            errors.add("ma", "Mã 2–30 ký tự: chữ không dấu, số, - hoặc _.");
        }
        String ten = ten(in.ten(), errors);
        String muiGio = muiGio(in.muiGio(), errors);
        String diaChi = gioiHan(in.diaChi(), 500, "diaChi", errors);
        String dienThoai = dienThoai(in.dienThoai(), errors);
        errors.throwIfAny("Thông tin CLB chưa hợp lệ.");
        ma = ma.toUpperCase();
        Number trung = (Number) em.createNativeQuery("select count(*) from branches where tenant_id = :t and upper(code) = :ma")
                .setParameter("t", t).setParameter("ma", ma).getSingleResult();
        if (trung.longValue() > 0) throw ProblemException.field(409, "Mã CLB đã có.", "ma", "Mã này đã dùng cho CLB khác.");
        long id = ((Number) em.createNativeQuery("select nextval(pg_get_serial_sequence('public.branches', 'id'))")
                .getSingleResult()).longValue();
        chay(em.createNativeQuery("""
                        insert into branches (id, tenant_id, code, name, address, phone, timezone, is_active,
                                              created_at, updated_at)
                        values (:id, :t, :ma, :ten, nullif(:dc, ''), nullif(:dt, ''), :tz, true, now(), now())
                        """)
                .setParameter("id", id).setParameter("t", t).setParameter("ma", ma).setParameter("ten", ten)
                .setParameter("dc", diaChi == null ? "" : diaChi).setParameter("dt", dienThoai == null ? "" : dienThoai)
                .setParameter("tz", muiGio));
        audit.log("Branch", id, "TAO_CLB", Map.of(), Map.of("ma", ma, "ten", ten, "muiGio", muiGio), id);
        return chiTiet(String.valueOf(id));
    }

    @Transactional
    @PreAuthorize(QUYEN)
    public ClbViews.ChiTiet sua(String idStr, ClbViews.SuaClb in) {
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin CLB.");
        long t = tenant();
        long id = idClb(idStr);
        Object row = em.createNativeQuery("""
                        select name, address, phone, timezone, is_active, bank_bin, bank_account_no, bank_account_name,
                               latitude, longitude, punch_radius_m
                          from branches where tenant_id = :t and id = :b for update
                        """)
                .setParameter("t", t).setParameter("b", id)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (row == null) throw clbSai();
        Object[] cu = (Object[]) row;

        ProblemException.Errors errors = new ProblemException.Errors();
        String ten = in.ten() == null ? (String) cu[0] : ten(in.ten(), errors);
        String diaChi = in.diaChi() == null ? (String) cu[1] : gioiHan(in.diaChi(), 500, "diaChi", errors);
        String dienThoai = in.dienThoai() == null ? (String) cu[2] : dienThoai(in.dienThoai(), errors);
        String muiGio = in.muiGio() == null ? (String) cu[3] : muiGio(in.muiGio(), errors);
        boolean hoatDong = in.hoatDong() == null ? Boolean.TRUE.equals(cu[4]) : in.hoatDong();

        /* Ngân hàng: null cả ba = giữ; rỗng cả ba = xoá; còn lại phải đủ và đúng dạng. */
        String bin = (String) cu[5], soTk = (String) cu[6], tenTk = (String) cu[7];
        if (in.nganHangBin() != null || in.soTaiKhoan() != null || in.tenTaiKhoan() != null) {
            String b1 = LeadFlow.trimToNull(in.nganHangBin());
            String b2 = LeadFlow.trimToNull(in.soTaiKhoan());
            String b3 = LeadFlow.trimToNull(in.tenTaiKhoan());
            if (b1 == null && b2 == null && b3 == null) {
                bin = soTk = tenTk = null;
            } else {
                if (b1 == null || !b1.matches("^[0-9]{6}$")) errors.add("nganHangBin", "Mã BIN ngân hàng gồm 6 chữ số.");
                if (b2 == null || !b2.matches("^[0-9A-Za-z]{4,30}$")) errors.add("soTaiKhoan", "Số tài khoản 4–30 ký tự chữ / số.");
                if (b3 == null || b3.length() > 100) errors.add("tenTaiKhoan", "Nhập tên chủ tài khoản (tối đa 100 ký tự).");
                bin = b1;
                soTk = b2;
                tenTk = b3 == null ? null : b3.toUpperCase();
            }
        }
        /* Position for phone punches (V78): both coordinates to set, null = keep. */
        Object lat = cu[8], lon = cu[9];
        if (in.latitude() != null || in.longitude() != null) {
            if (in.latitude() == null || in.longitude() == null || in.latitude() < -90 || in.latitude() > 90
                    || in.longitude() < -180 || in.longitude() > 180) {
                errors.add("location", "Vị trí không hợp lệ — lấy lại bằng GPS.");
            } else {
                lat = java.math.BigDecimal.valueOf(in.latitude()).setScale(6, java.math.RoundingMode.HALF_UP);
                lon = java.math.BigDecimal.valueOf(in.longitude()).setScale(6, java.math.RoundingMode.HALF_UP);
            }
        }
        int radius = num(cu[10]);
        if (in.punchRadiusMeters() != null) {
            if (in.punchRadiusMeters() < 20 || in.punchRadiusMeters() > 5000) {
                errors.add("punchRadiusMeters", "Bán kính chấm công từ 20 đến 5000 m.");
            }
            radius = in.punchRadiusMeters();
        }
        errors.throwIfAny("Thông tin CLB chưa hợp lệ.");

        if (!hoatDong && Boolean.TRUE.equals(cu[4])) kiemTat(t, id);

        chay(em.createNativeQuery("""
                        update branches
                           set name = :ten, address = nullif(:dc, ''), phone = nullif(:dt, ''), timezone = :tz,
                               is_active = :hd, bank_bin = nullif(:bin, ''), bank_account_no = nullif(:so, ''),
                               bank_account_name = nullif(:tenTk, ''), latitude = cast(:lat as numeric),
                               longitude = cast(:lon as numeric), punch_radius_m = :r, updated_at = now()
                         where tenant_id = :t and id = :b
                        """)
                .setParameter("ten", ten).setParameter("dc", diaChi == null ? "" : diaChi)
                .setParameter("dt", dienThoai == null ? "" : dienThoai).setParameter("tz", muiGio)
                .setParameter("hd", hoatDong).setParameter("bin", bin == null ? "" : bin)
                .setParameter("so", soTk == null ? "" : soTk).setParameter("tenTk", tenTk == null ? "" : tenTk)
                .setParameter("lat", new TypedParameterValue<>(StandardBasicTypes.BIG_DECIMAL, (java.math.BigDecimal) lat))
                .setParameter("lon", new TypedParameterValue<>(StandardBasicTypes.BIG_DECIMAL, (java.math.BigDecimal) lon)).setParameter("r", radius)
                .setParameter("t", t).setParameter("b", id));
        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("ten", cu[0]);
        truoc.put("muiGio", cu[3]);
        truoc.put("hoatDong", cu[4]);
        truoc.put("nganHang", cu[5] == null ? "" : cu[5] + "/" + cu[6]);
        truoc.put("viTri", cu[8] == null ? "" : cu[8] + "," + cu[9] + " r" + cu[10]);
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("ten", ten);
        sau.put("muiGio", muiGio);
        sau.put("hoatDong", hoatDong);
        sau.put("nganHang", bin == null ? "" : bin + "/" + soTk);
        sau.put("viTri", lat == null ? "" : lat + "," + lon + " r" + radius);
        audit.log("Branch", id, "SUA_CLB", truoc, sau, id);
        return chiTiet(String.valueOf(id));
    }

    /** Không tắt CLB còn lịch sắp tới, hoặc CLB đang hoạt động cuối cùng. */
    private void kiemTat(long t, long id) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select count(*) from employee_shifts where tenant_id = :t and branch_id = :b
                                  and status = 'scheduled' and starts_at > now()) as ca,
                               (select count(*) from sessions where tenant_id = :t and branch_id = :b
                                  and status <> 'cancelled' and starts_at > now()) as buoi,
                               (select count(*) from branches where tenant_id = :t and is_active and id <> :b) as con_lai
                        """)
                .setParameter("t", t).setParameter("b", id).getSingleResult();
        if (num(r[2]) == 0) throw ProblemException.conflict("Không tắt được CLB đang hoạt động cuối cùng.");
        if (num(r[0]) > 0 || num(r[1]) > 0) {
            throw ProblemException.conflict("CLB còn " + num(r[0]) + " ca làm và " + num(r[1])
                    + " buổi tập sắp tới — huỷ / chuyển trước khi tắt CLB.");
        }
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private static long idClb(String id) {
        Long v = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(id));
        if (v == null) throw clbSai();
        return v;
    }

    private static String ten(String v, ProblemException.Errors errors) {
        String s = LeadFlow.trimToNull(v);
        if (s == null || s.length() > 150) errors.add("ten", "Nhập tên CLB (tối đa 150 ký tự).");
        return s;
    }

    private static String muiGio(String v, ProblemException.Errors errors) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return "Asia/Ho_Chi_Minh";
        try {
            return ZoneId.of(s).getId();
        } catch (Exception e) {
            errors.add("muiGio", "Múi giờ không hợp lệ (ví dụ Asia/Ho_Chi_Minh).");
            return s;
        }
    }

    private static String dienThoai(String v, ProblemException.Errors errors) {
        String s = LeadFlow.trimToNull(v);
        if (s != null && !s.matches("^[0-9+ .()-]{6,30}$")) errors.add("dienThoai", "Số điện thoại không hợp lệ.");
        return s;
    }

    private static String gioiHan(String v, int max, String field, ProblemException.Errors errors) {
        String s = LeadFlow.trimToNull(v);
        if (s != null && s.length() > max) errors.add(field, "Tối đa " + max + " ký tự.");
        return s;
    }

    private void chay(Query q) {
        try {
            q.executeUpdate();
        } catch (RuntimeException e) {
            for (Throwable x = e; x != null; x = x.getCause()) {
                String m = x.getMessage();
                if (m != null && m.contains("ix_v2_002")) throw ProblemException.field(409, "Mã CLB đã có.", "ma", "Mã này đã dùng cho CLB khác.");
                if (m != null && m.contains("ck_branches_bank_account")) {
                    throw ProblemException.badRequest("Tài khoản nhận cần đủ BIN, số tài khoản và tên chủ tài khoản.");
                }
            }
            throw e;
        }
    }

    private static String hhmm(String t) {
        return t == null || t.length() < 5 ? t : t.substring(0, 5);
    }

    private static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }
}
