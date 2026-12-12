package vn.vfl.crm.service.crm.lead;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.booking.Booking;
import vn.vfl.crm.entity.booking.ConsultationAppointment;
import vn.vfl.crm.entity.booking.SessionStaff;
import vn.vfl.crm.entity.customer.ClubVisit;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.customer.LeadActivity;
import vn.vfl.crm.entity.customer.LeadOwnerHistory;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.LeadStageHistory;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static vn.vfl.crm.service.crm.lead.LeadFlow.iso;
import static vn.vfl.crm.service.crm.lead.LeadFlow.str;

/**
 * Các API đọc của màn Khách tiềm năng (GET /api/v1/lead/...).
 *
 * Lọc, sắp xếp, phân trang và đếm phễu chạy bằng SQL (kể cả "Hẹn hôm nay" và
 * "Lệch dữ liệu", dựng lại theo v_lead_funnel). Bằng chứng từng stage (lịch hẹn,
 * lượt đến, buổi tập thử, hợp đồng, hội viên) nạp theo lô cho các lead của trang.
 *
 * "Bản ghi mới nhất" của một lead = id lớn nhất — service ghi và view dùng chung quy ước.
 *
 * Lead chưa gắn CLB (branch_id NULL) là pool chung: ai trong tenant cũng thấy, và hiện
 * ở mọi bộ lọc CLB. Lead chỉ gắn CLB khi chốt hợp đồng.
 */
@Service
public class LeadQueryService {

    static final String READ = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') "
            + "or hasAnyAuthority('LEAD_VIEW','LEAD_VIEW_ASSIGNED','LEAD_VIEW_ALL')";

    private static final int IN_CHUNK = 1000;

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadEventLog eventLog;
    private final ObjectMapper objectMapper;
    private final LeadDanhMucHoSo danhMucHoSo;
    private final LeadHoSoMoRong hoSoMoRong;

    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    @org.springframework.beans.factory.annotation.Autowired
    private ParqGate parqGate;

    public LeadQueryService(LeadActorResolver actors, LeadEventLog eventLog, ObjectMapper objectMapper,
                            LeadDanhMucHoSo danhMucHoSo, LeadHoSoMoRong hoSoMoRong,
                            vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach) {
        this.hoSoKhach = hoSoKhach;
        this.actors = actors;
        this.eventLog = eventLog;
        this.objectMapper = objectMapper;
        this.danhMucHoSo = danhMucHoSo;
        this.hoSoMoRong = hoSoMoRong;
    }

    public record ListParams(int page, int pageSize, String search, String sort, String buoc,
                             String maNguon, String saleId, String locNhanh, String locationId,
                             String tuNgay, String denNgay) {}

    /* ════════════════════════ Danh sách & phễu ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public LeadViews.Paged<LeadViews.LeadTomTat> list(ListParams p) {
        LeadActorResolver.Actor actor = actors.current();
        int page = Math.max(1, p.page());
        int size = Math.min(Math.max(1, p.pageSize()), 200);

        SqlFilter f = baseFilter(actor, p.search(), p.maNguon(), p.saleId(), p.locationId(),
                p.tuNgay(), p.denNgay());
        List<String> stages = LeadFlow.stagesCuaBuoc(p.buoc());
        if (stages != null) {
            f.and("l.stage in (:stages)").param("stages", stages);
        }
        if ("mbs".equals(p.buoc())) {
            f.and(SQL_IS_MEMBER);
        }
        if (p.locNhanh() != null && !p.locNhanh().isBlank()) {
            f.and(locNhanhSql(p.locNhanh()));
        }

        Query count = em.createNativeQuery("select count(*) " + FROM + f.where());
        f.bind(count);
        long total = ((Number) count.getSingleResult()).longValue();

        Query idsQ = em.createNativeQuery("select l.id " + FROM + f.where() + orderBy(p.sort()));
        f.bind(idsQ);
        idsQ.setFirstResult((page - 1) * size);
        idsQ.setMaxResults(size);
        List<Long> ids = longs(idsQ.getResultList());

        int totalPages = (int) Math.max(1, (total + size - 1) / size);
        return new LeadViews.Paged<>(toViews(actor, ids), page, size, total, totalPages);
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public LeadViews.PheuLead pheu(String search, String maNguon, String saleId, String locationId,
                                   String tuNgay, String denNgay) {
        LeadActorResolver.Actor actor = actors.current();
        SqlFilter f = baseFilter(actor, search, maNguon, saleId, locationId, tuNgay, denNgay);

        Map<String, Long> theoStage = new LinkedHashMap<>();
        LeadFlow.STAGES.forEach(s -> theoStage.put(s, 0L));
        Query byStage = em.createNativeQuery("select l.stage, count(*) " + FROM + f.where() + " group by l.stage");
        f.bind(byStage);
        for (Object row : byStage.getResultList()) {
            Object[] r = (Object[]) row;
            theoStage.put((String) r[0], ((Number) r[1]).longValue());
        }

        Query nguonQ = em.createNativeQuery("select s.code, s.name, count(*) " + FROM + f.where()
                + " and s.id is not null group by s.code, s.name order by count(*) desc, s.code");
        f.bind(nguonQ);
        List<LeadViews.NguonDem> theoNguon = new ArrayList<>();
        for (Object row : nguonQ.getResultList()) {
            Object[] r = (Object[]) row;
            theoNguon.add(new LeadViews.NguonDem((String) r[0], (String) r[1], ((Number) r[2]).longValue()));
        }

        StringBuilder sums = new StringBuilder("select sum(case when l.stage = 'won' and " + SQL_IS_MEMBER
                + " then 1 else 0 end)");
        for (String k : LeadFlow.LOC_NHANH) {
            sums.append(", sum(case when ").append(locNhanhSql(k)).append(" then 1 else 0 end)");
        }
        Query sumQ = em.createNativeQuery(sums + " " + FROM + f.where());
        f.bind(sumQ);
        Object[] r = (Object[]) sumQ.getSingleResult();
        long daVeMbs = num(r[0]);
        Map<String, Long> locNhanh = new LinkedHashMap<>();
        for (int i = 0; i < LeadFlow.LOC_NHANH.size(); i++) {
            locNhanh.put(LeadFlow.LOC_NHANH.get(i), num(r[i + 1]));
        }
        return new LeadViews.PheuLead(theoStage, daVeMbs, theoNguon, locNhanh);
    }

    private static final String FROM = "from leads l "
            + "join customers c on c.id = l.customer_id "
            + "left join branches b on b.id = l.branch_id "
            + "left join lead_sources s on s.id = l.source_id ";

    private static final String SQL_OPEN = "l.stage not in ('won','lost')";

    /** Múi giờ để so "hôm nay": CLB của lead, chưa có CLB thì giờ Việt Nam. */
    private static final String SQL_TZ = "coalesce(b.timezone, '" + LeadFlow.MUI_GIO_MAC_DINH + "')";

    private static final String SQL_IS_MEMBER = "exists (select 1 from members m "
            + "where m.tenant_id = l.tenant_id and m.customer_id = l.customer_id)";

    private static final String SQL_LATEST_APPT = "(select max(a2.id) from consultation_appointments a2 where a2.lead_id = l.id)";
    private static final String SQL_LATEST_TRIAL = "(select max(b2.id) from bookings b2 where b2.lead_id = l.id and b2.is_trial)";

    /** Điều kiện SQL của một bộ lọc nhanh — bản SQL của flow.ts khopLocNhanh. */
    public static String locNhanhSql(String key) {
        return switch (key) {
            case "chua-co-so" -> "(" + SQL_OPEN + " and coalesce(c.has_phone, false) = false)";
            case "chua-giao-sale" -> "(" + SQL_OPEN + " and l.assigned_sale_id is null)";
            case "qua-han" -> "(" + SQL_OPEN + " and l.next_follow_up_at < now())";
            /* Hẹn / buổi thử hôm nay của lead đang mở, ở BẤT KỲ giai đoạn nào: lead đã qua Đã hẹn
               vẫn đặt thêm lịch được (BR-41 chỉ tiến, giai đoạn giữ nguyên). */
            case "hen-hom-nay" -> "(" + SQL_OPEN + " and ("
                    + "exists (select 1 from consultation_appointments a "
                    + "  where a.id = " + SQL_LATEST_APPT + " and a.status = 'scheduled' "
                    + "  and cast(a.starts_at at time zone " + SQL_TZ + " as date) = cast(now() at time zone " + SQL_TZ + " as date))"
                    + " or exists (select 1 from bookings bk "
                    + "  join sessions ss on ss.id = bk.session_id "
                    + "  where bk.id = " + SQL_LATEST_TRIAL + " and bk.status in ('pending','confirmed') "
                    + "  and cast(ss.starts_at at time zone " + SQL_TZ + " as date) = cast(now() at time zone " + SQL_TZ + " as date))"
                    + "))";
            case "lech-du-lieu" -> "("
                    + "(l.stage = 'appointment' and not exists (select 1 from consultation_appointments a where a.lead_id = l.id))"
                    + " or (l.stage = 'visited' and not exists (select 1 from club_visits v where v.lead_id = l.id))"
                    + " or (l.stage = 'trial' and not exists "
                    + "   (select 1 from bookings bk where bk.lead_id = l.id and bk.is_trial))"
                    + " or (l.stage = 'won' and (l.won_order_id is null or not " + SQL_IS_MEMBER + "))"
                    + " or (l.stage = 'lost' and coalesce(btrim(l.lost_reason), '') = '')"
                    + ")";
            default -> throw ProblemException.badRequest("Bộ lọc nhanh không hợp lệ.");
        };
    }

    private static String orderBy(String sort) {
        String s = sort == null ? "-capNhatLuc" : sort;
        return switch (s) {
            case "henChamSocLuc" -> " order by l.next_follow_up_at asc nulls last, l.id desc";
            case "-taoLuc" -> " order by l.created_at desc, l.id desc";
            case "stage" -> " order by case l.stage when 'new' then 0 when 'assigned' then 1 when 'contacted' then 2 "
                    + "when 'appointment' then 3 when 'visited' then 4 when 'trial' then 5 when 'consulting' then 6 "
                    + "when 'won' then 7 else 8 end, l.updated_at desc, l.id desc";
            default -> " order by l.updated_at desc, l.id desc";
        };
    }

    private SqlFilter baseFilter(LeadActorResolver.Actor actor, String search, String maNguon,
                                 String saleId, String locationId, String tuNgay, String denNgay) {
        SqlFilter f = new SqlFilter();
        f.and("l.tenant_id = :t").param("t", actor.tenantId());

        /* Khoảng NGÀY TẠO lead, hai đầu tính cả, theo giờ Việt Nam (lead chưa gắn CLB
           nên không lấy múi giờ CLB được). */
        LocalDate tu = ngayLoc(tuNgay, "tuNgay");
        LocalDate den = ngayLoc(denNgay, "denNgay");
        if (tu != null && den != null && tu.isAfter(den)) {
            throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "denNgay",
                    "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        ZoneId vn = ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        if (tu != null) {
            f.and("l.created_at >= :taoTu").param("taoTu", tu.atStartOfDay(vn).toOffsetDateTime());
        }
        if (den != null) {
            f.and("l.created_at < :taoDen").param("taoDen", den.plusDays(1).atStartOfDay(vn).toOffsetDateTime());
        }

        Set<Long> scope = actor.branchScope();
        if (scope != null) {
            if (scope.isEmpty()) f.and("1 = 0");
            else f.and("(l.branch_id is null or l.branch_id in (:scope))").param("scope", scope);
        }
        /* Tầm "chỉ lead của mình" (LEAD_VIEW_ASSIGNED): ở CLB không có quyền xem cả CLB, chỉ lấy
           lead giao cho chính người này. Cùng luật với Actor.thayLead — danh sách và chi tiết
           không được trả lời hai câu khác nhau. */
        if (!actor.xemCaTenant()) {
            Long me = actor.employee() == null ? null : actor.employee().getId();
            boolean coClbXemCa = !actor.xemCaClb().isEmpty();
            if (me == null && !coClbXemCa) {
                f.and("1 = 0");
            } else if (me == null) {
                f.and("l.branch_id in (:xemCa)").param("xemCa", actor.xemCaClb());
            } else if (!coClbXemCa) {
                f.and("l.assigned_sale_id = :me").param("me", me);
            } else {
                f.and("(l.branch_id in (:xemCa) or l.assigned_sale_id = :me)")
                        .param("xemCa", actor.xemCaClb()).param("me", me);
            }
        }
        if (locationId != null && !locationId.isBlank()) {
            Long loc = LeadFlow.parseIdOrNull(locationId);
            if (loc == null) f.and("1 = 0");
            else f.and("(l.branch_id is null or l.branch_id = :loc)").param("loc", loc);
        }
        if (maNguon != null && !maNguon.isBlank()) {
            f.and("s.code = :src").param("src", maNguon);
        }
        if (saleId != null && !saleId.isBlank()) {
            if (LeadFlow.SALE_CHUA_GIAO.equals(saleId)) {
                f.and("l.assigned_sale_id is null");
            } else {
                Long sale = LeadFlow.parseIdOrNull(saleId);
                if (sale == null) f.and("1 = 0");
                else f.and("l.assigned_sale_id = :sale").param("sale", sale);
            }
        }
        String q = LeadFlow.trimToNull(search);
        if (q != null) {
            String digits = q.replaceAll("\\D", "");
            StringBuilder cond = new StringBuilder("(translate(lower(c.full_name), :vf, :vt) like :qa"
                    + " or lower(c.customer_code) like :qr"
                    + " or lower(coalesce(c.facebook_url, '')) like :qr"
                    + " or coalesce(c.facebook_psid, '') = :qexact");
            f.param("vf", LeadFlow.VI_FROM).param("vt", LeadFlow.VI_TO)
                    .param("qa", "%" + LeadFlow.boDau(q) + "%")
                    .param("qr", "%" + q.toLowerCase() + "%")
                    .param("qexact", q);
            if (digits.length() >= 3) {
                cond.append(" or regexp_replace(coalesce(c.phone, ''), '[^0-9]', '', 'g') like :qd");
                f.param("qd", "%" + digits + "%");
            }
            f.and(cond.append(")").toString());
        }
        return f;
    }

    /** Ngày lọc dạng yyyy-MM-dd; trống = không lọc, sai định dạng = 400. */
    private static LocalDate ngayLoc(String v, String field) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày phải có dạng YYYY-MM-DD.");
        }
    }

    /** Mệnh đề WHERE + tham số cho native query. */
    private static final class SqlFilter {
        private final List<String> parts = new ArrayList<>();
        private final Map<String, Object> params = new LinkedHashMap<>();

        SqlFilter and(String cond) {
            parts.add(cond);
            return this;
        }

        SqlFilter param(String name, Object value) {
            params.put(name, value);
            return this;
        }

        String where() {
            return "where " + String.join(" and ", parts);
        }

        void bind(Query q) {
            params.forEach(q::setParameter);
        }
    }

    /* ════════════════════════ Danh mục & dò khách ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public LeadViews.DanhMucLead danhMuc(String locationId) {
        LeadActorResolver.Actor actor = actors.current();
        Long t = actor.tenantId();
        Long loc = locationId == null || locationId.isBlank() ? null : LeadFlow.parseIdOrNull(locationId);

        List<LeadViews.NguonLead> nguon = em.createQuery(
                        "select s from LeadSource s where s.tenant.id = :t and s.isActive = true order by s.id",
                        LeadSource.class)
                .setParameter("t", t).getResultList().stream()
                .map(LeadQueryService::nguonView).toList();

        List<LeadViews.NguonChiTiet> chiTiet = em.createQuery(
                        "select d from SourceDetail d left join d.source s where d.tenant.id = :t "
                                + "and d.isActive = true and (s is null or s.isActive = true) order by d.id", SourceDetail.class)
                .setParameter("t", t).getResultList().stream()
                .map(LeadQueryService::nguonChiTietView).toList();

        List<LeadViews.DichVu> dichVu = em.createQuery(
                        "select st from ServiceType st where st.tenant.id = :t and st.isActive = true order by st.id",
                        ServiceType.class)
                .setParameter("t", t).getResultList().stream()
                .map(st -> new LeadViews.DichVu(str(st.getId()), st.getName())).toList();

        List<LeadViews.NhanVienRutGon> sale = nhanVien(actor, loc,
                List.of("MANAGER", "LEADER", "STAFF", "SALE"), List.of("SALE", "CS"));
        List<LeadViews.NhanVienRutGon> hlv = nhanVien(actor, loc,
                List.of("COACH", "PT_MANAGER"), List.of("PT", "GIAO_VIEN"));

        return new LeadViews.DanhMucLead(nguon, chiTiet, sale, hlv, nguoiPhuTrach(sale, hlv), dichVu,
                lyDoKhongDangKy(t),
                danhMucHoSo.quanTam(t), danhMucHoSo.mucTieu(t));
    }

    /**
     * People who can own a lead: Sale first, then PT coaches. Someone who is both at the same club
     * is listed once, as Sale.
     */
    static List<LeadViews.NguoiPhuTrach> nguoiPhuTrach(List<LeadViews.NhanVienRutGon> sale,
                                                       List<LeadViews.NhanVienRutGon> hlv) {
        Set<String> seen = new java.util.HashSet<>();
        List<LeadViews.NguoiPhuTrach> out = new java.util.ArrayList<>();
        for (LeadViews.NhanVienRutGon nv : sale) {
            if (seen.add(nv.id() + "@" + nv.locationId())) {
                out.add(new LeadViews.NguoiPhuTrach(nv.id(), nv.hoTen(), nv.vaiTro(), nv.locationId(), "sale"));
            }
        }
        for (LeadViews.NhanVienRutGon nv : hlv) {
            if (seen.add(nv.id() + "@" + nv.locationId())) {
                out.add(new LeadViews.NguoiPhuTrach(nv.id(), nv.hoTen(), nv.vaiTro(), nv.locationId(), "pt"));
            }
        }
        return out;
    }

    /**
     * Nhân viên đang làm (active / on_leave) có vai trò phù hợp tại CLB, từ
     * user_branch_roles và employee_job_roles còn hiệu lực. Mỗi nhân viên một dòng.
     */
    public List<LeadViews.NhanVienRutGon> nhanVien(LeadActorResolver.Actor actor, Long loc,
                                            List<String> appRoles, List<String> jobRoles) {
        StringBuilder sql = new StringBuilder(
                "select e.id, e.full_name, lower(r.code) as vai_tro, ubr.branch_id, 0 as uu_tien "
                        + "from user_branch_roles ubr "
                        + "join users u on u.id = ubr.user_id "
                        + "join employees e on e.id = u.employee_id "
                        + "join app_roles r on r.id = ubr.role_id "
                        + "where ubr.tenant_id = :t and u.is_active = true "
                        + "and e.employment_status in ('active','on_leave') and r.code in (:roles) ");
        StringBuilder job = new StringBuilder(
                "select e.id, e.full_name, case when jr.code in ('PT','GIAO_VIEN') then 'coach' else 'staff' end, "
                        + "ejr.branch_id, 1 "
                        + "from employee_job_roles ejr "
                        + "join employees e on e.id = ejr.employee_id "
                        + "join job_roles jr on jr.id = ejr.job_role_id "
                        + "where ejr.tenant_id = :t and e.employment_status in ('active','on_leave') "
                        + "and jr.code in (:jobs) and ejr.valid_from <= current_date "
                        + "and (ejr.valid_to is null or ejr.valid_to >= current_date) ");
        Set<Long> scope = actor.branchScope();
        if (loc != null) {
            sql.append("and ubr.branch_id = :loc ");
            job.append("and ejr.branch_id = :loc ");
        }
        if (scope != null) {
            if (scope.isEmpty()) return List.of();
            sql.append("and ubr.branch_id in (:scope) ");
            job.append("and ejr.branch_id in (:scope) ");
        }
        Query q = em.createNativeQuery(sql + " union all " + job + " order by 5, 2, 1");
        q.setParameter("t", actor.tenantId());
        q.setParameter("roles", appRoles);
        q.setParameter("jobs", jobRoles);
        if (loc != null) q.setParameter("loc", loc);
        if (scope != null) q.setParameter("scope", scope);

        Map<Long, LeadViews.NhanVienRutGon> byEmployee = new LinkedHashMap<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            long id = ((Number) r[0]).longValue();
            byEmployee.putIfAbsent(id, new LeadViews.NhanVienRutGon(
                    String.valueOf(id), (String) r[1], (String) r[2], String.valueOf(((Number) r[3]).longValue())));
        }
        return byEmployee.values().stream()
                .sorted(Comparator.comparing(LeadViews.NhanVienRutGon::hoTen, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    /** tenants.settings → {"lead": {"lyDoKhongDangKy": [...]}}; không có thì dùng danh sách mặc định. */
    private List<String> lyDoKhongDangKy(Long tenantId) {
        Tenant tenant = em.find(Tenant.class, tenantId);
        if (tenant != null && tenant.getSettings() != null) {
            try {
                JsonNode node = objectMapper.readTree(tenant.getSettings()).path("lead").path("lyDoKhongDangKy");
                if (node.isArray() && !node.isEmpty()) {
                    List<String> out = new ArrayList<>();
                    node.forEach(n -> out.add(n.asText()));
                    return out;
                }
            } catch (Exception ignored) {
                // settings sai định dạng → dùng mặc định
            }
        }
        return LeadFlow.LY_DO_KHONG_DANG_KY_MAC_DINH;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public LeadViews.KetQuaTimKhach timKhach(String soDienThoai, String facebookPsid,
                                             String locationId, String dichVuQuanTamId) {
        LeadActorResolver.Actor actor = actors.current();
        Customer k = findCustomer(actor.tenantId(), LeadFlow.chuanHoaSdt(soDienThoai),
                LeadFlow.trimToNull(facebookPsid), null);
        if (k == null) return null;
        /* SRS 6.4: chỉ lead mở cùng CLB + cùng loại nhu cầu mới chặn tạo lead mới. Màn chưa chọn
           CLB thì báo bất kỳ lead mở nào để người tạo biết. */
        Long clb = LeadFlow.parseIdOrNull(locationId);
        Lead mo = clb == null ? findOpenLead(actor.tenantId(), k.getId())
                : findOpenLead(actor.tenantId(), k.getId(), clb, LeadFlow.parseIdOrNull(dichVuQuanTamId));
        /* SYS-10: khách chưa có hồ sơ / lead / đơn ở CLB của người tra → chỉ họ tên và SĐT che. */
        boolean thay = actor.allLocations() || hoSoKhach.thuocCacClb(actor.tenantId(), k.getId(), actor.branchIds());
        LeadViews.KhachHang kv = thay ? khachView(k) : new LeadViews.KhachHang(str(k.getId()), k.getCustomerCode(),
                k.getFullName(), vn.vfl.crm.service.customer.HoSoKhachService.cheSdt(k.getPhone()), null, null,
                k.getPhone() != null && !k.getPhone().isBlank(), null, null, null);
        return new LeadViews.KetQuaTimKhach(kv, !thay, mo == null ? null
                : new LeadViews.LeadDangMo(str(mo.getId()), mo.getStage(),
                        mo.getBranch() == null ? null : mo.getBranch().getName()));
    }

    /** Khách (chưa lưu trữ) trùng SĐT hoặc PSID, bỏ qua {@code exceptId}. */
    public Customer findCustomer(Long tenantId, String phone, String psid, Long exceptId) {
        if (phone == null && psid == null) return null;
        String jpql = "select c from Customer c where c.tenant.id = :t and c.archivedAt is null and ("
                + (phone != null ? "c.phone = :phone" : "1 = 0")
                + (psid != null ? " or c.facebookPsid = :psid" : "")
                + ")" + (exceptId != null ? " and c.id <> :except" : "") + " order by c.id";
        var q = em.createQuery(jpql, Customer.class).setParameter("t", tenantId);
        if (phone != null) q.setParameter("phone", phone);
        if (psid != null) q.setParameter("psid", psid);
        if (exceptId != null) q.setParameter("except", exceptId);
        return q.setMaxResults(1).getResultStream().findFirst().orElse(null);
    }

    /**
     * Lead đang mở của khách tại đúng CLB và đúng loại nhu cầu (dịch vụ quan tâm) — điều kiện
     * chống trùng của SRS 6.4 / RV-Q19. {@code dichVuId} null = nhu cầu chưa rõ, chỉ trùng với
     * lead cũng chưa rõ nhu cầu. Khớp index ux_leads_open_per_need (V33).
     */
    public Lead findOpenLead(Long tenantId, Long customerId, Long branchId, Long dichVuId) {
        var q = em.createQuery("select l from Lead l left join fetch l.branch where l.tenant.id = :t "
                        + "and l.customer.id = :c and l.stage not in ('won','lost') "
                        + (branchId == null ? "and l.branch is null " : "and l.branch.id = :b ")
                        + (dichVuId == null ? "and l.interestedService is null " : "and l.interestedService.id = :d ")
                        + "order by l.id desc", Lead.class)
                .setParameter("t", tenantId)
                .setParameter("c", customerId);
        if (branchId != null) q.setParameter("b", branchId);
        if (dichVuId != null) q.setParameter("d", dichVuId);
        return q.setMaxResults(1).getResultStream().findFirst().orElse(null);
    }

    /** Lead mở bất kỳ của khách (mọi CLB, mọi nhu cầu) — chỉ để báo, không để chặn. */
    public Lead findOpenLead(Long tenantId, Long customerId) {
        return em.createQuery("select l from Lead l left join fetch l.branch where l.tenant.id = :t "
                        + "and l.customer.id = :c and l.stage not in ('won','lost') order by l.id desc", Lead.class)
                .setParameter("t", tenantId)
                .setParameter("c", customerId)
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    /** CLB của lượt đến / lịch hẹn / buổi tập thử gần nhất — dùng khi lead chưa gắn CLB. */
    public Long clbGanNhat(Long leadId) {
        Object r = em.createNativeQuery("select branch_id from ("
                        + " select v.branch_id, v.created_at as luc from club_visits v where v.lead_id = :l"
                        + " union all select a.branch_id, a.created_at from consultation_appointments a where a.lead_id = :l"
                        + " union all select ss.branch_id, bk.created_at from bookings bk"
                        + "   join sessions ss on ss.id = bk.session_id where bk.lead_id = :l"
                        + ") x order by luc desc limit 1")
                .setParameter("l", leadId)
                .getResultStream().findFirst().orElse(null);
        return r == null ? null : ((Number) r).longValue();
    }

    /* ════════════════════════ Chi tiết ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public LeadViews.LeadChiTiet detail(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = loadLead(actor, id);
        return chiTiet(actor, lead.getId());
    }

    /** Lead thuộc tenant và trong phạm vi CLB của người dùng, không thì 404. */
    public Lead loadLead(LeadActorResolver.Actor actor, String id) {
        Long leadId = LeadFlow.parseId(id, "lead");
        Lead lead = em.createQuery("select l from Lead l join fetch l.customer left join fetch l.branch "
                        + "left join fetch l.assignedSale where l.id = :id and l.tenant.id = :t", Lead.class)
                .setParameter("id", leadId)
                .setParameter("t", actor.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (lead == null || !actor.thayLead(
                lead.getBranch() == null ? null : lead.getBranch().getId(),
                lead.getAssignedSale() == null ? null : lead.getAssignedSale().getId())) {
            // 404 chứ không 403: lead của người khác không nên lộ ra là có tồn tại.
            throw ProblemException.notFound("Không tìm thấy lead.");
        }
        return lead;
    }

    /** Chi tiết đầy đủ, đọc lại từ DB (gọi sau flush khi ghi xong). */
    public LeadViews.LeadChiTiet chiTiet(LeadActorResolver.Actor actor, Long leadId) {
        List<LeadViews.LeadTomTat> views = toViews(actor, List.of(leadId));
        if (views.isEmpty()) throw ProblemException.notFound("Không tìm thấy lead.");
        LeadViews.LeadTomTat view = views.getFirst();
        Customer khach = em.find(Customer.class, Long.valueOf(view.khachHang().id()));
        LeadHoSoMoRong.Doc hs = hoSoMoRong.doc(khach);
        return new LeadViews.LeadChiTiet(view, suKien(actor.tenantId(), leadId),
                new LeadViews.HoSoMoRong(hs.giaTri(), hs.khongApDung()),
                parqGate.summary(actor.tenantId(), khach.getId()), hoSoKhach.cccdCuoi4(khach),
                hoSoKhach.ngayCapCccd(khach) == null ? null : hoSoKhach.ngayCapCccd(khach).toString());
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<LeadViews.HopDongRutGon> hopDongChoChot(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = loadLead(actor, id);
        List<Order> orders = em.createQuery("select o from Order o join fetch o.branch "
                        + "where o.tenant.id = :t and o.customer.id = :c and o.status <> 'cancelled' "
                        + "and (o.lead is null or o.lead.id = :l) order by o.id desc", Order.class)
                .setParameter("t", actor.tenantId())
                .setParameter("c", lead.getCustomer().getId())
                .setParameter("l", lead.getId())
                .getResultList();
        Map<Long, LeadViews.HopDongRutGon> views = hopDongViews(orders, Map.of());
        return orders.stream().map(o -> views.get(o.getId())).toList();
    }

    /* ════════════════════════ Dựng view theo lô ════════════════════════ */

    public List<LeadViews.LeadTomTat> toViews(LeadActorResolver.Actor actor, List<Long> ids) {
        if (ids.isEmpty()) return List.of();

        Map<Long, Lead> leads = byId(fetchIn(
                "select l from Lead l join fetch l.customer left join fetch l.branch "
                        + "left join fetch l.source left join fetch l.sourceDetail "
                        + "left join fetch l.assignedSale left join fetch l.interestedService "
                        + "left join fetch l.wonOrder left join fetch l.wonPayment "
                        + "where l.id in :ids", Lead.class, ids), Lead::getId);

        Map<Long, ConsultationAppointment> appts = new HashMap<>();
        for (ConsultationAppointment a : fetchIn(
                "select a from ConsultationAppointment a join fetch a.employee where a.id in "
                        + "(select max(a2.id) from ConsultationAppointment a2 where a2.lead.id in :ids group by a2.lead.id)",
                ConsultationAppointment.class, ids)) {
            appts.put(a.getLead().getId(), a);
        }

        Map<Long, ClubVisit> visits = new HashMap<>();
        for (ClubVisit v : fetchIn(
                "select v from ClubVisit v left join fetch v.receptionEmployee left join fetch v.saleEmployee "
                        + "left join fetch v.ptEmployee where v.id in "
                        + "(select max(v2.id) from ClubVisit v2 where v2.lead.id in :ids group by v2.lead.id)",
                ClubVisit.class, ids)) {
            visits.put(v.getLead().getId(), v);
        }

        Map<Long, Booking> trials = new HashMap<>();
        for (Booking bk : fetchIn(
                "select b from Booking b join fetch b.session left join fetch b.trialOutcome where b.id in "
                        + "(select max(b2.id) from Booking b2 where b2.isTrial = true and b2.lead.id in :ids "
                        + "group by b2.lead.id)",
                Booking.class, ids)) {
            trials.put(bk.getLead().getId(), bk);
        }
        Map<Long, Employee> instructors = instructors(
                trials.values().stream().map(bk -> bk.getSession().getId()).toList());

        Map<Long, LeadActivity> lastActs = new HashMap<>();
        for (LeadActivity a : fetchIn(
                "select a from LeadActivity a where a.id in (select max(a2.id) from LeadActivity a2 "
                        + "where a2.lead.id in :ids and a2.activityType <> 'note' group by a2.lead.id)",
                LeadActivity.class, ids)) {
            lastActs.put(a.getLead().getId(), a);
        }

        List<Order> wonOrders = leads.values().stream().map(Lead::getWonOrder).filter(Objects::nonNull).toList();
        Map<Long, Long> preferredPayment = new HashMap<>();
        for (Lead l : leads.values()) {
            if (l.getWonOrder() != null && l.getWonPayment() != null) {
                preferredPayment.put(l.getWonOrder().getId(), l.getWonPayment().getId());
            }
        }
        Map<Long, LeadViews.HopDongRutGon> hopDong = hopDongViews(wonOrders, preferredPayment);

        List<Long> customerIds = leads.values().stream().map(l -> l.getCustomer().getId()).distinct().toList();
        Map<Long, Member> members = new HashMap<>();
        for (Member m : fetchIn("select m from Member m where m.tenant.id = " + actor.tenantId()
                + " and m.customer.id in :ids", Member.class, customerIds)) {
            members.put(m.getCustomer().getId(), m);
        }

        /* CRM-08: vé trải nghiệm cũng là bằng chứng của bước Trải nghiệm, bên cạnh buổi tập thử. */
        java.util.Set<Long> coVe = new java.util.HashSet<>(em.createQuery(
                        "select distinct t.leadId from TrialPass t where t.tenantId = :t and t.leadId in :ids "
                        + "and t.status <> 'cancelled'", Long.class)
                .setParameter("t", actor.tenantId()).setParameter("ids", ids).getResultList());

        List<LeadViews.LeadTomTat> out = new ArrayList<>(ids.size());
        for (Long id : ids) {
            Lead l = leads.get(id);
            if (l == null) continue;
            Member member = members.get(l.getCustomer().getId());
            out.add(new LeadViews.LeadTomTat(
                    str(l.getId()),
                    khachView(l.getCustomer()),
                    l.getBranch() == null ? null : str(l.getBranch().getId()),
                    l.getBranch() == null ? null : l.getBranch().getName(),
                    l.getStage(),
                    l.getOpportunityType(),
                    l.getSource() == null ? null : nguonView(l.getSource()),
                    l.getSourceDetail() == null ? null : nguonChiTietView(l.getSourceDetail()),
                    l.getNeedNote(),
                    danhMucHoSo.doc(l.getInterests()),
                    danhMucHoSo.doc(l.getGoals()),
                    l.getMonthlyBudget() == null ? null : l.getMonthlyBudget().longValue(),
                    l.getInterestedService() == null ? null : str(l.getInterestedService().getId()),
                    l.getInterestedService() == null ? null : l.getInterestedService().getName(),
                    l.getAssignedSale() == null ? null : str(l.getAssignedSale().getId()),
                    l.getAssignedSale() == null ? null : l.getAssignedSale().getFullName(),
                    iso(l.getNextFollowUpAt()),
                    hoatDongView(lastActs.get(id)),
                    lichHenView(appts.get(id)),
                    luotDenView(visits.get(id)),
                    tapThuView(trials.get(id), instructors),
                    l.getWonOrder() == null ? null : hopDong.get(l.getWonOrder().getId()),
                    iso(l.getWonAt()),
                    l.getLostReason(),
                    iso(l.getClosedAt()),
                    member != null,
                    member == null ? null : member.getMemberCode(),
                    iso(l.getCreatedAt()),
                    iso(l.getUpdatedAt()),
                    l.getExpectedValue() == null ? null : l.getExpectedValue().longValue(),
                    l.getExpectedCloseDate() == null ? null : l.getExpectedCloseDate().toString(),
                    coVe.contains(l.getId())));
        }
        return out;
    }

    private Map<Long, Employee> instructors(List<Long> sessionIds) {
        Map<Long, Employee> out = new HashMap<>();
        if (sessionIds.isEmpty()) return out;
        for (SessionStaff ss : fetchIn("select ss from SessionStaff ss join fetch ss.employee "
                + "where ss.session.id in :ids order by ss.id", SessionStaff.class, sessionIds)) {
            out.putIfAbsent(ss.getSession().getId(), ss.getEmployee());
        }
        return out;
    }

    /**
     * Tóm tắt hợp đồng cho các đơn hàng: tên gói từ dòng đầu, tổng tiền (gross),
     * đã thu = phiếu thu đã xác nhận (inbound − outbound), phiếu thu tham chiếu.
     */
    public Map<Long, LeadViews.HopDongRutGon> hopDongViews(Collection<Order> orders, Map<Long, Long> preferredPayment) {
        Map<Long, LeadViews.HopDongRutGon> out = new HashMap<>();
        if (orders.isEmpty()) return out;
        List<Long> oids = orders.stream().map(Order::getId).distinct().toList();

        Map<Long, List<Object[]>> items = new HashMap<>();
        for (Object[] r : fetchRowsIn("select i.order.id, i.descriptionSnapshot, i.grossAmount from OrderItem i "
                + "where i.order.id in :ids order by i.order.id, i.lineNo", oids)) {
            items.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(r);
        }
        Map<Long, List<Object[]>> payments = new HashMap<>();
        for (Object[] r : fetchRowsIn("select p.order.id, p.direction, p.amount, p.id, p.receiptNo from Payment p "
                + "where p.order.id in :ids and p.status = 'confirmed' order by p.paidAt, p.id", oids)) {
            payments.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(r);
        }
        Map<Long, String> contractNo = new HashMap<>();
        for (Object[] r : fetchRowsIn("select k.order.id, k.contractNo from Contract k "
                + "where k.order.id in :ids and k.status <> 'cancelled' order by k.id", oids)) {
            contractNo.putIfAbsent((Long) r[0], (String) r[1]);
        }

        for (Order o : orders) {
            List<Object[]> its = items.getOrDefault(o.getId(), List.of());
            BigDecimal tong = its.stream().map(r -> (BigDecimal) r[2]).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            String tenGoi = its.isEmpty() ? o.getOrderNo()
                    : its.getFirst()[1] + (its.size() > 1 ? " +" + (its.size() - 1) : "");

            BigDecimal daThu = BigDecimal.ZERO;
            Object[] phieu = null;
            Long preferred = preferredPayment.get(o.getId());
            for (Object[] p : payments.getOrDefault(o.getId(), List.of())) {
                BigDecimal amount = (BigDecimal) p[2];
                // 'receipt' = tiền vào, 'refund' = tiền ra (ck_payments_1). Nhánh tdq0109
                // so với "inbound", giá trị không bao giờ có trong cột này, nên mọi phiếu
                // thu bị tính thành khoản trừ và số đã thu luôn âm.
                boolean inbound = "receipt".equals(p[1]);
                daThu = inbound ? daThu.add(amount) : daThu.subtract(amount);
                if (inbound && amount.signum() > 0) {
                    // ưu tiên phiếu thu đã làm lead chuyển won; không có thì phiếu thu đầu tiên
                    if (phieu == null || Objects.equals(p[3], preferred)) phieu = p;
                }
            }
            out.put(o.getId(), new LeadViews.HopDongRutGon(
                    str(o.getId()),
                    contractNo.getOrDefault(o.getId(), o.getOrderNo()),
                    tenGoi,
                    vnd(tong),
                    vnd(daThu),
                    str(o.getBranch().getId()),
                    phieu == null ? null : str((Long) phieu[3]),
                    phieu == null ? null : (String) phieu[4],
                    o.getStatus()));
        }
        return out;
    }

    /* ════════════════════════ Dòng thời gian ════════════════════════ */

    public List<LeadViews.SuKienLead> suKien(Long tenantId, Long leadId) {
        List<LeadStageHistory> stages = em.createQuery("select h from LeadStageHistory h "
                        + "where h.lead.id = :id order by h.changedAt, h.id", LeadStageHistory.class)
                .setParameter("id", leadId).getResultList();
        List<LeadActivity> acts = em.createQuery("select a from LeadActivity a left join fetch a.employee "
                        + "where a.lead.id = :id order by a.createdAt, a.id", LeadActivity.class)
                .setParameter("id", leadId).getResultList();
        List<LeadOwnerHistory> owners = em.createQuery("select o from LeadOwnerHistory o join fetch o.employee "
                        + "where o.lead.id = :id order by o.validFrom, o.id", LeadOwnerHistory.class)
                .setParameter("id", leadId).getResultList();
        List<LeadEventLog.Event> others = eventLog.read(tenantId, leadId);

        Set<Long> userIds = new java.util.HashSet<>();
        stages.forEach(h -> { if (h.getChangedBy() != null) userIds.add(h.getChangedBy().getId()); });
        owners.forEach(o -> { if (o.getAssignedBy() != null) userIds.add(o.getAssignedBy().getId()); });
        others.forEach(e -> { if (e.actorUserId() != null) userIds.add(e.actorUserId()); });
        Map<Long, String> names = userNames(userIds);

        List<LeadViews.SuKienLead> out = new ArrayList<>();
        for (LeadStageHistory h : stages) {
            out.add(new LeadViews.SuKienLead("st-" + h.getId(), "stage", iso(h.getChangedAt()),
                    h.getChangedBy() == null ? null : names.get(h.getChangedBy().getId()),
                    h.getFromStage(), h.getToStage(), null, null,
                    visibleReason(h.getReason()), null, null));
        }
        for (LeadActivity a : acts) {
            out.add(new LeadViews.SuKienLead("hd-" + a.getId(), "hoat-dong",
                    iso(a.getCompletedAt() != null ? a.getCompletedAt() : a.getCreatedAt()),
                    a.getEmployee() == null ? null : a.getEmployee().getFullName(),
                    null, null, a.getActivityType(), a.getOutcome(), a.getNotes(), null, null));
        }
        for (LeadOwnerHistory o : owners) {
            out.add(new LeadViews.SuKienLead("pt-" + o.getId(), "phu-trach", iso(o.getValidFrom()),
                    o.getAssignedBy() == null ? null : names.get(o.getAssignedBy().getId()),
                    null, null, null, null, visibleReason(o.getReason()),
                    "lead.sk.giaoSale", Map.<String, Object>of("ten", o.getEmployee().getFullName())));
        }
        for (LeadEventLog.Event e : others) {
            out.add(new LeadViews.SuKienLead("ev-" + e.id(), e.loai(), iso(e.luc()),
                    e.actorUserId() == null ? null : names.get(e.actorUserId()),
                    null, null, null, null, e.noiDung(), e.moTaKhoa(), e.moTaThamSo()));
        }
        out.sort(Comparator.comparing(LeadViews.SuKienLead::luc, Comparator.nullsFirst(String::compareTo)));
        return out;
    }

    private static String visibleReason(String reason) {
        if (reason == null || reason.isBlank() || reason.startsWith(LeadFlow.AUTO_REASON)) return null;
        return reason;
    }

    private Map<Long, String> userNames(Set<Long> userIds) {
        Map<Long, String> out = new HashMap<>();
        if (userIds.isEmpty()) return out;
        for (Object[] r : fetchRowsIn("select u.id, e.fullName, u.login from User u left join u.employee e "
                + "where u.id in :ids", List.copyOf(userIds))) {
            out.put((Long) r[0], r[1] != null ? (String) r[1] : (String) r[2]);
        }
        return out;
    }

    /* ════════════════════════ Ánh xạ nhỏ ════════════════════════ */

    static LeadViews.KhachHang khachView(Customer k) {
        return new LeadViews.KhachHang(str(k.getId()), k.getCustomerCode(), k.getFullName(),
                k.getPhone(), k.getFacebookUrl(), k.getFacebookPsid(),
                k.getHasPhone() != null ? k.getHasPhone() : (k.getPhone() != null && !k.getPhone().isBlank()),
                k.getNotes(),
                k.getEmail(),
                k.getAddress());
    }

    static LeadViews.NguonLead nguonView(LeadSource s) {
        return new LeadViews.NguonLead(str(s.getId()), s.getCode(), s.getName());
    }

    static LeadViews.NguonChiTiet nguonChiTietView(SourceDetail d) {
        return new LeadViews.NguonChiTiet(str(d.getId()),
                d.getSource() == null ? null : str(d.getSource().getId()), d.getCode(), d.getName());
    }

    private static LeadViews.HoatDongGanNhat hoatDongView(LeadActivity a) {
        if (a == null) return null;
        return new LeadViews.HoatDongGanNhat(a.getActivityType(),
                iso(a.getCompletedAt() != null ? a.getCompletedAt() : a.getCreatedAt()), a.getOutcome());
    }

    private static LeadViews.LichHen lichHenView(ConsultationAppointment a) {
        if (a == null) return null;
        return new LeadViews.LichHen(str(a.getId()), iso(a.getStartsAt()), iso(a.getEndsAt()),
                str(a.getEmployee().getId()), a.getEmployee().getFullName(), a.getStatus(), a.getOutcome());
    }

    private static LeadViews.LuotDen luotDenView(ClubVisit v) {
        if (v == null) return null;
        return new LeadViews.LuotDen(str(v.getId()), iso(v.getArrivedAt()), iso(v.getDepartedAt()),
                v.getReceptionEmployee() == null ? null : v.getReceptionEmployee().getFullName(),
                v.getSaleEmployee() == null ? null : v.getSaleEmployee().getFullName(),
                v.getPtEmployee() == null ? null : v.getPtEmployee().getFullName(),
                v.getNotes());
    }

    private static LeadViews.BuoiTapThu tapThuView(Booking b, Map<Long, Employee> instructors) {
        if (b == null) return null;
        Employee hlv = instructors.get(b.getSession().getId());
        return new LeadViews.BuoiTapThu(str(b.getId()), b.getTrialCode(),
                "pt".equals(b.getSession().getSessionKind()) ? "pt" : "club",
                iso(b.getSession().getStartsAt()),
                hlv == null ? null : str(hlv.getId()),
                hlv == null ? null : hlv.getFullName(),
                trangThaiTapThu(b.getStatus()),
                b.getTrialOutcome() == null ? null : b.getTrialOutcome().getCode());
    }

    /** bookings.status → trạng thái buổi tập thử của FE. */
    public static String trangThaiTapThu(String dbStatus) {
        if (dbStatus == null) return "booked";
        return switch (dbStatus) {
            case "pending", "confirmed", "waitlisted" -> "booked";
            default -> dbStatus;
        };
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static long num(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private static List<Long> longs(List<?> rows) {
        return rows.stream().map(o -> ((Number) o).longValue()).toList();
    }

    private static <T> Map<Long, T> byId(List<T> rows, Function<T, Long> id) {
        return rows.stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    /** JPQL có tham số {@code :ids}, chạy theo từng khúc để không vượt giới hạn IN. */
    private <T> List<T> fetchIn(String jpql, Class<T> type, List<Long> ids) {
        List<T> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += IN_CHUNK) {
            out.addAll(em.createQuery(jpql, type)
                    .setParameter("ids", ids.subList(i, Math.min(ids.size(), i + IN_CHUNK)))
                    .getResultList());
        }
        return out;
    }

    private List<Object[]> fetchRowsIn(String jpql, List<Long> ids) {
        return fetchIn(jpql, Object[].class, ids);
    }
}
