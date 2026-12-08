package vn.vfl.crm.service.khuonmat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Màn "Máy chấm công khuôn mặt": khai báo máy, nhật ký chấm công / vào cửa, ghép người trên máy với khách hoặc
 * nhân viên, xử lý lại sự kiện. Chạy dưới phiên người dùng (aspect đặt tenant).
 *
 * <p>Quyền theo CLB của máy: {@code FACE_DEVICE_MANAGE} (khai báo, xử lý lại) và {@code FACE_PERSON_MAP} (ghép
 * người). Xem nhật ký cần một trong hai.
 *
 * <h2>Tài khoản hệ thống của máy</h2>
 * Khai báo máy tạo (hoặc dùng lại) tài khoản {@code thietbi.<sn>} với mật khẩu ngẫu nhiên không ai biết, gắn vai
 * trò {@value #VAI_TRO_MAY} (chỉ giữ {@code CHECKIN_PERFORM}) tại CLB của máy. Lượt vào cửa do máy tạo ghi người
 * thực hiện là tài khoản này. Khoá tài khoản ở màn Tài khoản = máy ngừng ghi lượt (sự kiện vào nhật ký "error").
 */
@Service
@RequiredArgsConstructor
public class ThietBiKhuonMatService {

    static final String VAI_TRO_MAY = "THIET_BI";
    static final String TEN_VAI_TRO_MAY = "Thiết bị (tài khoản máy chấm công)";
    static final Set<String> MUC_DICH = Set.of("member_checkin", "staff_attendance", "both");
    /** Supported device models: Dahahi (MQTT) and Hikvision (ISUP). */
    static final Set<String> MODELS = Set.of("DAH1017", "DS-K1T670");
    static final Set<String> TRANG_THAI = Set.of("received", "processed", "denied", "duplicate", "unmapped", "stale",
            "ignored", "error");
    /** Ghép tay xong thì xử lý lại sự kiện chưa ghép của người đó trong khoảng này. */
    static final int XU_LY_LAI_NGAY = 35;

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final SecureRandom RANDOM = new SecureRandom();

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    /* ════════════════════════ Thiết bị ════════════════════════ */

    @Transactional(readOnly = true)
    public List<KhuonMatViews.ThietBi> dsThietBi(Long locationId) {
        return dsThietBi(locationId, false);
    }

    /**
     * @param chiHoiVien chỉ máy dùng cho hội viên vào cửa ({@code member_checkin} / {@code both}); khi đó người có
     *                   {@code CHECKIN_PERFORM} (lễ tân) cũng xem được — để đăng ký khuôn mặt hội viên ở màn Check-in.
     */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.ThietBi> dsThietBi(Long locationId, boolean chiHoiVien) {
        Nguoi n = nguoi();
        List<Long> clb = chiHoiVien ? clbHoiVien(n, locationId) : clbDuocXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        OffsetDateTime dauNgay = LocalDate.now(VN).atStartOfDay(VN).toOffsetDateTime();
        List<KhuonMatViews.ThietBi> ra = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select d.id, d.device_sn, d.model, d.name, d.branch_id, b.name, d.purpose, u.login,
                               d.min_similarity, d.stale_after_seconds, d.is_active, d.online, d.last_seen_at,
                               d.last_event_at,
                               (select count(distinct e.device_person_id) from face_device_events e
                                 where e.tenant_id = d.tenant_id and e.device_id = d.id and e.status = 'unmapped'),
                               (select count(*) from face_device_events e
                                 where e.tenant_id = d.tenant_id and e.device_id = d.id and e.status = 'error'
                                   and e.received_at >= :dau)
                          from face_devices d
                          join branches b on b.id = d.branch_id
                          left join users u on u.id = d.system_user_id
                         where d.tenant_id = :t and d.branch_id in (:clb)
                           and (cast(:hv as boolean) = false or d.purpose in ('member_checkin', 'both'))
                         order by b.name, d.name, d.id
                        """)
                .setParameter("t", n.tenantId).setParameter("clb", clb).setParameter("dau", dauNgay)
                .setParameter("hv", chiHoiVien)
                .getResultList()) {
            Object[] r = (Object[]) row;
            ra.add(new KhuonMatViews.ThietBi(str(r[0]), (String) r[1], (String) r[2], (String) r[3], str(r[4]),
                    (String) r[5], (String) r[6], (String) r[7], (BigDecimal) r[8], ((Number) r[9]).intValue(),
                    Boolean.TRUE.equals(r[10]), (Boolean) r[11], iso(r[12]), iso(r[13]),
                    ((Number) r[14]).longValue(), ((Number) r[15]).longValue()));
        }
        return ra;
    }

    @Transactional
    public KhuonMatViews.ThietBi taoThietBi(KhuonMatViews.LuuThietBi in) {
        Nguoi n = nguoi();
        long clb = id(in.locationId(), "locationId", "Chọn CLB đặt máy.");
        can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, clb);
        kiemClb(n, clb);
        String sn = LeadFlow.trimToNull(in.sn());
        if (sn == null || !sn.matches("[A-Za-z0-9_.-]{1,40}")) {
            throw ProblemException.field(400, "Số serial (S/N) không hợp lệ.", "sn",
                    "Nhập S/N in trên máy (chữ, số, - _ .), tối đa 40 ký tự.");
        }
        Number daCo = (Number) em.createNativeQuery("select count(*) from crm_face_device_by_sn(:sn)")
                .setParameter("sn", sn).getSingleResult();
        if (daCo.longValue() > 0) {
            throw new ProblemException(409, "Máy S/N " + sn + " đã được khai báo.", null, "DEVICE_EXISTS");
        }
        String mucDich = mucDich(in.mucDich(), "both");
        long userId = taiKhoanMay(n, sn, clb);
        Number id = (Number) em.createNativeQuery("""
                        insert into face_devices (tenant_id, branch_id, device_sn, model, name, purpose, system_user_id,
                               min_similarity, stale_after_seconds, is_active, created_by)
                        values (:t, :b, :sn, :model, cast(:ten as varchar), :md, :u, cast(:ng as numeric), :cu, :on, :nguoi)
                        returning id""")
                .setParameter("t", n.tenantId).setParameter("b", clb).setParameter("sn", sn)
                .setParameter("model", model(in.model(), "DAH1017"))
                .setParameter("ten", LeadFlow.trimToNull(in.ten())).setParameter("md", mucDich)
                .setParameter("u", userId).setParameter("ng", nguong(in.nguongTuongDong()))
                .setParameter("cu", giayCu(in.giayCu(), 600))
                .setParameter("on", in.hoatDong() == null || in.hoatDong())
                .setParameter("nguoi", n.userId).getSingleResult();
        auditService.log("FaceDevice", id.longValue(), "FACE_DEVICE_CREATE", null,
                Map.of("sn", sn, "branch", clb, "purpose", mucDich, "systemUser", userId), clb);
        return motThietBi(n, id.longValue());
    }

    @Transactional
    public KhuonMatViews.ThietBi suaThietBi(Long deviceId, KhuonMatViews.LuuThietBi in) {
        Nguoi n = nguoi();
        Object[] cu = thietBi(n, deviceId);
        long clbCu = ((Number) cu[1]).longValue();
        can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, clbCu);
        long clb = LeadFlow.trimToNull(in.locationId()) == null ? clbCu : id(in.locationId(), "locationId", "Chọn CLB.");
        if (clb != clbCu) {
            can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, clb);
            kiemClb(n, clb);
            // Tài khoản máy làm việc ở CLB mới, thôi ở CLB cũ.
            em.createNativeQuery("""
                            update user_branch_roles set branch_id = :moi
                             where tenant_id = :t and user_id = :u and branch_id = :cu
                               and role_id = (select id from app_roles where tenant_id = :t and code = :vt)""")
                    .setParameter("moi", clb).setParameter("t", n.tenantId).setParameter("u", ((Number) cu[2]).longValue())
                    .setParameter("cu", clbCu).setParameter("vt", VAI_TRO_MAY).executeUpdate();
        }
        em.createNativeQuery("""
                        update face_devices set branch_id = :b, name = cast(:ten as varchar), purpose = :md,
                               model = :model, min_similarity = cast(:ng as numeric), stale_after_seconds = :cu,
                               is_active = :on, updated_at = now()
                         where tenant_id = :t and id = :id""")
                .setParameter("b", clb).setParameter("ten", LeadFlow.trimToNull(in.ten()) != null ? in.ten().trim() : (String) cu[3])
                .setParameter("md", mucDich(in.mucDich(), (String) cu[4]))
                .setParameter("model", model(in.model(), (String) cu[5]))
                .setParameter("ng", nguong(in.nguongTuongDong()))
                .setParameter("cu", giayCu(in.giayCu(), ((Number) cu[6]).intValue()))
                .setParameter("on", in.hoatDong() == null ? Boolean.TRUE.equals(cu[7]) : in.hoatDong())
                .setParameter("t", n.tenantId).setParameter("id", deviceId).executeUpdate();
        auditService.log("FaceDevice", deviceId, "FACE_DEVICE_UPDATE", Map.of("branch", clbCu), in, clb);
        return motThietBi(n, deviceId);
    }

    /* ════════════════════════ Nhật ký ════════════════════════ */

    /**
     * Nhật ký chấm công / vào cửa từ máy, mới nhất trước.
     *
     * @param loaiNguoi {@code khach} | {@code nhan-vien} | {@code chua-ghep}; trống = tất cả
     * @param tuNgay    ngày (giờ VN) theo giờ máy nhận diện; trống = 7 ngày gần nhất
     */
    @Transactional(readOnly = true)
    public KhuonMatViews.TrangSuKien suKien(Long locationId, Long deviceId, String trangThai, String loaiNguoi,
                                           String tuNgay, String denNgay, String q, int trang, int kichThuoc) {
        Nguoi n = nguoi();
        /* Lọc đúng hội viên (điều kiện person_kind = 'customer' bên dưới) thì lễ tân cũng xem được — nhật ký vào cửa
           ở màn Check-in. Mọi cách lọc khác (nhân viên, chưa ghép, tất cả) vẫn cần quyền máy. */
        List<Long> clb = "khach".equals(loaiNguoi) ? clbHoiVien(n, locationId) : clbDuocXem(n, locationId);
        int size = Math.max(1, Math.min(kichThuoc <= 0 ? 50 : kichThuoc, 500));
        int page = Math.max(0, trang);
        if (clb.isEmpty()) return new KhuonMatViews.TrangSuKien(List.of(), 0, page, size, Map.of());
        LocalDate den = ngay(denNgay, LocalDate.now(VN), "denNgay");
        LocalDate tu = ngay(tuNgay, den.minusDays(6), "tuNgay");
        if (tu.isAfter(den)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "tuNgay", "Từ ngày phải trước đến ngày.");

        StringBuilder dk = new StringBuilder(" and e.branch_id in (:clb) and e.event_time >= :tu and e.event_time < :den");
        Map<String, Object> ts = new HashMap<>();
        ts.put("clb", clb);
        ts.put("tu", tu.atStartOfDay(VN).toOffsetDateTime());
        ts.put("den", den.plusDays(1).atStartOfDay(VN).toOffsetDateTime());
        if (deviceId != null) {
            dk.append(" and e.device_id = :dev");
            ts.put("dev", deviceId);
        }
        switch (loaiNguoi == null ? "" : loaiNguoi) {
            case "khach" -> dk.append(" and e.person_kind = 'customer'");
            case "nhan-vien" -> dk.append(" and e.person_kind = 'employee'");
            case "chua-ghep" -> dk.append(" and e.status = 'unmapped'");
            default -> { }
        }
        String tim = LeadFlow.trimToNull(q);
        if (tim != null) {
            dk.append(" and (vfl_fold(coalesce(e.person_name, '')) like vfl_fold(:q) or vfl_fold(coalesce(c.full_name, '')) like vfl_fold(:q)"
                    + " or vfl_fold(coalesce(em.full_name, '')) like vfl_fold(:q) or upper(coalesce(c.customer_code, '')) = :ma"
                    + " or upper(coalesce(em.employee_code, '')) = :ma or e.device_person_id = :goc)");
            ts.put("q", "%" + tim.toLowerCase() + "%");
            ts.put("ma", tim.toUpperCase());
            ts.put("goc", tim);
        }
        String tu_ = """
                  from face_device_events e
                  join face_devices d on d.id = e.device_id
                  join branches b on b.id = e.branch_id
                  left join customers c on c.id = e.customer_id
                  left join employees em on em.id = e.employee_id
                 where e.tenant_id = :t""" + dk;

        Map<String, Long> dem = new LinkedHashMap<>();
        Query qd = em.createNativeQuery("select e.status, count(*) " + tu_ + " group by e.status").setParameter("t", n.tenantId);
        ts.forEach(qd::setParameter);
        for (Object row : qd.getResultList()) {
            Object[] r = (Object[]) row;
            dem.put((String) r[0], ((Number) r[1]).longValue());
        }
        String locTrangThai = "";
        if (LeadFlow.trimToNull(trangThai) != null) {
            if (!TRANG_THAI.contains(trangThai.trim())) {
                throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai", "Trạng thái không hợp lệ.");
            }
            locTrangThai = " and e.status = :st";
        }
        long tong = locTrangThai.isEmpty() ? dem.values().stream().mapToLong(Long::longValue).sum()
                : dem.getOrDefault(trangThai.trim(), 0L);

        Query ql = em.createNativeQuery("""
                        select e.id, e.device_id, coalesce(d.name, d.device_sn), e.branch_id, b.name, e.event_time,
                               e.received_at, e.device_person_id, e.person_name, e.custom_id, e.similarity, e.is_resend,
                               e.status, e.person_kind, e.customer_id, c.customer_code, c.full_name, e.employee_id,
                               em.employee_code, em.full_name, e.access_visit_id, e.access_attempt_id,
                               e.employee_attendance_id, e.attendance_action, e.reason_code, e.error
                        """ + tu_ + locTrangThai + " order by e.event_time desc, e.id desc limit :lim offset :off")
                .setParameter("t", n.tenantId).setParameter("lim", size).setParameter("off", page * size);
        ts.forEach(ql::setParameter);
        if (!locTrangThai.isEmpty()) ql.setParameter("st", trangThai.trim());
        List<KhuonMatViews.SuKien> items = new ArrayList<>();
        for (Object row : ql.getResultList()) {
            Object[] r = (Object[]) row;
            items.add(new KhuonMatViews.SuKien(str(r[0]), str(r[1]), (String) r[2], str(r[3]), (String) r[4],
                    iso(r[5]), iso(r[6]), (String) r[7], (String) r[8], (String) r[9], (BigDecimal) r[10],
                    Boolean.TRUE.equals(r[11]), (String) r[12], (String) r[13], str(r[14]), (String) r[15],
                    (String) r[16], str(r[17]), (String) r[18], (String) r[19], str(r[20]), str(r[21]), str(r[22]),
                    (String) r[23], (String) r[24], (String) r[25]));
        }
        return new KhuonMatViews.TrangSuKien(items, tong, page, size, dem);
    }

    /* ════════════════════════ Người trên máy / ghép ════════════════════════ */

    /** Người đã thấy trên máy (qua sự kiện), chưa ghép trước. */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.NguoiTrenMay> nguoiTrenMay(Long locationId, Long deviceId, boolean chiChuaGhep) {
        Nguoi n = nguoi();
        List<Long> clb = clbDuocXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        Query q = em.createNativeQuery("""
                        select e.device_id, coalesce(d.name, d.device_sn), e.device_person_id,
                               (array_agg(e.person_name order by e.event_time desc))[1],
                               (array_agg(e.custom_id order by e.event_time desc))[1],
                               count(*), max(e.event_time),
                               count(*) filter (where e.status in ('unmapped', 'error', 'stale')),
                               m.customer_id, c.customer_code, c.full_name, m.employee_id, em.employee_code,
                               em.full_name, m.matched_by
                          from face_device_events e
                          join face_devices d on d.id = e.device_id
                          left join face_device_persons m on m.tenant_id = e.tenant_id and m.device_id = e.device_id
                               and m.device_person_id = e.device_person_id
                          left join customers c on c.id = m.customer_id
                          left join employees em on em.id = m.employee_id
                         where e.tenant_id = :t and e.device_person_id is not null and d.branch_id in (:clb)
                           and coalesce(e.person_type, '0') = '0'
                        """ + (deviceId != null ? " and e.device_id = :dev" : "")
                        + (chiChuaGhep ? " and m.id is null" : "") + """
                         group by e.device_id, d.name, d.device_sn, e.device_person_id, m.id, m.customer_id,
                                  c.customer_code, c.full_name, m.employee_id, em.employee_code, em.full_name, m.matched_by
                         order by (m.id is null) desc, max(e.event_time) desc
                         limit 500
                        """)
                .setParameter("t", n.tenantId).setParameter("clb", clb);
        if (deviceId != null) q.setParameter("dev", deviceId);
        List<KhuonMatViews.NguoiTrenMay> ra = new ArrayList<>();
        for (Object row : q.getResultList()) ra.add(nguoiView((Object[]) row));
        return ra;
    }

    /**
     * Ghép tay một người trên máy với khách hoặc nhân viên. Trả id các sự kiện cần xử lý lại (chưa ghép / lỗi
     * của người đó trong {@value #XU_LY_LAI_NGAY} ngày) — bên gọi xử lý SAU KHI giao dịch này commit.
     */
    @Transactional
    public List<Long> ghep(Long deviceId, KhuonMatViews.GhepNguoi in) {
        Nguoi n = nguoi();
        Object[] tb = thietBi(n, deviceId);
        long clb = ((Number) tb[1]).longValue();
        can(n, MaQuyenSrs.FACE_PERSON_MAP, clb);
        String ma = LeadFlow.trimToNull(in.maNguoiTrenMay());
        if (ma == null) throw ProblemException.field(400, "Thiếu mã người trên máy.", "maNguoiTrenMay", "Chọn người trên máy.");
        Long khach = LeadFlow.trimToNull(in.khachId()) == null ? null : id(in.khachId(), "khachId", "Khách không hợp lệ.");
        Long nv = LeadFlow.trimToNull(in.nhanVienId()) == null ? null : id(in.nhanVienId(), "nhanVienId", "Nhân viên không hợp lệ.");
        if ((khach == null) == (nv == null)) {
            throw ProblemException.field(400, "Chọn đúng một khách hoặc một nhân viên.", "khachId",
                    "Chọn đúng một khách hoặc một nhân viên.");
        }
        String bang = khach != null ? "customers" : "employees";
        if (em.createNativeQuery("select 1 from " + bang + " where tenant_id = :t and id = :id")
                .setParameter("t", n.tenantId).setParameter("id", khach != null ? khach : nv).getResultList().isEmpty()) {
            throw ProblemException.notFound(khach != null ? "Không tìm thấy khách." : "Không tìm thấy nhân viên.");
        }
        String tenTrenMay = (String) em.createNativeQuery("""
                        select (array_agg(person_name order by event_time desc))[1] from face_device_events
                         where tenant_id = :t and device_id = :d and device_person_id = :p""")
                .setParameter("t", n.tenantId).setParameter("d", deviceId).setParameter("p", ma).getSingleResult();
        List<?> cu = em.createNativeQuery("""
                        select customer_id, employee_id from face_device_persons
                         where tenant_id = :t and device_id = :d and device_person_id = :p""")
                .setParameter("t", n.tenantId).setParameter("d", deviceId).setParameter("p", ma).getResultList();
        em.createNativeQuery("""
                        insert into face_device_persons (tenant_id, device_id, device_person_id, device_person_name,
                               customer_id, employee_id, matched_by, created_by)
                        values (:t, :d, :p, cast(:n as varchar), cast(:c as bigint), cast(:e as bigint), 'manual', :u)
                        on conflict (device_id, device_person_id) do update
                           set customer_id = excluded.customer_id, employee_id = excluded.employee_id,
                               matched_by = 'manual', created_by = excluded.created_by,
                               device_person_name = coalesce(excluded.device_person_name, face_device_persons.device_person_name),
                               updated_at = now()""")
                .setParameter("t", n.tenantId).setParameter("d", deviceId).setParameter("p", ma)
                .setParameter("n", tenTrenMay).setParameter("c", khach).setParameter("e", nv).setParameter("u", n.userId)
                .executeUpdate();
        auditService.log("FaceDevicePerson", deviceId, "FACE_PERSON_MAP",
                cu.isEmpty() ? null : Map.of("truoc", java.util.Arrays.asList((Object[]) cu.getFirst())),
                Map.of("devicePerson", ma, "customer", khach == null ? "" : khach, "employee", nv == null ? "" : nv), clb);
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("""
                        select id from face_device_events
                         where tenant_id = :t and device_id = :d and device_person_id = :p
                           and status in ('unmapped', 'error') and event_time > :tu
                         order by event_time, id""")
                .setParameter("t", n.tenantId).setParameter("d", deviceId).setParameter("p", ma)
                .setParameter("tu", OffsetDateTime.now().minusDays(XU_LY_LAI_NGAY)).getResultList();
        return ids.stream().map(x -> ((Number) x).longValue()).toList();
    }

    @Transactional
    public void boGhep(Long deviceId, String maNguoiTrenMay) {
        Nguoi n = nguoi();
        Object[] tb = thietBi(n, deviceId);
        long clb = ((Number) tb[1]).longValue();
        can(n, MaQuyenSrs.FACE_PERSON_MAP, clb);
        int xoa = em.createNativeQuery("""
                        delete from face_device_persons where tenant_id = :t and device_id = :d and device_person_id = :p""")
                .setParameter("t", n.tenantId).setParameter("d", deviceId).setParameter("p", maNguoiTrenMay)
                .executeUpdate();
        if (xoa == 0) throw ProblemException.notFound("Người này chưa được ghép.");
        auditService.log("FaceDevicePerson", deviceId, "FACE_PERSON_UNMAP", Map.of("devicePerson", maNguoiTrenMay), null, clb);
    }

    @Transactional(readOnly = true)
    public KhuonMatViews.NguoiTrenMay motNguoi(Long deviceId, String ma) {
        Nguoi n = nguoi();
        Object[] tb = thietBi(n, deviceId);
        List<Long> clb = List.of(((Number) tb[1]).longValue());
        if (clbDuocXem(n, clb.getFirst()).isEmpty()) throw khongDuQuyen();
        return nguoiTrenMay(clb.getFirst(), deviceId, false).stream()
                .filter(x -> ma.equals(x.maNguoiTrenMay())).findFirst().orElse(null);
    }

    /** Tìm khách / nhân viên để ghép (mã, tên, SĐT). */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.UngVienGhep> ungVien(String q, Long locationId) {
        return ungVien(q, locationId, null);
    }

    /** @param doiTuong "hoi-vien" = chỉ khách (lễ tân dùng được), "nhan-vien" = chỉ nhân viên, null = cả hai. */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.UngVienGhep> ungVien(String q, Long locationId, String doiTuong) {
        Nguoi n = nguoi();
        boolean chiKhach = "hoi-vien".equals(doiTuong);
        boolean chiNv = "nhan-vien".equals(doiTuong);
        if ((chiKhach ? clbHoiVien(n, locationId) : clbDuocXem(n, locationId)).isEmpty()) throw khongDuQuyen();
        String tu = LeadFlow.trimToNull(q);
        if (tu == null || tu.length() < 2) return List.of();
        String thuong = "%" + tu.toLowerCase() + "%";
        String sdt = tu.replaceAll("\\D", "");
        List<KhuonMatViews.UngVienGhep> ra = new ArrayList<>();
        if (!chiNv) for (Object row : em.createNativeQuery("""
                        select c.id, c.customer_code, c.full_name, c.phone, m.member_code from customers c
                          left join members m on m.tenant_id = c.tenant_id and m.customer_id = c.id
                         where c.tenant_id = :t and c.archived_at is null
                           and (upper(c.customer_code) = :ma or upper(coalesce(m.member_code, '')) = :ma
                                or vfl_fold(c.full_name) like vfl_fold(:q) or (:sdt <> '' and length(:sdt) >= 4 and c.phone like :sdtq))
                         order by (upper(c.customer_code) = :ma) desc, c.full_name limit 10""")
                .setParameter("t", n.tenantId).setParameter("ma", tu.toUpperCase()).setParameter("q", thuong)
                .setParameter("sdt", sdt).setParameter("sdtq", "%" + sdt + "%").getResultList()) {
            Object[] r = (Object[]) row;
            String phone = (String) r[3];
            String che = phone == null || phone.length() < 4 ? phone : "•••" + phone.substring(phone.length() - 4);
            ra.add(new KhuonMatViews.UngVienGhep("khach", str(r[0]), (String) r[1], (String) r[2],
                    (r[4] != null ? "HV " + r[4] + " · " : "") + (che == null ? "" : che)));
        }
        if (!chiKhach) for (Object row : em.createNativeQuery("""
                        select e.id, e.employee_code, e.full_name, b.name from employees e
                          left join branches b on b.id = e.home_branch_id
                         where e.tenant_id = :t and e.employment_status <> 'terminated'
                           and (upper(e.employee_code) = :ma or vfl_fold(e.full_name) like vfl_fold(:q))
                         order by (upper(e.employee_code) = :ma) desc, e.full_name limit 10""")
                .setParameter("t", n.tenantId).setParameter("ma", tu.toUpperCase()).setParameter("q", thuong)
                .getResultList()) {
            Object[] r = (Object[]) row;
            ra.add(new KhuonMatViews.UngVienGhep("nhan-vien", str(r[0]), (String) r[1], (String) r[2], (String) r[3]));
        }
        return ra;
    }

    /** Kiểm quyền xử lý lại một sự kiện (FACE_DEVICE_MANAGE tại CLB của sự kiện); trả tenant. */
    @Transactional(readOnly = true)
    public long kiemXuLyLai(Long eventId) {
        Nguoi n = nguoi();
        List<?> ds = em.createNativeQuery("select branch_id from face_device_events where tenant_id = :t and id = :e")
                .setParameter("t", n.tenantId).setParameter("e", eventId).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy sự kiện.");
        can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, ((Number) ds.getFirst()).longValue());
        return n.tenantId;
    }

    /* ════════════════════════ V61 — Lệnh gửi máy (đăng ký: HoSoKhuonMatService, V62) ════════════════════════ */

    /** Ảnh hồ sơ khuôn mặt (V62): JPEG, tối đa ~400 KB, cạnh ngắn ≥ 200 px (frontend đã thu về ≤ 640 px). */
    static final int ANH_TOI_DA = 400 * 1024;
    static final int CANH_TOI_THIEU = 200;
    /** Photo the device took itself (capture_face): Dahahi sends its own 120×160 face crop, the size it recognises. */
    static final int DEVICE_PHOTO_MIN_EDGE = 100;

    /** Lệnh đăng ký mặt gần đây (50 dòng) của các CLB người dùng xem được; {@code lenhId} thì chỉ lệnh đó. */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.LenhDangKy> dsDangKy(Long locationId, Long deviceId, Long lenhId) {
        Nguoi n = nguoi();
        List<Long> clb = clbDuocXem(n, locationId);
        if (clb.isEmpty()) return List.of();
        List<KhuonMatViews.LenhDangKy> ra = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select c.id, c.device_id, coalesce(d.name, d.device_sn), b.name, c.custom_id, c.person_name,
                               c.customer_id, c.employee_id, c.status, c.attempts, c.result_code, c.result_detail,
                               c.device_person_id, c.created_at, coalesce(u.login, ''), c.done_at, c.command
                          from face_device_commands c
                          join face_devices d on d.id = c.device_id
                          join branches b on b.id = c.branch_id
                          left join users u on u.id = c.created_by
                         where c.tenant_id = :t and c.branch_id in (:clb)
                           and (cast(:d as bigint) is null or c.device_id = cast(:d as bigint))
                           and (cast(:l as bigint) is null or c.id = cast(:l as bigint))
                         order by c.id desc limit 50""")
                .setParameter("t", n.tenantId).setParameter("clb", clb).setParameter("d", deviceId)
                .setParameter("l", lenhId).getResultList()) {
            Object[] x = (Object[]) row;
            ra.add(new KhuonMatViews.LenhDangKy(str(x[0]), (String) x[16], str(x[1]), (String) x[2], (String) x[3], (String) x[4],
                    (String) x[5], x[6] != null ? "khach" : "nhan-vien", str(x[6] != null ? x[6] : x[7]),
                    (String) x[8], ((Number) x[9]).intValue(), (String) x[10], (String) x[11], (String) x[12],
                    iso(x[13]), (String) x[14], iso(x[15])));
        }
        return ra;
    }

    /** Huỷ lệnh còn chờ (bridge chưa lấy). */
    @Transactional
    public void huyDangKy(Long lenhId) {
        Nguoi n = nguoi();
        List<?> ds = em.createNativeQuery("select branch_id, status from face_device_commands where tenant_id = :t and id = :id")
                .setParameter("t", n.tenantId).setParameter("id", lenhId).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy lệnh.");
        Object[] r = (Object[]) ds.getFirst();
        long clb = ((Number) r[0]).longValue();
        can(n, MaQuyenSrs.FACE_PERSON_MAP, clb);
        if (!"pending".equals(r[1])) {
            throw new ProblemException(409, "Lệnh đã gửi xuống máy hoặc đã xong — không huỷ được.", null, "FACE_COMMAND_NOT_PENDING");
        }
        em.createNativeQuery("""
                        update face_device_commands set status = 'cancelled', done_at = now(), result_detail = 'Người dùng huỷ'
                         where tenant_id = :t and id = :id and status = 'pending'""")
                .setParameter("t", n.tenantId).setParameter("id", lenhId).executeUpdate();
        auditService.log("FaceDeviceCommand", lenhId, "FACE_REGISTER_CANCEL", null, null, clb);
    }

    /** Ảnh JPEG từ data URL / base64; kiểm kích thước và cạnh tối thiểu (đọc khung SOF, không cần ImageIO). */
    static byte[] docAnh(String s) {
        return readPhoto(s, CANH_TOI_THIEU);
    }

    /** Photo sent back by a device for a capture_face command: same checks as {@link #docAnh}, smaller minimum. */
    static byte[] readDevicePhoto(String s) {
        return readPhoto(s, DEVICE_PHOTO_MIN_EDGE);
    }

    private static byte[] readPhoto(String s, int minEdge) {
        String b64 = LeadFlow.trimToNull(s);
        if (b64 == null) throw ProblemException.field(400, "Thiếu ảnh khuôn mặt.", "anh", "Chọn hoặc chụp ảnh.");
        int phay = b64.indexOf(',');
        if (b64.startsWith("data:") && phay > 0) b64 = b64.substring(phay + 1);
        byte[] b;
        try {
            b = Base64.getMimeDecoder().decode(b64);
        } catch (IllegalArgumentException e) {
            throw ProblemException.field(400, "Ảnh không hợp lệ.", "anh", "Ảnh không đọc được.");
        }
        if (b.length > ANH_TOI_DA) {
            throw ProblemException.field(400, "Ảnh quá lớn.", "anh", "Tối đa " + ANH_TOI_DA / 1024 + " KB.");
        }
        int[] wh = kichThuocJpeg(b);
        if (wh == null) throw ProblemException.field(400, "Ảnh phải là JPEG.", "anh", "Chỉ nhận ảnh JPEG.");
        if (Math.min(wh[0], wh[1]) < minEdge) {
            throw ProblemException.field(400, "Ảnh quá nhỏ.", "anh", "Cạnh ngắn tối thiểu " + minEdge + " px.");
        }
        return b;
    }

    /** {rộng, cao} từ khung SOF của JPEG; không phải JPEG → null. */
    static int[] kichThuocJpeg(byte[] b) {
        if (b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) return null;
        int i = 2;
        while (i + 9 < b.length) {
            if ((b[i] & 0xFF) != 0xFF) return null;
            int m = b[i + 1] & 0xFF;
            if (m == 0xFF) {
                i++;
                continue;
            }
            int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                int h = ((b[i + 5] & 0xFF) << 8) | (b[i + 6] & 0xFF);
                int w = ((b[i + 7] & 0xFF) << 8) | (b[i + 8] & 0xFF);
                return new int[]{w, h};
            }
            if (len < 2) return null;
            i += 2 + len;
        }
        return null;
    }

    /** Kiểm quyền ghép tại máy; trả tenant (đường xử lý lại sau khi ghép). */
    public long tenantHienTai() {
        return nguoi().tenantId;
    }

    public Long nguoiHienTai() {
        return nguoi().userId;
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    record Nguoi(TenantUserPrincipal p, long tenantId, long userId) {
    }

    static Nguoi nguoi() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return new Nguoi(p, p.getActiveTenantId(), p.getUserId());
    }

    void can(Nguoi n, String quyen, long clb) {
        if (!permissionEvaluator.hasPermission(n.p, quyen, clb)) throw khongDuQuyen();
    }

    static ProblemException khongDuQuyen() {
        return new ProblemException(403, "Bạn không có quyền với máy khuôn mặt ở CLB này.", null, "PERMISSION_DENIED");
    }

    /** CLB người dùng xem được (FACE_DEVICE_MANAGE hoặc FACE_PERSON_MAP); {@code locationId} thì chỉ CLB đó. */
    @SuppressWarnings("unchecked")
    List<Long> clbDuocXem(Nguoi n, Long locationId) {
        List<Long> ra = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", n.tenantId).getResultList()) {
            long b = ((Number) o).longValue();
            if (locationId != null && locationId != b) continue;
            if (permissionEvaluator.hasPermission(n.p, MaQuyenSrs.FACE_DEVICE_MANAGE, b)
                    || permissionEvaluator.hasPermission(n.p, MaQuyenSrs.FACE_PERSON_MAP, b)) {
                ra.add(b);
            }
        }
        return ra;
    }

    /**
     * CLB người dùng làm việc khuôn mặt HỘI VIÊN được: quyền máy như {@link #clbDuocXem}, cộng thêm
     * {@code CHECKIN_PERFORM} (lễ tân đăng ký mặt hội viên và xem nhật ký vào cửa — chốt 17/11/2026). Chỉ dùng ở
     * những chỗ đã giới hạn dữ liệu vào khách / máy dành cho hội viên.
     */
    List<Long> clbHoiVien(Nguoi n, Long locationId) {
        List<Long> ra = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", n.tenantId).getResultList()) {
            long b = ((Number) o).longValue();
            if (locationId != null && locationId != b) continue;
            if (permissionEvaluator.hasPermission(n.p, MaQuyenSrs.FACE_DEVICE_MANAGE, b)
                    || permissionEvaluator.hasPermission(n.p, MaQuyenSrs.FACE_PERSON_MAP, b)
                    || permissionEvaluator.hasPermission(n.p, MaQuyenSrs.CHECKIN_PERFORM, b)) {
                ra.add(b);
            }
        }
        return ra;
    }

    private void kiemClb(Nguoi n, long clb) {
        if (em.createNativeQuery("select 1 from branches where tenant_id = :t and id = :b and is_active")
                .setParameter("t", n.tenantId).setParameter("b", clb).getResultList().isEmpty()) {
            throw ProblemException.notFound("Không tìm thấy CLB.");
        }
    }

    /** id, branch_id, system_user_id, name, purpose, model, stale_after_seconds, is_active */
    Object[] thietBi(Nguoi n, Long deviceId) {
        return thietBi(n, deviceId, false);
    }

    /** @param choHoiVien đang làm việc với hội viên → lễ tân (CHECKIN_PERFORM) cũng được (xem {@link #clbHoiVien}). */
    Object[] thietBi(Nguoi n, Long deviceId, boolean choHoiVien) {
        if (deviceId == null) throw ProblemException.notFound("Không tìm thấy máy.");
        List<?> ds = em.createNativeQuery("""
                        select id, branch_id, system_user_id, name, purpose, model, stale_after_seconds, is_active
                          from face_devices where tenant_id = :t and id = :id""")
                .setParameter("t", n.tenantId).setParameter("id", deviceId).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy máy.");
        Object[] r = (Object[]) ds.getFirst();
        long clb = ((Number) r[1]).longValue();
        if ((choHoiVien ? clbHoiVien(n, clb) : clbDuocXem(n, clb)).isEmpty()) throw khongDuQuyen();
        return r;
    }

    private KhuonMatViews.ThietBi motThietBi(Nguoi n, long id) {
        long clb = ((Number) thietBi(n, id)[1]).longValue();
        return dsThietBi(clb).stream().filter(x -> x.id().equals(String.valueOf(id))).findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy máy."));
    }

    /**
     * Tài khoản hệ thống {@code thietbi.<sn>}: tạo nếu chưa có (mật khẩu ngẫu nhiên, không ai biết), gắn vai trò
     * {@value #VAI_TRO_MAY} tại CLB. Vai trò chỉ giữ CHECKIN_PERFORM; tạo khi chưa có trong tenant.
     */
    private long taiKhoanMay(Nguoi n, String sn, long clb) {
        String login = "thietbi." + sn.toLowerCase();
        List<?> co = em.createNativeQuery("select id from users where tenant_id = :t and lower(login) = :l")
                .setParameter("t", n.tenantId).setParameter("l", login).getResultList();
        long userId;
        if (co.isEmpty()) {
            byte[] b = new byte[32];
            RANDOM.nextBytes(b);
            userId = ((Number) em.createNativeQuery("""
                            insert into users (tenant_id, login, password_hash, is_active) values (:t, :l, :h, true)
                            returning id""")
                    .setParameter("t", n.tenantId).setParameter("l", login)
                    .setParameter("h", passwordEncoder.encode(Base64.getEncoder().encodeToString(b)))
                    .getSingleResult()).longValue();
        } else {
            userId = ((Number) co.getFirst()).longValue();
        }
        List<?> vt = em.createNativeQuery("select id from app_roles where tenant_id = :t and code = :c")
                .setParameter("t", n.tenantId).setParameter("c", VAI_TRO_MAY).getResultList();
        long roleId = vt.isEmpty()
                ? ((Number) em.createNativeQuery("insert into app_roles (tenant_id, code, name) values (:t, :c, :n) returning id")
                        .setParameter("t", n.tenantId).setParameter("c", VAI_TRO_MAY).setParameter("n", TEN_VAI_TRO_MAY)
                        .getSingleResult()).longValue()
                : ((Number) vt.getFirst()).longValue();
        if (vt.isEmpty()) {
            em.createNativeQuery("""
                            insert into app_role_permissions (tenant_id, role_id, permission_id)
                            select :t, :r, p.id from permissions p where p.code = :q""")
                    .setParameter("t", n.tenantId).setParameter("r", roleId).setParameter("q", MaQuyenSrs.CHECKIN_PERFORM)
                    .executeUpdate();
        }
        em.createNativeQuery("""
                        insert into user_branch_roles (tenant_id, user_id, branch_id, role_id)
                        select :t, :u, :b, :r where not exists (select 1 from user_branch_roles
                               where tenant_id = :t and user_id = :u and branch_id = :b and role_id = :r)""")
                .setParameter("t", n.tenantId).setParameter("u", userId).setParameter("b", clb).setParameter("r", roleId)
                .executeUpdate();
        return userId;
    }

    private static KhuonMatViews.NguoiTrenMay nguoiView(Object[] r) {
        String loai = r[8] != null ? "khach" : r[11] != null ? "nhan-vien" : null;
        return new KhuonMatViews.NguoiTrenMay(str(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                ((Number) r[5]).longValue(), iso(r[6]), ((Number) r[7]).longValue(), loai, str(r[8]), (String) r[9],
                (String) r[10], str(r[11]), (String) r[12], (String) r[13], (String) r[14]);
    }

    private static String model(String v, String fallback) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return fallback;
        if (!MODELS.contains(s)) {
            throw ProblemException.field(400, "Loại máy không hợp lệ.", "model",
                    "Chọn Dahahi DAH1017 hoặc Hikvision DS-K1T670.");
        }
        return s;
    }

    private static String mucDich(String v, String macDinh) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return macDinh;
        if (!MUC_DICH.contains(s)) {
            throw ProblemException.field(400, "Mục đích máy không hợp lệ.", "mucDich",
                    "Chọn: member_checkin, staff_attendance hoặc both.");
        }
        return s;
    }

    private static BigDecimal nguong(BigDecimal v) {
        if (v == null) return null;
        if (v.signum() < 0 || v.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw ProblemException.field(400, "Ngưỡng tương đồng 0–100.", "nguongTuongDong", "Nhập 0–100 hoặc để trống.");
        }
        return v;
    }

    private static int giayCu(Integer v, int macDinh) {
        if (v == null) return macDinh;
        if (v < 60 || v > 86400) {
            throw ProblemException.field(400, "Ngưỡng sự kiện cũ 60–86400 giây.", "giayCu", "Nhập 60–86400 giây.");
        }
        return v;
    }

    private static LocalDate ngay(String s, LocalDate macDinh, String field) {
        if (LeadFlow.trimToNull(s) == null) return macDinh;
        try {
            return LocalDate.parse(s.trim());
        } catch (RuntimeException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Dạng YYYY-MM-DD.");
        }
    }

    static long id(String s, String field, String msg) {
        Long v = LeadFlow.parseIdOrNull(s);
        if (v == null) throw ProblemException.field(400, msg, field, msg);
        return v;
    }

    static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    static String iso(Object o) {
        OffsetDateTime t = ThietBiKhuonMatXuLy.odt(o);
        return t == null ? null : t.toInstant().toString();
    }
}
