package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.VanHanhViews;
import vn.vfl.crm.exception.ProblemException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vn.vfl.crm.service.crm.lead.LeadFlow.iso;
import static vn.vfl.crm.service.crm.lead.LeadFlow.str;

/**
 * Các màn vận hành của phân hệ CRM, chỉ ĐỌC — mọi thao tác ghi đi qua các lệnh có sẵn
 * của {@link LeadCommandService} (đến CLB, kết quả lịch hẹn, kết quả tập thử):
 *
 * <ul>
 *   <li>{@link #lich} — (14) lịch hẹn khách hàng: lịch hẹn tư vấn + buổi tập thử trong khoảng ngày.</li>
 *   <li>{@link #leTan} — (15) quầy lễ tân: khách dự kiến đến trong ngày và lượt đã đến.</li>
 *   <li>{@link #tapThu} — (16) danh sách buổi tập thử, đếm theo trạng thái.</li>
 *   <li>{@link #sla} — (13) bảng cảnh báo SLA lead quá hạn; ngưỡng đọc từ {@code notification_rules}.</li>
 * </ul>
 *
 * <h2>Ai thấy dòng nào</h2>
 * Mỗi dòng gắn với một lead, và chỉ hiện khi {@link LeadActorResolver.Actor#thayLead} cho phép —
 * đúng luật màn chi tiết ({@code LeadQueryService.loadLead}) dùng. Bấm vào dòng nào cũng mở
 * được chi tiết, không có dòng nào mở ra 404.
 *
 * <h2>Kiểu dữ liệu</h2>
 * Truy vấn là native SQL; mốc thời gian lấy về dạng epoch mili-giây ({@code bigint}) để không
 * phụ thuộc kiểu Hibernate trả cho {@code timestamptz}. Bộ lọc tuỳ chọn dùng giá trị 0 làm
 * "không lọc" để không phải bind tham số null.
 */
@Service
public class LeadVanHanhService {

    /** Đặt ngưỡng SLA: cùng mức với đặt chỉ tiêu doanh số. */
    static final String DAT_NGUONG = "hasAnyRole('ADMIN','DIRECTOR','MANAGER')";

    /** Khoảng ngày tối đa của một lần xem lịch / danh sách tập thử. */
    private static final int LICH_TOI_DA_NGAY = 62;
    private static final int TAP_THU_TOI_DA_NGAY = 93;

    /** Số cảnh báo SLA trả về tối đa (đếm theo loại vẫn tính đủ). */
    private static final int SLA_TOI_DA = 1000;
    /** Quá hạn từ chừng này phút trở lên thì coi là nghiêm trọng. */
    private static final long SLA_NGHIEM_TRONG_PHUT = 24 * 60;

    /** Loại cảnh báo SLA → event_code trong notification_rules, theo thứ tự hiển thị. */
    static final Map<String, String> SLA_EVENT = orderedMap(
            "chua-giao", "LEAD_SLA_CHUA_GIAO",
            "chua-lien-he", "LEAD_SLA_CHUA_LIEN_HE",
            "qua-han-cham-soc", "LEAD_SLA_QUA_HAN_CHAM_SOC",
            "hen-chua-cap-nhat", "LEAD_SLA_HEN_CHUA_CAP_NHAT",
            "tap-thu-chua-ket-qua", "LEAD_SLA_TAP_THU_CHUA_KET_QUA");

    /**
     * Ngưỡng mặc định (phút) khi tenant chưa cấu hình. Chưa giao / chưa liên hệ = 30 phút
     * theo BR-04 của SRS; quá hạn chăm sóc = 0 (đúng bộ lọc nhanh "Quá hạn" của màn Lead).
     */
    static final Map<String, Integer> SLA_MAC_DINH = Map.of(
            "chua-giao", 30,
            "chua-lien-he", 30,
            "qua-han-cham-soc", 0,
            "hen-chua-cap-nhat", 60,
            "tap-thu-chua-ket-qua", 120);

    private static final Map<String, String> SLA_TEN = Map.of(
            "chua-giao", "Lead chưa giao sale",
            "chua-lien-he", "Lead chưa được liên hệ",
            "qua-han-cham-soc", "Quá hạn chăm sóc",
            "hen-chua-cap-nhat", "Lịch hẹn đã qua chưa cập nhật",
            "tap-thu-chua-ket-qua", "Buổi tập thử chưa ghi kết quả");

    /** bookings.status của buổi tập thử còn chờ kết quả. */
    private static final Set<String> TAP_THU_CHO = Set.of("booked", "checked_in");

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;

    public LeadVanHanhService(LeadActorResolver actors) {
        this.actors = actors;
    }

    /* ════════════════════════ (14) Lịch hẹn ════════════════════════ */

    /**
     * Lịch hẹn tư vấn và buổi tập thử có giờ bắt đầu trong [tuNgay, denNgay] (tính cả hai đầu,
     * theo múi giờ CLB đang lọc, không lọc CLB thì giờ Việt Nam).
     *
     * @param loai {@code hen} | {@code tap-thu} | trống = cả hai
     */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public List<VanHanhViews.MucLich> lich(String tuNgay, String denNgay, String locationId,
                                           String nhanVienId, String loai) {
        LeadActorResolver.Actor actor = actors.current();
        long loc = idLoc(locationId);
        ZoneId zone = zoneCua(actor, loc);
        LocalDate homNay = LocalDate.now(zone);
        LocalDate tu = ngay(tuNgay, "tuNgay", homNay);
        LocalDate den = ngay(denNgay, "denNgay", tu.plusDays(6));
        kiemKhoang(tu, den, LICH_TOI_DA_NGAY);

        String l = LeadFlow.trimToNull(loai);
        if (l != null && !"hen".equals(l) && !"tap-thu".equals(l)) {
            throw ProblemException.field(400, "Loại lịch không hợp lệ.", "loai", "Chọn lịch hẹn hoặc tập thử.");
        }
        return mucLich(actor, tu.atStartOfDay(zone).toOffsetDateTime(),
                den.plusDays(1).atStartOfDay(zone).toOffsetDateTime(),
                loc, idLoc(nhanVienId), l == null || "hen".equals(l), l == null || "tap-thu".equals(l));
    }

    /* ════════════════════════ (15) Lễ tân ════════════════════════ */

    /** Một ngày ở quầy: khách dự kiến đến (hẹn + tập thử) và lượt đã ghi nhận đến. */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public VanHanhViews.LeTanNgay leTan(String locationId, String ngayXem) {
        LeadActorResolver.Actor actor = actors.current();
        long loc = idLoc(locationId);
        ZoneId zone = zoneCua(actor, loc);
        LocalDate ngay = ngay(ngayXem, "ngay", LocalDate.now(zone));
        OffsetDateTime tu = ngay.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime den = ngay.plusDays(1).atStartOfDay(zone).toOffsetDateTime();

        List<VanHanhViews.MucLich> duKien = mucLich(actor, tu, den, loc, 0L, true, true);

        Query q = em.createNativeQuery(SQL_LUOT_DEN);
        q.setParameter("t", actor.tenantId());
        q.setParameter("tu", tu);
        q.setParameter("den", den);
        q.setParameter("loc", loc);
        List<VanHanhViews.LuotDenNgay> daDen = new ArrayList<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            Long leadBranch = lng(r[3]);
            Long sale = lng(r[4]);
            if (r[1] != null ? !actor.thayLead(leadBranch, sale) : !actor.canSee(lng(r[8]))) continue;
            daDen.add(new VanHanhViews.LuotDenNgay(
                    str(lng(r[0])), str(lng(r[1])), s(r[2]),
                    s(r[5]), s(r[6]), s(r[7]),
                    str(lng(r[8])), s(r[9]),
                    isoMs(r[10]), s(r[11]), s(r[12]), s(r[13]), s(r[14])));
        }
        return new VanHanhViews.LeTanNgay(ngay.toString(), duKien, daDen);
    }

    /* ════════════════════════ (16) Tập thử ════════════════════════ */

    /**
     * Buổi tập thử trong khoảng ngày. Đếm theo trạng thái tính TRƯỚC khi lọc trạng thái,
     * để các thẻ đếm trên màn không đổi khi người dùng bấm lọc.
     *
     * @param trangThai booked | checked_in | completed | no_show | cancelled | cho-ket-qua | trống
     * @param loaiTapThu club | pt | trống
     */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public VanHanhViews.DanhSachTapThu tapThu(String tuNgay, String denNgay, String locationId,
                                              String trangThai, String loaiTapThu) {
        LeadActorResolver.Actor actor = actors.current();
        long loc = idLoc(locationId);
        ZoneId zone = zoneCua(actor, loc);
        LocalDate homNay = LocalDate.now(zone);
        LocalDate tu = ngay(tuNgay, "tuNgay", homNay.minusDays(6));
        LocalDate den = ngay(denNgay, "denNgay", homNay.plusDays(7));
        kiemKhoang(tu, den, TAP_THU_TOI_DA_NGAY);

        String loai = LeadFlow.trimToNull(loaiTapThu);
        if (loai != null && !"club".equals(loai) && !"pt".equals(loai)) {
            throw ProblemException.field(400, "Loại tập thử không hợp lệ.", "loai", "Chọn Club hoặc PT.");
        }
        String tt = LeadFlow.trimToNull(trangThai);

        List<VanHanhViews.MucLich> tatCa = mucLich(actor, tu.atStartOfDay(zone).toOffsetDateTime(),
                den.plusDays(1).atStartOfDay(zone).toOffsetDateTime(), loc, 0L, false, true);

        Map<String, Long> dem = new LinkedHashMap<>();
        for (String k : List.of("booked", "checked_in", "completed", "no_show", "cancelled", "cho-ket-qua")) {
            dem.put(k, 0L);
        }
        List<VanHanhViews.MucLich> items = new ArrayList<>();
        for (VanHanhViews.MucLich m : tatCa) {
            if (loai != null && !loai.equals(m.loaiTapThu())) continue;
            dem.merge(m.trangThai(), 1L, Long::sum);
            if (m.choKetQua()) dem.merge("cho-ket-qua", 1L, Long::sum);
            if (tt == null
                    || tt.equals(m.trangThai())
                    || ("cho-ket-qua".equals(tt) && m.choKetQua())) {
                items.add(m);
            }
        }
        return new VanHanhViews.DanhSachTapThu(items, dem);
    }

    /* ════════════════════════ Truy vấn lịch dùng chung ════════════════════════ */

    private List<VanHanhViews.MucLich> mucLich(LeadActorResolver.Actor actor, OffsetDateTime tu, OffsetDateTime den,
                                               long loc, long nv, boolean hen, boolean tapThu) {
        List<String> parts = new ArrayList<>();
        if (hen) parts.add(SQL_HEN);
        if (tapThu) parts.add(SQL_TAP_THU);
        if (parts.isEmpty()) return List.of();

        Query q = em.createNativeQuery(String.join(" union all ", parts));
        q.setParameter("t", actor.tenantId());
        q.setParameter("tu", tu);
        q.setParameter("den", den);
        q.setParameter("loc", loc);
        q.setParameter("nv", nv);

        List<VanHanhViews.MucLich> out = new ArrayList<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            if (!actor.thayLead(lng(r[4]), lng(r[5]))) continue;

            String loai = s(r[0]);
            String stage = s(r[3]);
            boolean laTapThu = "tap-thu".equals(loai);
            String trangThai = laTapThu ? LeadQueryService.trangThaiTapThu(s(r[15])) : s(r[15]);
            boolean moiNhat = Boolean.TRUE.equals(r[21]);
            boolean dangMo = LeadFlow.dangMo(stage);
            boolean cho = laTapThu ? TAP_THU_CHO.contains(trangThai) : "scheduled".equals(trangThai);
            Integer buoi = r[20] == null ? null : ((Number) r[20]).intValue();

            out.add(new VanHanhViews.MucLich(
                    str(lng(r[1])), loai, str(lng(r[2])), stage,
                    s(r[6]), s(r[7]), s(r[8]),
                    str(lng(r[9])), s(r[10]),
                    isoMs(r[11]), isoMs(r[12]),
                    str(lng(r[13])), s(r[14]),
                    trangThai, s(r[16]),
                    s(r[17]),
                    laTapThu ? ("pt".equals(s(r[18])) ? "pt" : "club") : null,
                    s(r[19]),
                    buoi,
                    moiNhat,
                    moiNhat && dangMo && cho,
                    !laTapThu && moiNhat && "scheduled".equals(trangThai)
                            && dangMo));
        }
        out.sort(Comparator.comparing(VanHanhViews.MucLich::batDau)
                .thenComparing(VanHanhViews.MucLich::loai)
                .thenComparing(VanHanhViews.MucLich::id));
        return out;
    }

    /** Lịch hẹn tư vấn của lead. Ghi chú: lý do vắng/huỷ nếu có, không thì ghi chú lúc đặt. */
    private static final String SQL_HEN = """
            select 'hen' as loai, a.id, l.id as lead_id, l.stage, l.branch_id as lead_branch_id,
                   l.assigned_sale_id, c.full_name, c.phone, c.customer_code,
                   a.branch_id, br.name as branch_name,
                   cast(floor(extract(epoch from a.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from a.ends_at) * 1000) as bigint) as ket_thuc,
                   e.id as nv_id, e.full_name as nv_ten,
                   a.status, coalesce(a.cancellation_reason, a.outcome) as ghi_chu,
                   cast(null as varchar) as trial_code, cast(null as varchar) as session_kind,
                   cast(null as varchar) as ket_qua, cast(null as integer) as buoi_so,
                   (a.id = (select max(a2.id) from consultation_appointments a2 where a2.lead_id = l.id)) as moi_nhat
              from consultation_appointments a
              join leads l on l.id = a.lead_id
              join customers c on c.id = l.customer_id
              join branches br on br.id = a.branch_id
              join employees e on e.id = a.employee_id
             where a.tenant_id = :t and a.starts_at >= :tu and a.starts_at < :den
               and (:loc = 0 or a.branch_id = :loc)
               and (:nv = 0 or a.employee_id = :nv)
            """;

    /** Buổi tập thử của lead. HLV = nhân viên đầu tiên của buổi (giống màn chi tiết lead). */
    private static final String SQL_TAP_THU = """
            select 'tap-thu' as loai, bk.id, l.id as lead_id, l.stage, l.branch_id as lead_branch_id,
                   l.assigned_sale_id, c.full_name, c.phone, c.customer_code,
                   ss.branch_id, br.name as branch_name,
                   cast(floor(extract(epoch from ss.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from ss.ends_at) * 1000) as bigint) as ket_thuc,
                   hlv.id as nv_id, hlv.full_name as nv_ten,
                   bk.status, coalesce(bk.cancel_reason, bk.notes) as ghi_chu,
                   bk.trial_code, ss.session_kind, tro.code as ket_qua,
                   cast(bk.trial_session_no as integer) as buoi_so,
                   (bk.id = (select max(b2.id) from bookings b2 where b2.lead_id = l.id and b2.is_trial)) as moi_nhat
              from bookings bk
              join sessions ss on ss.id = bk.session_id
              join leads l on l.id = bk.lead_id
              join customers c on c.id = l.customer_id
              join branches br on br.id = ss.branch_id
              left join trial_outcomes tro on tro.id = bk.trial_outcome_id
              left join lateral (
                    select e.id, e.full_name
                      from session_staff st
                      join employees e on e.id = st.employee_id
                     where st.session_id = ss.id
                     order by st.id
                     limit 1) hlv on true
             where bk.tenant_id = :t and bk.is_trial
               and ss.starts_at >= :tu and ss.starts_at < :den
               and (:loc = 0 or ss.branch_id = :loc)
               and (:nv = 0 or hlv.id = :nv)
            """;

    /** Lượt đến CLB trong khoảng (lễ tân). Lượt không gắn lead vẫn hiện với người thấy CLB đó. */
    private static final String SQL_LUOT_DEN = """
            select v.id, l.id as lead_id, l.stage, l.branch_id as lead_branch_id, l.assigned_sale_id,
                   c.full_name, c.phone, c.customer_code,
                   v.branch_id, br.name as branch_name,
                   cast(floor(extract(epoch from v.arrived_at) * 1000) as bigint) as den_luc,
                   rec.full_name as le_tan, sal.full_name as sale, pt.full_name as pt, v.notes
              from club_visits v
              join customers c on c.id = v.customer_id
              join branches br on br.id = v.branch_id
              left join leads l on l.id = v.lead_id
              left join employees rec on rec.id = v.reception_employee_id
              left join employees sal on sal.id = v.sale_employee_id
              left join employees pt on pt.id = v.pt_employee_id
             where v.tenant_id = :t and v.arrived_at >= :tu and v.arrived_at < :den
               and (:loc = 0 or v.branch_id = :loc)
             order by v.arrived_at desc, v.id desc
            """;

    /* ════════════════════════ (13) SLA ════════════════════════ */

    /**
     * Lead đang mở vi phạm ngưỡng SLA. Năm loại:
     * <ul>
     *   <li>{@code chua-giao}: chưa giao sale, tính từ lúc tạo lead.</li>
     *   <li>{@code chua-lien-he}: lead mới / đang chăm sóc chưa có cuộc gọi, tin nhắn, gặp mặt,
     *       lịch hẹn hay lượt đến nào, tính từ lúc tạo lead.</li>
     *   <li>{@code qua-han-cham-soc}: quá giờ hẹn chăm sóc ({@code next_follow_up_at}). Lead đang
     *       chờ kết quả lịch hẹn / buổi tập thử không tính ở đây mà ở hai loại dưới.</li>
     *   <li>{@code hen-chua-cap-nhat}: lịch hẹn mới nhất vẫn "đã hẹn" sau giờ kết thúc.</li>
     *   <li>{@code tap-thu-chua-ket-qua}: buổi tập thử mới nhất chưa có kết quả sau giờ kết thúc.</li>
     * </ul>
     * Ngưỡng: quy tắc {@code notification_rules} khớp nhất (CLB + nguồn &gt; CLB &gt; nguồn &gt; chung),
     * không có thì {@link #SLA_MAC_DINH}. Lead chưa gắn CLB hiện ở mọi bộ lọc CLB, như màn Lead.
     */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public VanHanhViews.BangSla sla(String locationId) {
        LeadActorResolver.Actor actor = actors.current();
        long loc = idLoc(locationId);
        List<QuyTac> quyTac = quyTac(actor.tenantId());

        Query q = em.createNativeQuery(SQL_SLA);
        q.setParameter("t", actor.tenantId());
        q.setParameter("loc", loc);

        long bayGio = System.currentTimeMillis();
        Map<String, Long> dem = new LinkedHashMap<>();
        SLA_EVENT.keySet().forEach(k -> dem.put(k, 0L));
        List<VanHanhViews.CanhBaoSla> items = new ArrayList<>();
        long nghiemTrong = 0;
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            Long leadBranch = lng(r[3]);
            Long sale = lng(r[4]);
            if (!actor.thayLead(leadBranch, sale)) continue;

            String loai = s(r[0]);
            QuyTac ap = apDung(quyTac, loai, leadBranch, lng(r[5]));
            int nguong = ap != null ? ap.phut() : SLA_MAC_DINH.get(loai);
            long moc = ((Number) r[12]).longValue();
            long han = moc + nguong * 60_000L;
            if (han >= bayGio) continue;

            long qua = (bayGio - han) / 60_000L;
            boolean nang = qua >= SLA_NGHIEM_TRONG_PHUT || (ap != null && "critical".equals(ap.mucDo()));
            dem.merge(loai, 1L, Long::sum);
            if (nang) nghiemTrong++;
            items.add(new VanHanhViews.CanhBaoSla(
                    loai, str(lng(r[1])), s(r[2]),
                    s(r[6]), s(r[7]), s(r[8]),
                    str(leadBranch), s(r[9]),
                    str(sale), s(r[10]), s(r[11]),
                    isoMs(moc), isoMs(han), nguong, qua,
                    nang ? "critical" : "warning"));
        }
        items.sort(Comparator.comparingLong(VanHanhViews.CanhBaoSla::quaPhut).reversed()
                .thenComparing(VanHanhViews.CanhBaoSla::leadId));
        boolean cat = items.size() > SLA_TOI_DA;
        List<VanHanhViews.CanhBaoSla> tra = cat ? List.copyOf(items.subList(0, SLA_TOI_DA)) : items;

        return new VanHanhViews.BangSla(iso(LeadFlow.now()), nguongHienThi(quyTac, loc == 0 ? null : loc),
                tra, dem, nghiemTrong, cat);
    }

    /**
     * Đặt (hoặc bỏ) ngưỡng của một loại cảnh báo, cho một CLB hoặc chung cả đơn vị.
     * Ngưỡng chung chỉ người có phạm vi toàn đơn vị đặt được; ngưỡng CLB thì phải phụ trách CLB đó.
     * Bỏ ngưỡng = tắt quy tắc ({@code is_active = false}), không xoá, để giữ lịch sử.
     */
    @Transactional
    @PreAuthorize(DAT_NGUONG)
    public VanHanhViews.BangSla datNguong(VanHanhViews.DatNguongSla in) {
        LeadActorResolver.Actor actor = actors.current();
        String loai = in == null ? null : LeadFlow.trimToNull(in.loai());
        if (loai == null || !SLA_EVENT.containsKey(loai)) {
            throw ProblemException.field(400, "Loại cảnh báo không hợp lệ.", "loai", "Chọn loại cảnh báo.");
        }
        Integer phut = in.phut();
        if (phut != null && (phut < 0 || phut > 30 * 24 * 60)) {
            throw ProblemException.field(400, "Ngưỡng không hợp lệ.", "phut", "Ngưỡng từ 0 đến 43.200 phút (30 ngày).");
        }
        String locRaw = LeadFlow.trimToNull(in.locationId());
        Long loc = locRaw == null ? null : LeadFlow.parseIdOrNull(locRaw);
        if (locRaw != null && loc == null) {
            throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "CLB không hợp lệ.");
        }
        if (loc == null ? actor.branchScope() != null : !actor.canSee(loc)) {
            throw new ProblemException(403, loc == null
                    ? "Chỉ người quản lý toàn đơn vị mới đặt được ngưỡng chung."
                    : "Bạn không phụ trách CLB này.");
        }
        if (loc != null) {
            Number co = (Number) em.createNativeQuery(
                            "select count(*) from branches where tenant_id = :t and id = :b")
                    .setParameter("t", actor.tenantId())
                    .setParameter("b", loc)
                    .getSingleResult();
            if (co.longValue() == 0) throw ProblemException.notFound("Không tìm thấy CLB.");
        }

        String code = "LEAD_SLA:" + loai + ":" + (loc == null ? "ALL" : String.valueOf(loc));
        if (phut == null || phut == 0) {
            em.createNativeQuery("update notification_rules set is_active = false, updated_at = now() "
                            + "where tenant_id = :t and code = :code and is_active")
                    .setParameter("t", actor.tenantId())
                    .setParameter("code", code)
                    .executeUpdate();
        } else {
            Query up = em.createNativeQuery(loc == null ? SQL_DAT_NGUONG_CHUNG : SQL_DAT_NGUONG_CLB);
            up.setParameter("t", actor.tenantId());
            up.setParameter("code", code);
            up.setParameter("name", "SLA · " + SLA_TEN.get(loai));
            up.setParameter("ev", SLA_EVENT.get(loai));
            up.setParameter("phut", phut);
            up.setParameter("u", actor.userId());
            if (loc != null) up.setParameter("b", loc);
            up.executeUpdate();
        }
        em.flush();
        return sla(loc == null ? null : String.valueOf(loc));
    }

    private static final String SQL_DAT_NGUONG_CHUNG = """
            insert into notification_rules
                   (tenant_id, code, name, event_code, threshold_minutes, recipient_kind, severity, is_active, created_by)
            values (:t, :code, :name, :ev, :phut, 'assignee', 'warning', true, :u)
            on conflict (tenant_id, code) do update
               set threshold_minutes = excluded.threshold_minutes, is_active = true, updated_at = now()
            """;

    private static final String SQL_DAT_NGUONG_CLB = """
            insert into notification_rules
                   (tenant_id, code, name, event_code, branch_id, threshold_minutes, recipient_kind, severity, is_active, created_by)
            values (:t, :code, :name, :ev, :b, :phut, 'assignee', 'warning', true, :u)
            on conflict (tenant_id, code) do update
               set threshold_minutes = excluded.threshold_minutes, is_active = true, updated_at = now()
            """;

    /** Một ứng viên vi phạm cho mỗi (lead, loại) mà mốc đã qua; so ngưỡng làm ở Java. */
    private static final String SQL_SLA = """
            select x.loai, l.id, l.stage, l.branch_id, l.assigned_sale_id, l.source_id,
                   c.full_name, c.phone, c.customer_code,
                   br.name as branch_name, e.full_name as sale_name, s.name as source_name,
                   cast(floor(extract(epoch from x.moc) * 1000) as bigint) as moc
              from leads l
              join customers c on c.id = l.customer_id
              left join branches br on br.id = l.branch_id
              left join employees e on e.id = l.assigned_sale_id
              left join lead_sources s on s.id = l.source_id
              join lateral (
                    select 'chua-giao' as loai, l.created_at as moc
                     where l.assigned_sale_id is null
                    union all
                    select 'chua-lien-he', l.created_at
                     where l.stage in ('new', 'assigned')
                       and not exists (select 1 from lead_activities h
                                        where h.lead_id = l.id and h.activity_type in ('call', 'message', 'meeting'))
                       and not exists (select 1 from consultation_appointments a where a.lead_id = l.id)
                       and not exists (select 1 from club_visits v where v.lead_id = l.id)
                    union all
                    select 'qua-han-cham-soc', l.next_follow_up_at
                     where l.next_follow_up_at is not null
                       and not exists (select 1 from consultation_appointments a
                                        where a.id = (select max(a2.id) from consultation_appointments a2 where a2.lead_id = l.id)
                                          and a.status = 'scheduled')
                       and not exists (select 1 from bookings bk
                                        where bk.id = (select max(b2.id) from bookings b2 where b2.lead_id = l.id and b2.is_trial)
                                          and bk.status in ('pending', 'confirmed', 'waitlisted', 'checked_in'))
                    union all
                    select 'hen-chua-cap-nhat', a.ends_at
                      from consultation_appointments a
                     where a.id = (select max(a2.id) from consultation_appointments a2 where a2.lead_id = l.id)
                       and a.status = 'scheduled'
                    union all
                    select 'tap-thu-chua-ket-qua', ss.ends_at
                      from bookings bk
                      join sessions ss on ss.id = bk.session_id
                     where bk.id = (select max(b2.id) from bookings b2 where b2.lead_id = l.id and b2.is_trial)
                       and bk.status in ('pending', 'confirmed', 'waitlisted', 'checked_in')
                   ) x on true
             where l.tenant_id = :t
               and l.stage not in ('won', 'lost')
               and x.moc < now()
               and (:loc = 0 or l.branch_id is null or l.branch_id = :loc)
             order by x.moc
             limit 20000
            """;

    /** notification_rules đang bật của các loại SLA lead. */
    private record QuyTac(long id, String loai, Long branchId, Long sourceId, int phut, String mucDo) {}

    private List<QuyTac> quyTac(Long tenantId) {
        Map<String, String> loaiCuaEvent = new LinkedHashMap<>();
        SLA_EVENT.forEach((loai, ev) -> loaiCuaEvent.put(ev, loai));
        List<QuyTac> out = new ArrayList<>();
        for (Object row : em.createNativeQuery("select r.id, r.event_code, r.branch_id, r.lead_source_id, "
                        + "r.threshold_minutes, r.severity from notification_rules r "
                        + "where r.tenant_id = :t and r.is_active and r.threshold_minutes is not null "
                        + "and r.event_code in (:ev) order by r.id")
                .setParameter("t", tenantId)
                .setParameter("ev", List.copyOf(SLA_EVENT.values()))
                .getResultList()) {
            Object[] r = (Object[]) row;
            out.add(new QuyTac(lng(r[0]), loaiCuaEvent.get(s(r[1])), lng(r[2]), lng(r[3]),
                    ((Number) r[4]).intValue(), s(r[5])));
        }
        return out;
    }

    /** Quy tắc khớp nhất cho một lead: CLB + nguồn &gt; CLB &gt; nguồn &gt; chung; trùng mức thì quy tắc mới hơn. */
    private static QuyTac apDung(List<QuyTac> rules, String loai, Long branchId, Long sourceId) {
        QuyTac best = null;
        int bestScore = -1;
        for (QuyTac r : rules) {
            if (!loai.equals(r.loai())) continue;
            if (r.branchId() != null && !r.branchId().equals(branchId)) continue;
            if (r.sourceId() != null && !r.sourceId().equals(sourceId)) continue;
            int score = (r.branchId() != null ? 2 : 0) + (r.sourceId() != null ? 1 : 0);
            if (score >= bestScore) {
                best = r;
                bestScore = score;
            }
        }
        return best;
    }

    /** Ngưỡng áp dụng cho lead KHÔNG theo nguồn riêng ở CLB đang xem (null = chung). */
    private static List<VanHanhViews.NguongSla> nguongHienThi(List<QuyTac> rules, Long loc) {
        List<VanHanhViews.NguongSla> out = new ArrayList<>();
        for (String loai : SLA_EVENT.keySet()) {
            QuyTac chung = null;
            QuyTac clb = null;
            for (QuyTac r : rules) { // rules theo id tăng dần: quy tắc sau đè quy tắc trước
                if (!loai.equals(r.loai()) || r.sourceId() != null) continue;
                if (r.branchId() == null) chung = r;
                else if (r.branchId().equals(loc)) clb = r;
            }
            QuyTac best = clb != null ? clb : chung;
            int macDinh = SLA_MAC_DINH.get(loai);
            out.add(new VanHanhViews.NguongSla(loai,
                    best == null ? macDinh : best.phut(), macDinh, best == null,
                    best == null ? null : str(best.branchId())));
        }
        return out;
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    /** Id lọc: trống = 0 (không lọc); sai định dạng = -1 (không khớp gì). */
    private static long idLoc(String v) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return 0L;
        Long id = LeadFlow.parseIdOrNull(s);
        return id == null || id <= 0 ? -1L : id;
    }

    /** Múi giờ để cắt ngày: CLB đang lọc, không lọc thì giờ Việt Nam. */
    private ZoneId zoneCua(LeadActorResolver.Actor actor, long loc) {
        if (loc <= 0) return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        Object tz = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", actor.tenantId())
                .setParameter("b", loc)
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        try {
            return ZoneId.of(tz == null ? LeadFlow.MUI_GIO_MAC_DINH : tz.toString());
        } catch (Exception e) {
            return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        }
    }

    private static LocalDate ngay(String v, String field, LocalDate macDinh) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return macDinh;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày phải có dạng YYYY-MM-DD.");
        }
    }

    private static void kiemKhoang(LocalDate tu, LocalDate den, int toiDa) {
        if (tu.isAfter(den)) {
            throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "denNgay",
                    "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        if (ChronoUnit.DAYS.between(tu, den) >= toiDa) {
            throw ProblemException.field(400, "Khoảng ngày quá dài.", "denNgay",
                    "Xem tối đa " + toiDa + " ngày một lần.");
        }
    }

    private static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static String s(Object o) {
        return o == null ? null : o.toString();
    }

    private static String isoMs(Object epochMs) {
        if (epochMs == null) return null;
        return iso(Instant.ofEpochMilli(((Number) epochMs).longValue()).atOffset(ZoneOffset.UTC));
    }

    private static Map<String, String> orderedMap(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return java.util.Collections.unmodifiableMap(m);
    }
}
