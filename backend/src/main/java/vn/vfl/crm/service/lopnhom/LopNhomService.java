package vn.vfl.crm.service.lopnhom;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lopnhom.LopNhomViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.service.pos.CaThuNganService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Lớp nhóm (CLS-01…03, SRS v2.2 — sau demo 24/10/2026).
 *
 * <h2>Mô hình</h2>
 * <ul>
 *   <li>Category lớp: {@code class_categories}.</li>
 *   <li>Lớp = {@code class_series}: tên, category, HLV đứng lớp, studio ({@code spaces}), sĩ số tối đa, ngày bắt
 *       đầu / kết thúc khoá, lịch tuần (thứ + giờ + thời lượng, lưu RRULE {@code FREQ=WEEKLY;BYDAY=..}).</li>
 *   <li>Mỗi buổi cụ thể = một {@code sessions} {@code group_class} sinh từ lịch tuần, sửa / huỷ riêng được.</li>
 *   <li>Đăng ký = {@code class_registrations}: cả khoá ({@code session_id} trống) hoặc từng buổi (V66). Sĩ số
 *       tính theo từng buổi = đăng ký cả khoá + đăng ký riêng buổi đó. Điều kiện: có gói hội viên
 *       ({@code product_type = membership}) đang hiệu lực dùng được tại CLB của lớp và có quyền lợi lớp nhóm
 *       (loại hình class / gym_class — gói chỉ Gym không đăng ký được); không trừ lượt; không vượt sĩ số tối
 *       đa. Gói PT không phải gói hội viên, không dùng để đăng ký lớp (RV-Q108, trả lời 03/11/2026).</li>
 * </ul>
 * Không trùng HLV / studio / giờ với buổi khác (lớp, PT, hẹn tư vấn) — BR-102, ROOM_OR_INSTRUCTOR_CONFLICT.
 */
@Service
public class LopNhomService {

    static final String QUYEN_QL = "CLASS_MANAGE";
    static final String QUYEN_DK = "CLASS_BOOK";
    static final List<String> QUYEN_XEM = List.of(QUYEN_QL, QUYEN_DK, "MEMBER_VIEW", "BOOKING_VIEW");
    static final String MA_DICH_VU = "GROUP_CLASS";
    /** Khoá tối đa 1 năm — tránh sinh hàng nghìn buổi vì gõ nhầm năm. */
    static final int SO_NGAY_TOI_DA = 366;
    static final String[] BYDAY = {"MO", "TU", "WE", "TH", "FR", "SA", "SU"};

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    public LopNhomService(PermissionEvaluator permissionEvaluator, AuditService auditService) {
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
    }

    private record Nguoi(TenantUserPrincipal p, long t, long u) {
        static Nguoi hienTai() {
            TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
            if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
            return new Nguoi(p, p.getActiveTenantId(), p.getUserId());
        }
    }

    private boolean co(Nguoi n, long b, String ma) {
        return permissionEvaluator.hasPermission(n.p(), ma, b);
    }

    private boolean xemDuoc(Nguoi n, long b) {
        for (String q : QUYEN_XEM) if (co(n, b, q)) return true;
        return false;
    }

    private void canQuanLy(Nguoi n, long b) {
        if (!co(n, b, QUYEN_QL)) throw new ProblemException(403, "Bạn không có quyền quản lý lớp nhóm ở CLB này.");
    }

    /** CLB người dùng xem được (lọc theo locationId nếu có). */
    private List<Long> clbXem(Nguoi n, String locationId) {
        long loc = CaThuNganService.idLoc(locationId);
        List<Long> ds = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", n.t()).getResultList()) {
            long b = ((Number) o).longValue();
            if ((loc == 0 || loc == b) && xemDuoc(n, b)) ds.add(b);
        }
        if (ds.isEmpty() && loc != 0) throw new ProblemException(403, "Bạn không có quyền xem lớp nhóm ở CLB này.");
        return ds;
    }

    /* ════════════════════════ Category ════════════════════════ */

    @Transactional(readOnly = true)
    public List<LopNhomViews.DanhMuc> danhMuc() {
        Nguoi n = Nguoi.hienTai();
        List<LopNhomViews.DanhMuc> kq = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id, name, is_active from class_categories where tenant_id = :t order by name")
                .setParameter("t", n.t()).getResultList()) {
            Object[] r = (Object[]) o;
            kq.add(new LopNhomViews.DanhMuc(str(r[0]), (String) r[1], Boolean.TRUE.equals(r[2])));
        }
        return kq;
    }

    @Transactional
    public LopNhomViews.DanhMuc luuDanhMuc(String id, LopNhomViews.LuuDanhMuc in) {
        Nguoi n = Nguoi.hienTai();
        if (!coQuanLyBatKy(n)) throw new ProblemException(403, "Bạn không có quyền quản lý lớp nhóm.");
        String ten = in == null ? null : LeadFlow.trimToNull(in.ten());
        if (ten == null) throw ProblemException.field(400, "Nhập tên category.", "ten", "Nhập tên category.");
        if (ten.length() > 100) throw ProblemException.field(400, "Tên quá dài.", "ten", "Tối đa 100 ký tự.");
        boolean trung = !em.createNativeQuery("select 1 from class_categories where tenant_id = :t and lower(name) = lower(:n) and id <> :id")
                .setParameter("t", n.t()).setParameter("n", ten).setParameter("id", id == null ? -1L : idBatBuoc(id))
                .getResultList().isEmpty();
        if (trung) throw ProblemException.field(409, "Category đã có.", "ten", "Tên category đã tồn tại.");
        long ma;
        if (id == null) {
            ma = ((Number) em.createNativeQuery("insert into class_categories (tenant_id, name) values (:t, :n) returning id")
                    .setParameter("t", n.t()).setParameter("n", ten).getSingleResult()).longValue();
        } else {
            ma = idBatBuoc(id);
            int sua = em.createNativeQuery("""
                            update class_categories set name = :n, is_active = coalesce(cast(:a as boolean), is_active),
                                   updated_at = now() where tenant_id = :t and id = :id""")
                    .setParameter("n", ten).setParameter("a", in.dangDung()).setParameter("t", n.t()).setParameter("id", ma)
                    .executeUpdate();
            if (sua == 0) throw ProblemException.notFound("Không tìm thấy category.");
        }
        auditService.log("ClassCategory", ma, id == null ? "CREATE" : "UPDATE", null, Map.of("ten", ten));
        return danhMuc().stream().filter(d -> d.id().equals(String.valueOf(ma))).findFirst().orElseThrow();
    }

    private boolean coQuanLyBatKy(Nguoi n) {
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t").setParameter("t", n.t()).getResultList()) {
            if (co(n, ((Number) o).longValue(), QUYEN_QL)) return true;
        }
        return false;
    }

    /* ════════════════════════ Studio, HLV ════════════════════════ */

    @Transactional(readOnly = true)
    public List<LopNhomViews.Studio> studio(String locationId, boolean tatCa) {
        Nguoi n = Nguoi.hienTai();
        List<Long> clb = clbXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        List<LopNhomViews.Studio> kq = new ArrayList<>();
        for (Object o : em.createNativeQuery("""
                        select id, code, name, capacity, branch_id, is_active from spaces
                         where tenant_id = :t and (is_active or cast(:tatCa as boolean)) and branch_id = any(cast(:ds as bigint[])) order by name""")
                .setParameter("t", n.t()).setParameter("tatCa", tatCa).setParameter("ds", clb.toArray(new Long[0])).getResultList()) {
            Object[] r = (Object[]) o;
            kq.add(new LopNhomViews.Studio(str(r[0]), (String) r[1], (String) r[2], ((Number) r[3]).intValue(), str(r[4]), Boolean.TRUE.equals(r[5])));
        }
        return kq;
    }

    @Transactional
    public LopNhomViews.Studio taoStudio(LopNhomViews.LuuStudio in) {
        Nguoi n = Nguoi.hienTai();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin studio.");
        long b = CaThuNganService.idBatBuoc(in.locationId(), "locationId");
        canQuanLy(n, b);
        String ten = LeadFlow.trimToNull(in.ten());
        if (ten == null) throw ProblemException.field(400, "Nhập tên studio.", "ten", "Nhập tên studio.");
        String ma = LeadFlow.trimToNull(in.ma());
        if (ma == null) ma = ten.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        if (ma.isEmpty()) ma = "STUDIO";
        if (ma.length() > 30) ma = ma.substring(0, 30);
        int sucChua = in.sucChua() == null ? 30 : in.sucChua();
        if (sucChua <= 0) throw ProblemException.field(400, "Sức chứa phải lớn hơn 0.", "sucChua", "Sức chứa phải lớn hơn 0.");
        boolean trung = !em.createNativeQuery("select 1 from spaces where tenant_id = :t and branch_id = :b and code = :c")
                .setParameter("t", n.t()).setParameter("b", b).setParameter("c", ma).getResultList().isEmpty();
        if (trung) throw ProblemException.field(409, "Mã studio đã có ở CLB.", "ma", "Mã studio đã có ở CLB này.");
        long id = ((Number) em.createNativeQuery("""
                        insert into spaces (tenant_id, branch_id, code, name, capacity, exclusive_booking)
                        values (:t, :b, :c, :n, :s, true) returning id""")
                .setParameter("t", n.t()).setParameter("b", b).setParameter("c", ma).setParameter("n", ten)
                .setParameter("s", sucChua).getSingleResult()).longValue();
        auditService.log("Space", id, "CREATE", null, Map.of("ten", ten, "ma", ma), b);
        return new LopNhomViews.Studio(String.valueOf(id), ma, ten, sucChua, String.valueOf(b), true);
    }

    /**
     * Renames a studio, changes its capacity, deactivates or reactivates it. Capacity cannot drop below the
     * max size of an active class or upcoming session in this studio; a studio with active classes or upcoming
     * sessions cannot be deactivated.
     */
    @Transactional
    public LopNhomViews.Studio updateStudio(String id, LopNhomViews.UpdateStudio in) {
        Nguoi n = Nguoi.hienTai();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin studio.");
        long sid = CaThuNganService.idBatBuoc(id, "id");
        List<?> ds = em.createNativeQuery("select branch_id, code, name, capacity, is_active from spaces where tenant_id = :t and id = :id for update")
                .setParameter("t", n.t()).setParameter("id", sid).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy studio.");
        Object[] cu = (Object[]) ds.getFirst();
        long b = ((Number) cu[0]).longValue();
        canQuanLy(n, b);
        String ten = in.ten() == null ? (String) cu[2] : LeadFlow.trimToNull(in.ten());
        if (ten == null) throw ProblemException.field(400, "Nhập tên studio.", "ten", "Nhập tên studio.");
        if (ten.length() > 150) throw ProblemException.field(400, "Tên studio quá dài.", "ten", "Tối đa 150 ký tự.");
        int sucChua = in.sucChua() == null ? ((Number) cu[3]).intValue() : in.sucChua();
        if (sucChua <= 0) throw ProblemException.field(400, "Sức chứa phải lớn hơn 0.", "sucChua", "Sức chứa phải lớn hơn 0.");
        boolean dangDung = in.dangDung() == null ? Boolean.TRUE.equals(cu[4]) : in.dangDung();

        if (sucChua < ((Number) cu[3]).intValue()) {
            int lonNhat = ((Number) em.createNativeQuery("""
                            select coalesce(max(x.c), 0) from (
                              select cs.capacity as c from class_series cs
                               where cs.tenant_id = :t and cs.space_id = :id and cs.is_active
                                 and (cs.effective_until is null or cs.effective_until >= current_date)
                              union all
                              select s.capacity from sessions s
                               where s.tenant_id = :t and s.space_id = :id and s.status = 'scheduled' and s.starts_at > now()
                            ) x""")
                    .setParameter("t", n.t()).setParameter("id", sid).getSingleResult()).intValue();
            if (sucChua < lonNhat) {
                throw ProblemException.field(409, "Sức chứa nhỏ hơn sĩ số lớp đang dùng studio.", "sucChua",
                        "Có lớp hoặc buổi sắp tới sĩ số " + lonNhat + " ở studio này — sức chứa không thể nhỏ hơn.");
            }
        }
        if (!dangDung && Boolean.TRUE.equals(cu[4])) {
            long dangDungLop = ((Number) em.createNativeQuery("""
                            select (select count(*) from class_series cs
                                     where cs.tenant_id = :t and cs.space_id = :id and cs.is_active
                                       and (cs.effective_until is null or cs.effective_until >= current_date))
                                 + (select count(*) from sessions s
                                     where s.tenant_id = :t and s.space_id = :id and s.status = 'scheduled' and s.starts_at > now())""")
                    .setParameter("t", n.t()).setParameter("id", sid).getSingleResult()).longValue();
            if (dangDungLop > 0) {
                throw new ProblemException(409, "Studio còn lớp hoặc buổi sắp tới — chuyển sang studio khác hoặc ngừng lớp trước khi ngừng studio.");
            }
        }
        em.createNativeQuery("update spaces set name = :n, capacity = :s, is_active = :a, updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("n", ten).setParameter("s", sucChua).setParameter("a", dangDung)
                .setParameter("t", n.t()).setParameter("id", sid).executeUpdate();
        auditService.log("Space", sid, "UPDATE", Map.of("ten", String.valueOf(cu[2]), "sucChua", cu[3], "dangDung", cu[4]),
                Map.of("ten", ten, "sucChua", sucChua, "dangDung", dangDung), b);
        return new LopNhomViews.Studio(String.valueOf(sid), (String) cu[1], ten, sucChua, String.valueOf(b), dangDung);
    }

    /** HLV đứng lớp được: cùng định nghĩa với Lịch PT ({@link LichPtService#SQL_HLV}), không phải mọi nhân viên. */
    @Transactional(readOnly = true)
    public List<LopNhomViews.Hlv> hlv(String locationId) {
        Nguoi n = Nguoi.hienTai();
        List<Long> clb = clbXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        List<LopNhomViews.Hlv> kq = new ArrayList<>();
        for (Object o : em.createNativeQuery("select distinct h.id, h.full_name from (" + LichPtService.SQL_HLV
                        + ") h order by h.full_name")
                .setParameter("t", n.t()).setParameter("clb", clb).getResultList()) {
            Object[] r = (Object[]) o;
            kq.add(new LopNhomViews.Hlv(str(r[0]), (String) r[1]));
        }
        return kq;
    }

    /** HLV phải nằm trong danh sách {@link #hlv} của CLB này — chặn cả request gửi thẳng id nhân viên khác. */
    private void kiemHlv(Nguoi n, long hlv, long b) {
        if (em.createNativeQuery("select 1 from (" + LichPtService.SQL_HLV + ") h where h.id = :e")
                .setParameter("t", n.t()).setParameter("clb", List.of(b)).setParameter("e", hlv)
                .getResultList().isEmpty()) {
            throw ProblemException.field(400, "HLV không hợp lệ.", "hlvId",
                    "Không phải HLV của CLB này (cần vị trí PT / Giáo viên hoặc vai trò COACH), hoặc đã nghỉ.");
        }
    }

    /* ════════════════════════ Lớp ════════════════════════ */

    private static final String SQL_LOP = """
            select cs.id, cs.name, cs.category_id, cc.name, cs.branch_id, b.name, cs.default_instructor_id, e.full_name,
                   cs.space_id, sp.name, cs.capacity,
                   (select count(*) from class_registrations r where r.tenant_id = cs.tenant_id and r.series_id = cs.id
                       and r.status = 'registered' and r.session_id is null),
                   cast(cs.starts_local as date), cs.effective_until, to_char(cs.starts_local, 'HH24:MI'),
                   cs.duration_minutes, cs.recurrence_rule, cs.is_active, cs.ghi_chu,
                   (select count(*) from sessions s where s.tenant_id = cs.tenant_id and s.series_id = cs.id
                       and s.status <> 'cancelled'),
                   (select count(*) from sessions s where s.tenant_id = cs.tenant_id and s.series_id = cs.id
                       and s.status <> 'cancelled' and s.starts_at > now()),
                   (now() at time zone cs.timezone)::date, cs.cancel_cutoff_minutes
              from class_series cs
              join branches b on b.tenant_id = cs.tenant_id and b.id = cs.branch_id
              left join class_categories cc on cc.tenant_id = cs.tenant_id and cc.id = cs.category_id
              left join employees e on e.tenant_id = cs.tenant_id and e.id = cs.default_instructor_id
              left join spaces sp on sp.tenant_id = cs.tenant_id and sp.id = cs.space_id
             where cs.tenant_id = :t
            """;

    /** Trạng thái lớp — cùng luật với {@link #lop(Object[])}; để lọc và đếm trong SQL. */
    private static final String SQL_TRANG_THAI_LOP = """
            (case when not cs.is_active then 'ngung'
                  when (now() at time zone cs.timezone)::date < cast(cs.starts_local as date) then 'sap-dien-ra'
                  when cs.effective_until is not null and (now() at time zone cs.timezone)::date > cs.effective_until
                       then 'da-ket-thuc'
                  else 'dang-dien-ra' end)""";

    /** Một trang lớp: đang mở trước, rồi theo ngày bắt đầu mới nhất (ổn định theo id). */
    @Transactional(readOnly = true)
    public Paged<LopNhomViews.Lop> danhSachLop(String locationId, String danhMucId, String trangThai, String q,
                                               Integer page, Integer pageSize) {
        Nguoi n = Nguoi.hienTai();
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        List<Long> clb = clbXem(n, locationId);
        if (clb.isEmpty()) return Paged.of(List.of(), trang, co, 0);
        String tim = LeadFlow.trimToNull(q);
        Long dm = LeadFlow.parseIdOrNull(danhMucId);
        String tt = LeadFlow.trimToNull(trangThai);
        String dk = """
                           and cs.branch_id = any(cast(:ds as bigint[]))
                           and (:dm = 0 or cs.category_id = :dm)
                           and (:q = '' or vfl_fold(cs.name) like vfl_fold(:tim) or vfl_fold(coalesce(e.full_name, '')) like vfl_fold(:tim))
                           and (:tt = '' or %s = :tt)
                """.formatted(SQL_TRANG_THAI_LOP);
        java.util.function.Function<String, jakarta.persistence.Query> cau = sql -> em.createNativeQuery(sql)
                .setParameter("t", n.t()).setParameter("ds", clb.toArray(new Long[0]))
                .setParameter("dm", dm == null ? 0L : dm)
                .setParameter("q", tim == null ? "" : tim).setParameter("tim", "%" + (tim == null ? "" : tim) + "%")
                .setParameter("tt", tt == null ? "" : tt);
        long total = ((Number) cau.apply("select count(*) from (" + SQL_LOP + dk + ") z").getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = cau.apply(SQL_LOP + dk
                        + " order by cs.is_active desc, cs.starts_local desc, cs.id desc limit :lim offset :off")
                .setParameter("lim", co).setParameter("off", Paged.boQua(trang, co))
                .getResultList();
        List<LopNhomViews.Lop> kq = new ArrayList<>();
        for (Object[] r : rows) kq.add(lop(r));
        return Paged.of(kq, trang, co, total);
    }

    @Transactional(readOnly = true)
    public LopNhomViews.Lop xemLop(String id) {
        Nguoi n = Nguoi.hienTai();
        Object[] r = motLop(n, idBatBuoc(id));
        if (!xemDuoc(n, ((Number) r[4]).longValue())) throw ProblemException.notFound("Không tìm thấy lớp.");
        return lop(r);
    }

    private Object[] motLop(Nguoi n, long id) {
        List<?> r = em.createNativeQuery(SQL_LOP + " and cs.id = :id").setParameter("t", n.t()).setParameter("id", id)
                .getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy lớp.");
        return (Object[]) r.getFirst();
    }

    private LopNhomViews.Lop lop(Object[] r) {
        LocalDate bd = ngayCua(r[12]);
        LocalDate kt = ngayCua(r[13]);
        LocalDate homNay = ngayCua(r[21]);
        String tt = !Boolean.TRUE.equals(r[17]) ? "ngung"
                : homNay.isBefore(bd) ? "sap-dien-ra"
                : kt != null && homNay.isAfter(kt) ? "da-ket-thuc" : "dang-dien-ra";
        return new LopNhomViews.Lop(str(r[0]), (String) r[1], str(r[2]), (String) r[3], str(r[4]), (String) r[5],
                str(r[6]), (String) r[7], str(r[8]), (String) r[9], ((Number) r[10]).intValue(),
                ((Number) r[11]).intValue(), bd.toString(), kt == null ? null : kt.toString(), (String) r[14],
                ((Number) r[15]).intValue(), docThu((String) r[16]), tt, (String) r[18],
                ((Number) r[19]).intValue(), ((Number) r[20]).intValue(), ((Number) r[22]).intValue());
    }

    /** Dữ liệu lớp đã kiểm. */
    private record Lich(String ten, Long danhMuc, long branch, Long hlv, Long studio, int siSo, LocalDate batDau,
                        LocalDate ketThuc, LocalTime gio, int thoiLuong, TreeSet<Integer> thu, String ghiChu, ZoneId zone,
                        Integer hanHuy) {}

    private Lich kiemLop(Nguoi n, LopNhomViews.LuuLop in, Long branchCu) {
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin lớp.");
        ProblemException.Errors loi = new ProblemException.Errors();
        String ten = LeadFlow.trimToNull(in.ten());
        if (ten == null) loi.add("ten", "Nhập tên lớp.");
        else if (ten.length() > 150) loi.add("ten", "Tối đa 150 ký tự.");
        long b = branchCu != null ? branchCu : CaThuNganService.idBatBuoc(in.locationId(), "locationId");
        Long dm = LeadFlow.parseIdOrNull(in.danhMucId());
        if (dm == null) loi.add("danhMucId", "Chọn category lớp.");
        Long hlv = LeadFlow.parseIdOrNull(in.hlvId());
        if (hlv == null) loi.add("hlvId", "Chọn HLV đứng lớp.");
        Long studio = LeadFlow.parseIdOrNull(in.studioId());
        if (studio == null) loi.add("studioId", "Chọn studio.");
        int siSo = in.siSoToiDa() == null ? 0 : in.siSoToiDa();
        if (siSo <= 0) loi.add("siSoToiDa", "Sĩ số tối đa phải lớn hơn 0.");
        LocalDate bd = ngay(in.batDau());
        LocalDate kt = ngay(in.ketThuc());
        if (bd == null) loi.add("batDau", "Chọn ngày bắt đầu lớp.");
        if (kt == null) loi.add("ketThuc", "Chọn ngày kết thúc lớp.");
        if (bd != null && kt != null && kt.isBefore(bd)) loi.add("ketThuc", "Ngày kết thúc phải sau ngày bắt đầu.");
        if (bd != null && kt != null && bd.plusDays(SO_NGAY_TOI_DA).isBefore(kt)) loi.add("ketThuc", "Một khoá tối đa 1 năm.");
        LocalTime gio = null;
        try {
            gio = in.gioBatDau() == null ? null : LocalTime.parse(in.gioBatDau().trim());
        } catch (DateTimeParseException e) {
            loi.add("gioBatDau", "Giờ dạng HH:mm.");
        }
        if (gio == null && in.gioBatDau() == null) loi.add("gioBatDau", "Chọn giờ bắt đầu.");
        int tl = in.thoiLuongPhut() == null ? 60 : in.thoiLuongPhut();
        if (tl < 15 || tl > 240) loi.add("thoiLuongPhut", "Thời lượng từ 15 đến 240 phút.");
        TreeSet<Integer> thu = new TreeSet<>();
        if (in.thu() != null) for (Integer x : in.thu()) if (x != null && x >= 1 && x <= 7) thu.add(x);
        if (thu.isEmpty()) loi.add("thu", "Chọn ít nhất một ngày trong tuần.");
        Integer hanHuy = in.hanHuyPhut();
        if (hanHuy != null && (hanHuy < 0 || hanHuy > 10080)) loi.add("hanHuyPhut", "Từ 0 đến 168 giờ.");
        loi.throwIfAny("Thông tin lớp chưa hợp lệ.");

        canQuanLy(n, b);
        if (em.createNativeQuery("select 1 from class_categories where tenant_id = :t and id = :id and is_active")
                .setParameter("t", n.t()).setParameter("id", dm).getResultList().isEmpty()) {
            throw ProblemException.field(400, "Category không hợp lệ.", "danhMucId", "Category không tồn tại hoặc đã ngừng.");
        }
        List<?> sp = em.createNativeQuery("select capacity from spaces where tenant_id = :t and id = :id and branch_id = :b and is_active")
                .setParameter("t", n.t()).setParameter("id", studio).setParameter("b", b).getResultList();
        if (sp.isEmpty()) throw ProblemException.field(400, "Studio không thuộc CLB.", "studioId", "Chọn studio của CLB này.");
        int sucChua = ((Number) sp.getFirst()).intValue();
        if (siSo > sucChua) {
            throw ProblemException.field(409, "Sĩ số vượt sức chứa studio.", "siSoToiDa",
                    "Sĩ số tối đa " + siSo + " vượt sức chứa studio (" + sucChua + ").");
        }
        kiemHlv(n, hlv, b);
        return new Lich(ten, dm, b, hlv, studio, siSo, bd, kt, gio, tl, thu, LeadFlow.trimToNull(in.ghiChu()), zone(n.t(), b), hanHuy);
    }

    @Transactional
    public LopNhomViews.Lop taoLop(LopNhomViews.LuuLop in) {
        Nguoi n = Nguoi.hienTai();
        Lich l = kiemLop(n, in, null);
        long dv = dichVuLop(n.t());
        long id = ((Number) em.createNativeQuery("""
                        insert into class_series (tenant_id, branch_id, space_id, service_type_id, name, default_instructor_id,
                                                  starts_local, timezone, duration_minutes, recurrence_rule, effective_until,
                                                  capacity, is_active, category_id, created_by, ghi_chu,
                                                  cancel_cutoff_minutes)
                        values (:t, :b, :sp, :dv, :ten, :hlv, cast(:bd as timestamp), :tz, :tl, :rr, :kt, :ss, true, :dm, :u, :gc, :hh)
                        returning id""")
                .setParameter("t", n.t()).setParameter("b", l.branch()).setParameter("sp", l.studio()).setParameter("dv", dv)
                .setParameter("ten", l.ten()).setParameter("hlv", l.hlv())
                .setParameter("bd", LocalDateTime.of(l.batDau(), l.gio()).toString()).setParameter("tz", l.zone().getId())
                .setParameter("tl", l.thoiLuong()).setParameter("rr", rrule(l.thu())).setParameter("kt", l.ketThuc())
                .setParameter("ss", l.siSo()).setParameter("dm", l.danhMuc()).setParameter("u", n.u())
                .setParameter("gc", l.ghiChu()).setParameter("hh", l.hanHuy() == null ? 120 : l.hanHuy())
                .getSingleResult()).longValue();
        int soBuoi = dongBoBuoi(n, id, l, dv);
        auditService.log("ClassSeries", id, "CREATE", null,
                Map.of("ten", l.ten(), "soBuoi", soBuoi, "batDau", l.batDau().toString(), "ketThuc", l.ketThuc().toString()),
                l.branch());
        return lop(motLop(n, id));
    }

    /** Sửa lớp: cập nhật thông tin và sinh lại các buổi TƯƠNG LAI theo lịch mới (buổi đã qua giữ nguyên). */
    @Transactional
    public LopNhomViews.Lop suaLop(String id, LopNhomViews.LuuLop in) {
        Nguoi n = Nguoi.hienTai();
        long ma = idBatBuoc(id);
        Object[] cu = motLop(n, ma);
        long b = ((Number) cu[4]).longValue();
        em.createNativeQuery("select id from class_series where tenant_id = :t and id = :id for update")
                .setParameter("t", n.t()).setParameter("id", ma).getResultList();
        Lich l = kiemLop(n, in, b);
        /* Buổi đông nhất quyết định: đăng ký cả khoá + đăng ký riêng buổi đó. */
        int dangKy = ((Number) cu[11]).intValue() + leNhieuNhat(n, ma, 0L);
        if (l.siSo() < dangKy) {
            throw ProblemException.field(409, "Sĩ số nhỏ hơn số đã đăng ký.", "siSoToiDa",
                    "Đã có " + dangKy + " hội viên đăng ký — sĩ số tối đa không thể nhỏ hơn.");
        }
        em.createNativeQuery("""
                        update class_series set name = :ten, category_id = :dm, default_instructor_id = :hlv, space_id = :sp,
                               capacity = :ss, starts_local = cast(:bd as timestamp), duration_minutes = :tl, recurrence_rule = :rr,
                               effective_until = :kt, ghi_chu = :gc,
                               cancel_cutoff_minutes = case when :hh < 0 then cancel_cutoff_minutes else :hh end, updated_at = now()
                         where tenant_id = :t and id = :id""")
                .setParameter("ten", l.ten()).setParameter("dm", l.danhMuc()).setParameter("hlv", l.hlv())
                .setParameter("sp", l.studio()).setParameter("ss", l.siSo())
                .setParameter("bd", LocalDateTime.of(l.batDau(), l.gio()).toString()).setParameter("tl", l.thoiLuong())
                .setParameter("rr", rrule(l.thu())).setParameter("kt", l.ketThuc()).setParameter("gc", l.ghiChu())
                .setParameter("hh", l.hanHuy() == null ? -1 : l.hanHuy())
                .setParameter("t", n.t()).setParameter("id", ma).executeUpdate();
        int soBuoi = dongBoBuoi(n, ma, l, dichVuLop(n.t()));
        auditService.log("ClassSeries", ma, "UPDATE", Map.of("ten", String.valueOf(cu[1])),
                Map.of("ten", l.ten(), "soBuoiTuongLai", soBuoi), b);
        return lop(motLop(n, ma));
    }

    /** Ngừng lớp: huỷ mọi buổi tương lai, giữ đăng ký để tra cứu. */
    @Transactional
    public LopNhomViews.Lop ngungLop(String id, LopNhomViews.LyDo in) {
        Nguoi n = Nguoi.hienTai();
        long ma = idBatBuoc(id);
        Object[] cu = motLop(n, ma);
        long b = ((Number) cu[4]).longValue();
        canQuanLy(n, b);
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null) throw ProblemException.field(400, "Ghi lý do.", "lyDo", "Ghi lý do ngừng lớp.");
        em.createNativeQuery("update class_series set is_active = false, updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("t", n.t()).setParameter("id", ma).executeUpdate();
        em.createNativeQuery("""
                        update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now()
                         where tenant_id = :t and series_id = :id and status = 'scheduled' and starts_at > now()""")
                .setParameter("ly", "Ngừng lớp: " + lyDo).setParameter("t", n.t()).setParameter("id", ma).executeUpdate();
        auditService.log("ClassSeries", ma, "STOP", null, Map.of("lyDo", lyDo), b);
        return lop(motLop(n, ma));
    }

    /**
     * Đồng bộ buổi tương lai của lớp với lịch tuần: buổi khớp mốc giữ lại (cập nhật HLV / studio / sĩ số / thời
     * lượng), buổi không còn trong lịch thì huỷ, mốc mới thì tạo. Buổi đã qua không đụng tới. Trả số buổi tương lai.
     */
    private int dongBoBuoi(Nguoi n, long seriesId, Lich l, long dichVu) {
        OffsetDateTime bayGio = OffsetDateTime.now();
        Map<OffsetDateTime, Boolean> muon = new LinkedHashMap<>();
        for (LocalDate d = l.batDau(); !d.isAfter(l.ketThuc()); d = d.plusDays(1)) {
            if (!l.thu().contains(d.getDayOfWeek().getValue())) continue;
            OffsetDateTime bd = d.atTime(l.gio()).atZone(l.zone()).toOffsetDateTime();
            if (bd.isAfter(bayGio)) muon.put(bd, true);
        }
        @SuppressWarnings("unchecked")
        List<Object[]> coSan = em.createNativeQuery("""
                        select id, series_occurrence_at from sessions
                         where tenant_id = :t and series_id = :id and status = 'scheduled' and starts_at > now()""")
                .setParameter("t", n.t()).setParameter("id", seriesId).getResultList();
        for (Object[] r : coSan) {
            long sid = ((Number) r[0]).longValue();
            OffsetDateTime moc = r[1] instanceof java.time.Instant i ? i.atOffset(java.time.ZoneOffset.UTC) : (OffsetDateTime) r[1];
            OffsetDateTime khop = muon.keySet().stream().filter(x -> x.isEqual(moc)).findFirst().orElse(null);
            if (khop == null) {
                em.createNativeQuery("""
                                update sessions set status = 'cancelled', cancellation_reason = 'Đổi lịch lớp', updated_at = now()
                                 where tenant_id = :t and id = :id""")
                        .setParameter("t", n.t()).setParameter("id", sid).executeUpdate();
            } else {
                muon.remove(khop);
                kiemTrung(n, l.branch(), l.hlv(), l.studio(), khop, khop.plusMinutes(l.thoiLuong()), seriesId, sid);
                em.createNativeQuery("""
                                update sessions set name = :ten, space_id = :sp, capacity = :ss, starts_at = :bd,
                                       ends_at = :kt, updated_at = now() where tenant_id = :t and id = :id""")
                        .setParameter("ten", l.ten()).setParameter("sp", l.studio()).setParameter("ss", l.siSo())
                        .setParameter("bd", khop).setParameter("kt", khop.plusMinutes(l.thoiLuong()))
                        .setParameter("t", n.t()).setParameter("id", sid).executeUpdate();
                em.createNativeQuery("update session_staff set employee_id = :e, updated_at = now() where tenant_id = :t and session_id = :s")
                        .setParameter("e", l.hlv()).setParameter("t", n.t()).setParameter("s", sid).executeUpdate();
            }
        }
        for (OffsetDateTime bd : muon.keySet()) {
            OffsetDateTime kt = bd.plusMinutes(l.thoiLuong());
            kiemTrung(n, l.branch(), l.hlv(), l.studio(), bd, kt, seriesId, 0L);
            long sid = ((Number) em.createNativeQuery("""
                            insert into sessions (tenant_id, branch_id, space_id, series_id, series_occurrence_at, service_type_id,
                                                  session_kind, name, starts_at, ends_at, capacity, status, created_by)
                            values (:t, :b, :sp, :se, :bd, :dv, 'group_class', :ten, :bd, :kt, :ss, 'scheduled', :u)
                            returning id""")
                    .setParameter("t", n.t()).setParameter("b", l.branch()).setParameter("sp", l.studio())
                    .setParameter("se", seriesId).setParameter("bd", bd).setParameter("dv", dichVu).setParameter("ten", l.ten())
                    .setParameter("kt", kt).setParameter("ss", l.siSo()).setParameter("u", n.u()).getSingleResult()).longValue();
            em.createNativeQuery("insert into session_staff (tenant_id, session_id, employee_id, staff_role) values (:t, :s, :e, 'instructor')")
                    .setParameter("t", n.t()).setParameter("s", sid).setParameter("e", l.hlv()).executeUpdate();
        }
        Number con = (Number) em.createNativeQuery("""
                        select count(*) from sessions where tenant_id = :t and series_id = :id and status <> 'cancelled' and starts_at > now()""")
                .setParameter("t", n.t()).setParameter("id", seriesId).getSingleResult();
        return con.intValue();
    }

    /** BR-102: không trùng HLV / studio / giờ với buổi khác còn hiệu lực (lớp, PT, tập thử) hay hẹn tư vấn của HLV. */
    private void kiemTrung(Nguoi n, long branch, Long hlv, Long studio, OffsetDateTime bd, OffsetDateTime kt,
                           long seriesId, long truSession) {
        List<?> r = em.createNativeQuery("""
                        select s.name, to_char(s.starts_at at time zone b.timezone, 'DD/MM HH24:MI'),
                               case when s.space_id = :sp then 'studio' else 'HLV' end
                          from sessions s join branches b on b.id = s.branch_id
                         where s.tenant_id = :t and s.status <> 'cancelled' and s.id <> :tru
                           and s.starts_at < :kt and s.ends_at > :bd
                           and (s.space_id = :sp or exists (select 1 from session_staff ss where ss.session_id = s.id
                                                              and ss.employee_id = :hlv))
                         limit 1""")
                .setParameter("sp", studio == null ? -1L : studio).setParameter("t", n.t()).setParameter("tru", truSession)
                .setParameter("kt", kt).setParameter("bd", bd).setParameter("hlv", hlv == null ? -1L : hlv).getResultList();
        if (!r.isEmpty()) {
            Object[] x = (Object[]) r.getFirst();
            throw ProblemException.field(409, "Trùng lịch " + x[2] + ".", x[2].equals("studio") ? "studioId" : "hlvId",
                    "Trùng " + x[2] + " với \"" + x[0] + "\" lúc " + x[1] + " (ROOM_OR_INSTRUCTOR_CONFLICT).");
        }
        List<?> hen = em.createNativeQuery("""
                        select to_char(a.starts_at at time zone 'Asia/Ho_Chi_Minh', 'DD/MM HH24:MI') from consultation_appointments a
                         where a.tenant_id = :t and a.employee_id = :hlv and a.status not in ('cancelled', 'no_show')
                           and a.starts_at < :kt and a.ends_at > :bd limit 1""")
                .setParameter("t", n.t()).setParameter("hlv", hlv == null ? -1L : hlv).setParameter("kt", kt)
                .setParameter("bd", bd).getResultList();
        if (!hen.isEmpty()) {
            throw ProblemException.field(409, "Trùng lịch HLV.", "hlvId",
                    "HLV có hẹn tư vấn lúc " + hen.getFirst() + " (ROOM_OR_INSTRUCTOR_CONFLICT).");
        }
    }

    /* ════════════════════════ Buổi ════════════════════════ */

    @Transactional(readOnly = true)
    public List<LopNhomViews.BuoiLop> buoi(String locationId, String tuNgay, String denNgay, String lopId) {
        Nguoi n = Nguoi.hienTai();
        List<Long> clb = clbXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        LocalDate tu = ngay(tuNgay);
        LocalDate den = ngay(denNgay);
        if (tu == null) tu = LocalDate.now();
        if (den == null || den.isBefore(tu)) den = tu.plusDays(6);
        if (den.isAfter(tu.plusDays(62))) den = tu.plusDays(62);
        Long lop = LeadFlow.parseIdOrNull(lopId);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select s.id, s.series_id, s.name, cc.name, cast(floor(extract(epoch from s.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from s.ends_at) * 1000) as bigint), e.id, e.full_name, s.space_id, sp.name,
                               s.branch_id, s.status, s.capacity,
                               (select count(*) from class_registrations r where r.tenant_id = s.tenant_id
                                  and r.series_id = s.series_id and r.status = 'registered'
                                  and (r.session_id is null or r.session_id = s.id)),
                               s.cancellation_reason
                          from sessions s
                          join branches b on b.id = s.branch_id
                          left join class_series cs on cs.id = s.series_id
                          left join class_categories cc on cc.id = cs.category_id
                          left join spaces sp on sp.id = s.space_id
                          left join lateral (select e2.id, e2.full_name from session_staff ss join employees e2 on e2.id = ss.employee_id
                                              where ss.session_id = s.id order by ss.id limit 1) e on true
                         where s.tenant_id = :t and s.session_kind = 'group_class' and s.branch_id = any(cast(:ds as bigint[]))
                           and (s.starts_at at time zone b.timezone)::date between :tu and :den
                           and (:lop = 0 or s.series_id = :lop)
                         order by s.starts_at, s.id""")
                .setParameter("t", n.t()).setParameter("ds", clb.toArray(new Long[0])).setParameter("tu", tu)
                .setParameter("den", den).setParameter("lop", lop == null ? 0L : lop).getResultList();
        List<LopNhomViews.BuoiLop> kq = new ArrayList<>();
        for (Object[] r : rows) kq.add(buoiView(r));
        return kq;
    }

    private static LopNhomViews.BuoiLop buoiView(Object[] r) {
        return new LopNhomViews.BuoiLop(str(r[0]), str(r[1]), (String) r[2], (String) r[3], CaThuNganService.isoMs(r[4]),
                CaThuNganService.isoMs(r[5]), str(r[6]), (String) r[7], str(r[8]), (String) r[9], str(r[10]),
                (String) r[11], ((Number) r[12]).intValue(), ((Number) r[13]).intValue(), (String) r[14]);
    }

    /** Sửa riêng một buổi: giờ, thời lượng, HLV, studio. */
    @Transactional
    public LopNhomViews.BuoiLop suaBuoi(String id, LopNhomViews.SuaBuoi in) {
        Nguoi n = Nguoi.hienTai();
        long sid = idBatBuoc(id);
        Object[] s = khoaBuoi(n, sid);
        long b = ((Number) s[1]).longValue();
        canQuanLy(n, b);
        if (!"scheduled".equals(s[4])) throw ProblemException.conflict("Chỉ sửa được buổi chưa diễn ra.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin sửa.");
        ZoneId z = zone(n.t(), b);
        OffsetDateTime bd = in.batDau() == null ? toOffsetDateTime(s[2]) : LeadFlow.parseTime(in.batDau(), "batDau", z);
        int tl = in.thoiLuongPhut() != null ? in.thoiLuongPhut()
                : (int) java.time.Duration.between(toOffsetDateTime(s[2]), toOffsetDateTime(s[3])).toMinutes();
        if (tl < 15 || tl > 240) throw ProblemException.field(400, "Thời lượng không hợp lệ.", "thoiLuongPhut", "Từ 15 đến 240 phút.");
        if (bd.isBefore(OffsetDateTime.now())) throw ProblemException.field(400, "Giờ đã qua.", "batDau", "Chọn giờ trong tương lai.");
        Long hlv = in.hlvId() == null ? (s[5] == null ? null : ((Number) s[5]).longValue()) : LeadFlow.parseIdOrNull(in.hlvId());
        Long studio = in.studioId() == null ? (s[6] == null ? null : ((Number) s[6]).longValue()) : LeadFlow.parseIdOrNull(in.studioId());
        if (studio != null) checkSessionStudio(n, b, studio, s[6] == null ? null : ((Number) s[6]).longValue(), ((Number) s[7]).intValue());
        // Chỉ kiểm khi đổi HLV: form luôn gửi lại HLV hiện tại, buổi cũ của người không còn là HLV vẫn sửa giờ được.
        if (hlv != null && (s[5] == null || hlv != ((Number) s[5]).longValue())) kiemHlv(n, hlv, b);
        OffsetDateTime kt = bd.plusMinutes(tl);
        kiemTrung(n, b, hlv, studio, bd, kt, 0L, sid);
        em.createNativeQuery("update sessions set starts_at = :bd, ends_at = :kt, space_id = :sp, updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("bd", bd).setParameter("kt", kt).setParameter("sp", studio).setParameter("t", n.t())
                .setParameter("id", sid).executeUpdate();
        if (hlv != null) {
            em.createNativeQuery("update session_staff set employee_id = :e, updated_at = now() where tenant_id = :t and session_id = :s")
                    .setParameter("e", hlv).setParameter("t", n.t()).setParameter("s", sid).executeUpdate();
        }
        auditService.log("Session", sid, "UPDATE", Map.of("batDau", String.valueOf(s[2])), Map.of("batDau", bd.toString()), b);
        return motBuoi(n, sid);
    }

    /**
     * The studio of a single session must belong to the club. Moving to another studio also requires it to be
     * active and large enough for the session's max size.
     */
    private void checkSessionStudio(Nguoi n, long branch, long studio, Long current, int size) {
        List<?> r = em.createNativeQuery("select capacity, is_active from spaces where tenant_id = :t and id = :id and branch_id = :b")
                .setParameter("t", n.t()).setParameter("id", studio).setParameter("b", branch).getResultList();
        if (r.isEmpty()) throw ProblemException.field(400, "Studio không thuộc CLB.", "studioId", "Chọn studio của CLB này.");
        if (current != null && current == studio) return;
        Object[] x = (Object[]) r.getFirst();
        if (!Boolean.TRUE.equals(x[1])) {
            throw ProblemException.field(409, "Studio đã ngừng.", "studioId", "Chọn studio đang dùng.");
        }
        int capacity = ((Number) x[0]).intValue();
        if (size > capacity) {
            throw ProblemException.field(409, "Sĩ số vượt sức chứa studio.", "studioId",
                    "Buổi có sĩ số tối đa " + size + ", studio này chỉ chứa " + capacity + ".");
        }
    }

    /** CLS-05: huỷ một buổi, bắt buộc lý do. */
    @Transactional
    public LopNhomViews.BuoiLop huyBuoi(String id, LopNhomViews.LyDo in) {
        Nguoi n = Nguoi.hienTai();
        long sid = idBatBuoc(id);
        Object[] s = khoaBuoi(n, sid);
        long b = ((Number) s[1]).longValue();
        canQuanLy(n, b);
        if (!"scheduled".equals(s[4])) throw ProblemException.conflict("Buổi không ở trạng thái huỷ được (CLASS_CANNOT_CANCEL).");
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null) throw ProblemException.field(400, "Ghi lý do.", "lyDo", "Ghi lý do huỷ buổi.");
        em.createNativeQuery("update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("ly", lyDo).setParameter("t", n.t()).setParameter("id", sid).executeUpdate();
        auditService.log("Session", sid, "CANCEL", null, Map.of("lyDo", lyDo), b);
        return motBuoi(n, sid);
    }

    /** Native queries return timestamptz as Instant (Hibernate 7) or OffsetDateTime depending on the driver path. */
    private static OffsetDateTime toOffsetDateTime(Object value) {
        return value instanceof java.time.Instant i ? i.atOffset(java.time.ZoneOffset.UTC) : (OffsetDateTime) value;
    }

    private Object[] khoaBuoi(Nguoi n, long sid) {
        List<?> r = em.createNativeQuery("""
                        select s.id, s.branch_id, s.starts_at, s.ends_at, s.status,
                               (select ss.employee_id from session_staff ss where ss.session_id = s.id order by ss.id limit 1), s.space_id, s.capacity
                          from sessions s where s.tenant_id = :t and s.id = :id and s.session_kind = 'group_class' for update""")
                .setParameter("t", n.t()).setParameter("id", sid).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi lớp.");
        return (Object[]) r.getFirst();
    }

    private LopNhomViews.BuoiLop motBuoi(Nguoi n, long sid) {
        em.flush();
        Object[] r = (Object[]) em.createNativeQuery("""
                        select s.id, s.series_id, s.name, cc.name, cast(floor(extract(epoch from s.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from s.ends_at) * 1000) as bigint), e.id, e.full_name, s.space_id, sp.name,
                               s.branch_id, s.status, s.capacity,
                               (select count(*) from class_registrations r where r.tenant_id = s.tenant_id
                                  and r.series_id = s.series_id and r.status = 'registered'
                                  and (r.session_id is null or r.session_id = s.id)),
                               s.cancellation_reason
                          from sessions s
                          left join class_series cs on cs.id = s.series_id
                          left join class_categories cc on cc.id = cs.category_id
                          left join spaces sp on sp.id = s.space_id
                          left join lateral (select e2.id, e2.full_name from session_staff ss join employees e2 on e2.id = ss.employee_id
                                              where ss.session_id = s.id order by ss.id limit 1) e on true
                         where s.tenant_id = :t and s.id = :id""")
                .setParameter("t", n.t()).setParameter("id", sid).getSingleResult();
        return buoiView(r);
    }

    /* ════════════════════════ Đăng ký ════════════════════════ */

    /* Gói hội viên (gym / class / gym_class) đang hiệu lực tại CLB — chưa xét có quyền học lớp hay không. */
    private static final String SQL_GOI_CON_HAN = """
            select distinct on (c.id) c.id, c.full_name, c.phone, c.customer_code, m.id, m.membership_no, pr.name,
                   cast(floor(extract(epoch from m.valid_until) * 1000) as bigint)
              from memberships m
              join order_items oi on oi.id = m.order_item_id
              join orders o on o.id = oi.order_id
              join product_versions pv on pv.id = oi.product_version_id
              join products pr on pr.id = pv.product_id
              join membership_participants mp on mp.membership_id = m.id and (mp.valid_until is null or mp.valid_until > now())
              join customers c on c.id = coalesce(mp.customer_id, o.customer_id) and c.archived_at is null
             where m.tenant_id = :t and m.status = 'active' and pr.product_type = 'membership'
               and (m.valid_until is null or m.valid_until > now())
               and (o.branch_id = :b or exists (select 1 from membership_branch_access mba
                                                 where mba.membership_id = m.id and mba.branch_id = :b))
            """;

    /* RV-Q108: chỉ gói có quyền lợi lớp nhóm (usage_kind 'class' — loại hình class / gym_class) mới đăng ký
       lớp được; gói chỉ Gym chỉ có 'access'. Gói PT không phải gói hội viên nên đã bị loại ở trên. */
    private static final String SQL_GOI_HOP_LE = SQL_GOI_CON_HAN + """
               and exists (select 1 from membership_entitlements e
                            where e.tenant_id = m.tenant_id and e.membership_id = m.id and e.usage_kind = 'class'
                              and (e.participant_id is null or e.participant_id = mp.id))
            """;

    /** Hội viên đủ điều kiện đăng ký lớp ở CLB (tìm theo tên / SĐT / mã). */
    @Transactional(readOnly = true)
    public List<LopNhomViews.HoiVienChon> hoiVienHopLe(String locationId, String q) {
        Nguoi n = Nguoi.hienTai();
        long b = CaThuNganService.idBatBuoc(locationId, "locationId");
        if (!co(n, b, QUYEN_DK) && !co(n, b, QUYEN_QL)) throw new ProblemException(403, "Bạn không có quyền đăng ký lớp ở CLB này.");
        String tim = LeadFlow.trimToNull(q);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SQL_GOI_HOP_LE + """
                   and (:q = '' or vfl_fold(c.full_name) like vfl_fold(:tim) or coalesce(c.phone, '') ilike :tim or c.customer_code ilike :tim)
                 order by c.id, m.valid_until desc nulls first limit 50""")
                .setParameter("t", n.t()).setParameter("b", b).setParameter("q", tim == null ? "" : tim)
                .setParameter("tim", "%" + (tim == null ? "" : tim) + "%").getResultList();
        List<LopNhomViews.HoiVienChon> kq = new ArrayList<>();
        for (Object[] r : rows) {
            kq.add(new LopNhomViews.HoiVienChon(str(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[5],
                    (String) r[6], CaThuNganService.isoMs(r[7])));
        }
        return kq;
    }

    /** Các CLB (trong phạm vi người gọi) mà khách này đủ điều kiện học lớp nhóm. */
    @Transactional(readOnly = true)
    public List<Long> clbHocDuoc(long khachId) {
        Nguoi n = Nguoi.hienTai();
        return clbXem(n, null).stream()
                .filter(b -> !em.createNativeQuery(SQL_GOI_HOP_LE + " and c.id = :c")
                        .setParameter("t", n.t()).setParameter("b", b).setParameter("c", khachId)
                        .setMaxResults(1).getResultList().isEmpty())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LopNhomViews.DangKy> dangKy(String lopId) {
        Nguoi n = Nguoi.hienTai();
        long ma = idBatBuoc(lopId);
        Object[] l = motLop(n, ma);
        if (!xemDuoc(n, ((Number) l[4]).longValue())) throw ProblemException.notFound("Không tìm thấy lớp.");
        return docDangKy(n, ma, 0L, null);
    }

    /** Học viên của một buổi: đăng ký cả khoá và đăng ký riêng buổi này. */
    @Transactional(readOnly = true)
    public List<LopNhomViews.DangKy> dangKyBuoi(String buoiId) {
        Nguoi n = Nguoi.hienTai();
        long sid = idBatBuoc(buoiId);
        Object[] s = buoiDeDangKy(n, sid);
        if (!xemDuoc(n, ((Number) s[1]).longValue())) throw ProblemException.notFound("Không tìm thấy buổi lớp.");
        return docDangKy(n, ((Number) s[0]).longValue(), sid, null);
    }

    /** Đăng ký riêng một buổi (V66): cùng điều kiện gói như đăng ký cả khoá, sĩ số tính theo buổi. */
    @Transactional
    public LopNhomViews.DangKy taoDangKyBuoi(String buoiId, LopNhomViews.TaoDangKy in) {
        Nguoi n = Nguoi.hienTai();
        long sid = idBatBuoc(buoiId);
        long lopId = ((Number) buoiDeDangKy(n, sid)[0]).longValue();
        khoaLop(n, lopId);
        em.createNativeQuery("select id from sessions where tenant_id = :t and id = :id for update")
                .setParameter("t", n.t()).setParameter("id", sid).getResultList();
        Object[] s = buoiDeDangKy(n, sid);
        long b = ((Number) s[1]).longValue();
        canDangKy(n, b);
        long batDau = ((Number) s[3]).longValue();
        if (!"scheduled".equals(s[2]) || batDau <= System.currentTimeMillis()) {
            throw ProblemException.conflict("Buổi đã bắt đầu hoặc đã huỷ, không đăng ký được.");
        }
        Long khach = khachBatBuoc(in);
        List<?> daCo = em.createNativeQuery("""
                        select session_id from class_registrations where tenant_id = :t and series_id = :s and customer_id = :c
                           and status = 'registered' and (session_id is null or session_id = :b)""")
                .setParameter("t", n.t()).setParameter("s", lopId).setParameter("c", khach).setParameter("b", sid).getResultList();
        if (!daCo.isEmpty()) {
            throw ProblemException.conflict(daCo.getFirst() == null ? "Hội viên đã đăng ký cả khoá lớp này."
                    : "Hội viên đã đăng ký buổi này.");
        }
        Object[] goi = goiHopLe(n, b, khach);
        if (goi[7] != null && ((Number) goi[7]).longValue() <= batDau) {
            throw ProblemException.field(409, "Không đủ điều kiện (NOT_ELIGIBLE).", "khachId", "Gói hội viên hết hạn trước ngày học.");
        }
        int siSo = ((Number) s[4]).intValue();
        long daDangKy = ((Number) em.createNativeQuery("""
                        select count(*) from class_registrations where tenant_id = :t and series_id = :s and status = 'registered'
                           and (session_id is null or session_id = :b)""")
                .setParameter("t", n.t()).setParameter("s", lopId).setParameter("b", sid).getSingleResult()).longValue();
        if (daDangKy >= siSo) throw ProblemException.conflict("Buổi đã đủ " + siSo + " học viên (CLASS_FULL).");
        long id = ghiDangKy(n, lopId, sid, khach, ((Number) goi[4]).longValue(), b);
        return docDangKy(n, lopId, sid, id).getFirst();
    }

    /** Đăng ký hội viên vào lớp: gói hội viên có lớp nhóm đang hiệu lực tại CLB; còn chỗ; lớp chưa kết thúc / chưa ngừng. */
    @Transactional
    public LopNhomViews.DangKy taoDangKy(String lopId, LopNhomViews.TaoDangKy in) {
        Nguoi n = Nguoi.hienTai();
        long ma = idBatBuoc(lopId);
        khoaLop(n, ma);
        LopNhomViews.Lop l = lop(motLop(n, ma));
        long b = Long.parseLong(l.locationId());
        canDangKy(n, b);
        if ("ngung".equals(l.trangThai()) || "da-ket-thuc".equals(l.trangThai())) {
            throw ProblemException.conflict("Lớp đã " + ("ngung".equals(l.trangThai()) ? "ngừng" : "kết thúc") + ", không đăng ký được.");
        }
        Long khach = khachBatBuoc(in);
        if (!em.createNativeQuery("""
                        select 1 from class_registrations where tenant_id = :t and series_id = :s and customer_id = :c
                           and status = 'registered' and session_id is null""")
                .setParameter("t", n.t()).setParameter("s", ma).setParameter("c", khach).getResultList().isEmpty()) {
            throw ProblemException.conflict("Hội viên đã đăng ký lớp này.");
        }
        Object[] goi = goiHopLe(n, b, khach);
        /* Không tính đăng ký lẻ của chính người này: chúng được thay bằng đăng ký cả khoá. */
        if (l.soDangKy() + leNhieuNhat(n, ma, khach) >= l.siSoToiDa()) {
            throw ProblemException.conflict("Lớp đã đủ " + l.siSoToiDa() + " học viên (CLASS_FULL).");
        }
        em.createNativeQuery("""
                        update class_registrations r set status = 'cancelled', cancelled_by = :u, cancelled_at = now(),
                               cancel_reason = 'Chuyển sang đăng ký cả khoá', updated_at = now()
                          from sessions s
                         where r.tenant_id = :t and r.series_id = :s and r.customer_id = :c and r.status = 'registered'
                           and s.id = r.session_id and s.starts_at > now()""")
                .setParameter("u", n.u()).setParameter("t", n.t()).setParameter("s", ma).setParameter("c", khach).executeUpdate();
        long id = ghiDangKy(n, ma, null, khach, ((Number) goi[4]).longValue(), b);
        return docDangKy(n, ma, 0L, id).getFirst();
    }

    /** Khoá dòng lớp: hai người cùng giành chỗ cuối thì chỉ một người được (CLS-03). */
    private void khoaLop(Nguoi n, long lopId) {
        em.createNativeQuery("select id from class_series where tenant_id = :t and id = :id for update")
                .setParameter("t", n.t()).setParameter("id", lopId).getResultList();
    }

    private void canDangKy(Nguoi n, long b) {
        if (!co(n, b, QUYEN_DK) && !co(n, b, QUYEN_QL)) throw new ProblemException(403, "Bạn không có quyền đăng ký lớp ở CLB này.");
    }

    private static Long khachBatBuoc(LopNhomViews.TaoDangKy in) {
        Long khach = in == null ? null : LeadFlow.parseIdOrNull(in.khachId());
        if (khach == null) throw ProblemException.field(400, "Chọn hội viên.", "khachId", "Chọn hội viên.");
        return khach;
    }

    /** Dòng gói hội viên đủ điều kiện học lớp (cột 4 = membership_id, cột 7 = hạn, ms); không có thì NOT_ELIGIBLE. */
    private Object[] goiHopLe(Nguoi n, long b, long khach) {
        @SuppressWarnings("unchecked")
        List<Object[]> goi = em.createNativeQuery(SQL_GOI_HOP_LE + " and c.id = :c order by c.id, m.valid_until desc nulls first")
                .setParameter("t", n.t()).setParameter("b", b).setParameter("c", khach).getResultList();
        if (goi.isEmpty()) {
            boolean chiGym = !em.createNativeQuery(SQL_GOI_CON_HAN + " and c.id = :c")
                    .setParameter("t", n.t()).setParameter("b", b).setParameter("c", khach).getResultList().isEmpty();
            throw ProblemException.field(409, "Không đủ điều kiện (NOT_ELIGIBLE).", "khachId", chiGym
                    ? "Gói hội viên của khách chỉ có Gym, không gồm lớp nhóm."
                    : "Khách không có gói hội viên đang hiệu lực dùng được tại CLB này.");
        }
        return goi.getFirst();
    }

    /** Số đăng ký lẻ nhiều nhất trong các buổi sắp tới của lớp, bỏ qua khách {@code truKhach}. */
    private int leNhieuNhat(Nguoi n, long lopId, long truKhach) {
        return ((Number) em.createNativeQuery("""
                        select coalesce(max(so), 0) from (
                            select count(*) as so from class_registrations r join sessions s on s.id = r.session_id
                             where r.tenant_id = :t and r.series_id = :s and r.status = 'registered' and r.customer_id <> :c
                               and s.status = 'scheduled' and s.starts_at > now()
                             group by r.session_id) z""")
                .setParameter("t", n.t()).setParameter("s", lopId).setParameter("c", truKhach).getSingleResult()).intValue();
    }

    private long ghiDangKy(Nguoi n, long lopId, Long buoiId, long khach, long goi, long b) {
        long id = ((Number) em.createNativeQuery("""
                        insert into class_registrations (tenant_id, series_id, session_id, customer_id, membership_id, status, registered_by)
                        values (:t, :s, nullif(:b, 0), :c, :m, 'registered', :u) returning id""")
                .setParameter("t", n.t()).setParameter("s", lopId).setParameter("b", buoiId == null ? 0L : buoiId)
                .setParameter("c", khach).setParameter("m", goi).setParameter("u", n.u()).getSingleResult()).longValue();
        auditService.log("ClassRegistration", id, "CREATE", null,
                Map.of("lop", lopId, "khach", khach, "buoi", buoiId == null ? "cả khoá" : buoiId), b);
        return id;
    }

    /** {series_id, branch_id, status, bắt đầu (ms), sĩ số} của một buổi lớp; lớp đã ngừng thì buổi tương lai đã huỷ sẵn. */
    private Object[] buoiDeDangKy(Nguoi n, long sid) {
        List<?> r = em.createNativeQuery("""
                        select series_id, branch_id, status, cast(floor(extract(epoch from starts_at) * 1000) as bigint), capacity
                          from sessions where tenant_id = :t and id = :id and session_kind = 'group_class' and series_id is not null""")
                .setParameter("t", n.t()).setParameter("id", sid).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi lớp.");
        return (Object[]) r.getFirst();
    }

    @Transactional
    public LopNhomViews.DangKy huyDangKy(String id, LopNhomViews.LyDo in) {
        Nguoi n = Nguoi.hienTai();
        long ma = idBatBuoc(id);
        List<?> r = em.createNativeQuery("""
                        select r.series_id, cs.branch_id, r.status from class_registrations r
                          join class_series cs on cs.id = r.series_id
                         where r.tenant_id = :t and r.id = :id for update of r""")
                .setParameter("t", n.t()).setParameter("id", ma).getResultList();
        if (r.isEmpty()) throw ProblemException.notFound("Không tìm thấy đăng ký.");
        Object[] x = (Object[]) r.getFirst();
        long b = ((Number) x[1]).longValue();
        if (!co(n, b, QUYEN_DK) && !co(n, b, QUYEN_QL)) throw new ProblemException(403, "Bạn không có quyền huỷ đăng ký lớp ở CLB này.");
        if (!"registered".equals(x[2])) throw ProblemException.conflict("Đăng ký đã huỷ.");
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        em.createNativeQuery("""
                        update class_registrations set status = 'cancelled', cancelled_by = :u, cancelled_at = now(),
                               cancel_reason = :ly, updated_at = now() where tenant_id = :t and id = :id""")
                .setParameter("u", n.u()).setParameter("ly", lyDo).setParameter("t", n.t()).setParameter("id", ma).executeUpdate();
        auditService.log("ClassRegistration", ma, "CANCEL", null, Map.of("lyDo", lyDo == null ? "" : lyDo), b);
        return docDangKy(n, ((Number) x[0]).longValue(), 0L, ma).getFirst();
    }

    /** {@code chiId} khác null: đúng một đăng ký. Không thì theo buổi ({@code buoi} khác 0) hoặc đăng ký cả khoá. */
    private List<LopNhomViews.DangKy> docDangKy(Nguoi n, long lop, long buoi, Long chiId) {
        em.flush();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select r.id, r.series_id, c.id, c.full_name, c.phone, c.customer_code, m.membership_no,
                               cast(floor(extract(epoch from m.valid_until) * 1000) as bigint), r.status,
                               cast(floor(extract(epoch from r.registered_at) * 1000) as bigint), coalesce(e.full_name, u.login),
                               cast(floor(extract(epoch from r.cancelled_at) * 1000) as bigint), r.cancel_reason, r.session_id
                          from class_registrations r
                          join customers c on c.id = r.customer_id
                          left join memberships m on m.id = r.membership_id
                          left join users u on u.id = r.registered_by
                          left join employees e on e.id = u.employee_id
                         where r.tenant_id = :t and r.series_id = :s
                           and (r.id = :id or (:id = 0 and (r.session_id is null or r.session_id = :b)))
                         order by (r.status = 'registered') desc, r.registered_at""")
                .setParameter("t", n.t()).setParameter("s", lop).setParameter("id", chiId == null ? 0L : chiId).setParameter("b", buoi).getResultList();
        List<LopNhomViews.DangKy> kq = new ArrayList<>();
        for (Object[] r : rows) {
            kq.add(new LopNhomViews.DangKy(str(r[0]), str(r[1]), str(r[2]), (String) r[3], (String) r[4], (String) r[5],
                    (String) r[6], CaThuNganService.isoMs(r[7]), (String) r[8], CaThuNganService.isoMs(r[9]),
                    (String) r[10], CaThuNganService.isoMs(r[11]), (String) r[12], str(r[13])));
        }
        return kq;
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    /** Dịch vụ "Lớp nhóm" của tenant (class_series.service_type_id bắt buộc) — tạo nếu chưa có. */
    private long dichVuLop(long t) {
        List<?> r = em.createNativeQuery("select id from service_types where tenant_id = :t and code = :c")
                .setParameter("t", t).setParameter("c", MA_DICH_VU).getResultList();
        if (!r.isEmpty()) return ((Number) r.getFirst()).longValue();
        return ((Number) em.createNativeQuery("insert into service_types (tenant_id, code, name) values (:t, :c, 'Lớp nhóm') returning id")
                .setParameter("t", t).setParameter("c", MA_DICH_VU).getSingleResult()).longValue();
    }

    static String rrule(TreeSet<Integer> thu) {
        List<String> d = new ArrayList<>();
        for (Integer x : thu) d.add(BYDAY[x - 1]);
        return "FREQ=WEEKLY;BYDAY=" + String.join(",", d);
    }

    static List<Integer> docThu(String rrule) {
        List<Integer> kq = new ArrayList<>();
        if (rrule == null) return kq;
        int i = rrule.indexOf("BYDAY=");
        if (i < 0) return kq;
        String ds = rrule.substring(i + 6).split(";")[0];
        for (String s : ds.split(",")) {
            for (int k = 0; k < BYDAY.length; k++) if (BYDAY[k].equals(s.trim())) kq.add(k + 1);
        }
        return kq;
    }

    private ZoneId zone(long t, long b) {
        Object z = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", t).setParameter("b", b).getSingleResult();
        try {
            return ZoneId.of(String.valueOf(z));
        } catch (RuntimeException e) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    private static LocalDate ngay(String s) {
        String x = LeadFlow.trimToNull(s);
        if (x == null) return null;
        try {
            return LocalDate.parse(x.length() > 10 ? x.substring(0, 10) : x);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static long idBatBuoc(String id) {
        Long v = LeadFlow.parseIdOrNull(id);
        if (v == null) throw ProblemException.notFound("Không tìm thấy.");
        return v;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(((Number) o).longValue());
    }

    private static LocalDate ngayCua(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date sd) return sd.toLocalDate();
        return LocalDate.parse(String.valueOf(o).substring(0, 10));
    }
}
