package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.HieuSuatViews;
import vn.vfl.crm.dto.lead.HieuSuatViews.ChiSo;
import vn.vfl.crm.dto.lead.HieuSuatViews.ChiSoNguon;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.entity.kpi.KpiTarget;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static vn.vfl.crm.service.crm.lead.LeadFlow.str;

/**
 * Hiệu suất bán hàng (dashboard lead của Quản lý), "Hiệu suất của tôi" (Sale/PT),
 * báo cáo theo nguồn và chỉ tiêu doanh số tháng.
 *
 * <h3>Định nghĩa chỉ số — một kỳ = một tháng theo giờ Việt Nam</h3>
 * <ul>
 *   <li><b>leadNhan</b>: số lead được GIAO cho người đó trong kỳ (lead_owner_history.valid_from
 *       trong kỳ, mỗi lead tính một lần/người). Đội: mỗi lead tính một lần.</li>
 *   <li><b>daLienHe / daBookHen / daLenClb / tapThu / chot</b>: trong số lead nhận đó, bao nhiêu
 *       lead ĐÃ TỪNG tới bước ấy (tính tới hôm nay). "Tới bước" = stage hiện tại, lịch sử stage
 *       hoặc bằng chứng (lịch hẹn, lượt đến, buổi tập thử). Phễu luôn giảm dần: khách walk-in
 *       lên thẳng CLB vẫn tính là đã qua bước book hẹn. Liên hệ = có hoạt động gọi/nhắn/gặp,
 *       hoặc đã tới bước book hẹn trở lên. Giao sale tự đẩy Mới → Đã giao nên Đã giao KHÔNG
 *       phải bằng chứng liên hệ.</li>
 *   <li><b>phanHoiTbPhut</b>: TB số phút từ lúc giao tới hoạt động gọi/nhắn/gặp đầu tiên SAU lúc
 *       giao. null = chưa lead nào được liên hệ.</li>
 *   <li><b>doanhSoDaThu</b>: phiếu thu đã xác nhận (thu − chi) có NGÀY THU trong kỳ. Ghi cho NGƯỜI BÁN
 *       được gán trên hợp đồng ({@code sales_attributions}); hợp đồng chưa gán thì cho sale phụ trách
 *       lead. Không bao giờ cho người lập hợp đồng (31/10).</li>
 *   <li><b>soHopDong</b>: hợp đồng gắn lead (không huỷ) BÁN trong kỳ, ghi cho người như trên.</li>
 *   <li><b>Đồng bán (30/10)</b>: hợp đồng khai 2 sale bán ({@code sales_attributions}) thì doanh số chia
 *       đều theo số người, mỗi người được tính 1 hợp đồng, và người không giữ lead được cộng thêm 1
 *       vào cột Chốt. Số của cả đội vẫn đếm mỗi hợp đồng / lead một lần.</li>
 *   <li><b>chiTieu</b>: kpi_targets scope = employee, chỉ số {@value #METRIC}, cơ sở {@value #BASIS}.</li>
 *   <li><b>quaHanChamSoc</b>: lead đang mở của người đó có hẹn chăm sóc đã qua — số tại lúc gọi.</li>
 * </ul>
 *
 * Người bán = Sale và PT trong phạm vi CLB (cùng nguồn với danh mục lead), cộng thêm người
 * khác có lead trong kỳ để số của đội không bị hụt.
 */
@Service
public class LeadHieuSuatService {

    /** GĐ 1 (SRS v1.0): REPORT_SALES; ai giữ REPORT_VIEW vẫn được tính (MaQuyenSrs). */
    static final String QUAN_LY = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('REPORT_SALES')";
    static final String DAT_CHI_TIEU = "hasAnyRole('ADMIN','DIRECTOR','MANAGER')";

    public static final String METRIC = "doanh_so_da_thu";
    public static final String BASIS = "cash_collected";

    static final ZoneId VN = ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
    private static final Pattern KY = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    private static final List<String> VAI_TRO_SALE = List.of("MANAGER", "LEADER", "STAFF", "SALE");
    private static final List<String> VIEC_SALE = List.of("SALE", "CS");
    private static final List<String> VAI_TRO_PT = List.of("COACH", "PT_MANAGER");
    private static final List<String> VIEC_PT = List.of("PT", "GIAO_VIEN");

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService queries;

    public LeadHieuSuatService(LeadActorResolver actors, LeadQueryService queries) {
        this.actors = actors;
        this.queries = queries;
    }

    /* ════════════════════════ Kỳ ════════════════════════ */

    /** Một tháng theo giờ Việt Nam: [tu, den). */
    record Ky(YearMonth thang, OffsetDateTime tu, OffsetDateTime den) {

        static Ky of(String ky) {
            String v = LeadFlow.trimToNull(ky);
            YearMonth ym;
            if (v == null) {
                ym = YearMonth.now(VN);
            } else if (KY.matcher(v).matches()) {
                ym = YearMonth.parse(v);
            } else {
                throw ProblemException.field(400, "Kỳ không hợp lệ.", "ky", "Kỳ phải có dạng YYYY-MM.");
            }
            return of(ym);
        }

        static Ky of(YearMonth ym) {
            return new Ky(ym,
                    ym.atDay(1).atStartOfDay(VN).toOffsetDateTime(),
                    ym.plusMonths(1).atDay(1).atStartOfDay(VN).toOffsetDateTime());
        }

        Ky truoc() {
            return of(thang.minusMonths(1));
        }

        String ma() {
            return thang.toString();
        }

        /** Số ngày còn lại của kỳ tính từ hôm nay — khớp soNgayConLai() của hieuSuat.ts. */
        int soNgayConLai() {
            LocalDate homNay = LocalDate.now(VN);
            LocalDate dau = thang.atDay(1);
            LocalDate cuoi = thang.atEndOfMonth();
            if (homNay.isAfter(cuoi)) return 0;
            if (homNay.isBefore(dau)) return cuoi.getDayOfMonth();
            return cuoi.getDayOfMonth() - homNay.getDayOfMonth();
        }
    }

    /** Người bán trong phạm vi. vaiTro: SALE | PT. */
    record Nguoi(Long id, String hoTen, String vaiTro, Long branchId) {}

    /* ════════════════════════ GET /lead/hieu-suat ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(QUAN_LY)
    public HieuSuatViews.HieuSuatLead tongHop(String ky, String locationId, String vaiTro) {
        LeadActorResolver.Actor actor = actors.current();
        Ky k = Ky.of(ky);
        Long loc = clb(actor, locationId);
        String vt = vaiTroLoc(vaiTro);

        List<Nguoi> ds = nguoiBan(actor, loc, k).stream()
                .filter(n -> vt == null || vt.equals(n.vaiTro()))
                .toList();
        List<Long> ids = ds.stream().map(Nguoi::id).toList();

        Map<Long, ChiSo> nay = chiSoTheoNguoi(actor.tenantId(), ids, k);
        ChiSo doi = chiSoDoi(actor.tenantId(), ids, k, nay);
        Ky kt = k.truoc();
        ChiSo doiTruoc = chiSoDoi(actor.tenantId(), ids, kt, chiSoTheoNguoi(actor.tenantId(), ids, kt));

        List<HieuSuatViews.NguoiBan> nguoiBan = ds.stream()
                .map(n -> nguoiBanView(n, nay.getOrDefault(n.id(), ChiSo.RONG)))
                .toList();
        return new HieuSuatViews.HieuSuatLead(k.ma(), kt.ma(), k.soNgayConLai(), doi, doiTruoc, nguoiBan);
    }

    /* ════════════════════════ GET /lead/hieu-suat/quay-lai ════════════════════════ */

    /**
     * S-30B — how many times each person sent a lead back to an earlier step in the month. Counts the
     * history rows written by {@code quayLai} (key prefix {@link LeadFlow#KHOA_QUAY_LAI}); the automatic
     * Appointment → Contacted move is not counted.
     */
    @Transactional(readOnly = true)
    @PreAuthorize(QUAN_LY)
    public HieuSuatViews.BaoCaoQuayLai quayLaiTheoNguoi(String ky, String locationId) {
        LeadActorResolver.Actor actor = actors.current();
        Ky k = Ky.of(ky);
        Long loc = clb(actor, locationId);
        Set<Long> scope = actor.branchScope();
        StringBuilder sql = new StringBuilder("select u.id, coalesce(e.full_name, u.login), count(*), "
                + "to_char(max(h.changed_at) at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') "
                + "from lead_stage_history h join leads l on l.id = h.lead_id "
                + "join users u on u.id = h.changed_by left join employees e on e.id = u.employee_id "
                + "where h.tenant_id = :t and h.idempotency_key like :khoa "
                + "and h.changed_at >= :tu and h.changed_at < :den");
        if (scope != null) {
            if (scope.isEmpty()) return new HieuSuatViews.BaoCaoQuayLai(k.ma(), 0, List.of());
            sql.append(" and (l.branch_id is null or l.branch_id in (:scope))");
        }
        if (loc != null) sql.append(" and (l.branch_id is null or l.branch_id = :loc)");
        sql.append(" group by u.id, e.full_name, u.login order by count(*) desc, 2, 1");
        Query q = em.createNativeQuery(sql.toString())
                .setParameter("t", actor.tenantId())
                .setParameter("khoa", LeadFlow.KHOA_QUAY_LAI + "%")
                .setParameter("tu", k.tu())
                .setParameter("den", k.den());
        if (scope != null) q.setParameter("scope", scope);
        if (loc != null) q.setParameter("loc", loc);
        List<HieuSuatViews.QuayLaiTheoNguoi> nguoi = rows(q).stream()
                .map(r -> new HieuSuatViews.QuayLaiTheoNguoi(str(((Number) r[0]).longValue()), (String) r[1],
                        ((Number) r[2]).longValue(), (String) r[3]))
                .toList();
        return new HieuSuatViews.BaoCaoQuayLai(k.ma(), nguoi.stream().mapToLong(HieuSuatViews.QuayLaiTheoNguoi::soLan).sum(),
                nguoi);
    }

    /* ════════════════════════ GET /lead/hieu-suat/cua-toi ════════════════════════ */

    /** Số của chính người gọi. Không trả số từng đồng nghiệp — chỉ trung bình đội và thứ hạng. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public HieuSuatViews.HieuSuatCuaToi cuaToi(String ky, String locationId) {
        LeadActorResolver.Actor actor = actors.current();
        Employee toi = actor.employee();
        if (toi == null) {
            throw ProblemException.badRequest("Tài khoản chưa gắn hồ sơ nhân viên nên chưa có số hiệu suất.");
        }
        Ky k = Ky.of(ky);
        Long loc = clb(actor, locationId);

        List<Nguoi> doi = new ArrayList<>(nguoiBan(actor, loc, k));
        Nguoi minh = doi.stream().filter(n -> n.id().equals(toi.getId())).findFirst().orElse(null);
        if (minh == null) {
            minh = new Nguoi(toi.getId(), toi.getFullName(), laPt(actor.tenantId(), toi.getId()) ? "PT" : "SALE",
                    toi.getHomeBranch() == null ? null : toi.getHomeBranch().getId());
            doi.add(minh);
        }
        List<Long> ids = doi.stream().map(Nguoi::id).toList();
        Map<Long, ChiSo> nay = chiSoTheoNguoi(actor.tenantId(), ids, k);
        Ky kt = k.truoc();
        ChiSo cuaToiTruoc = chiSoTheoNguoi(actor.tenantId(), List.of(toi.getId()), kt)
                .getOrDefault(toi.getId(), ChiSo.RONG);

        ChiSo cuaToi = nay.getOrDefault(toi.getId(), ChiSo.RONG);
        List<ChiSo> caDoi = ids.stream().map(id -> nay.getOrDefault(id, ChiSo.RONG)).toList();

        return new HieuSuatViews.HieuSuatCuaToi(
                k.ma(), kt.ma(), k.soNgayConLai(),
                nguoiBanView(minh, cuaToi),
                cuaToiTruoc,
                trungBinh(caDoi),
                theoTuan(actor.tenantId(), toi.getId(), k),
                hang(toi.getId(), cuaToi, nay, ids));
    }

    /* ════════════════════════ PUT /lead/hieu-suat/chi-tieu ════════════════════════ */

    @Transactional
    @PreAuthorize(DAT_CHI_TIEU)
    public void datChiTieu(HieuSuatViews.DatChiTieu in) {
        LeadActorResolver.Actor actor = actors.current();
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu chỉ tiêu.");
        Ky k = Ky.of(in.ky());
        Long eid = LeadFlow.parseIdOrNull(in.nguoiBanId());
        Employee e = eid == null ? null : em.find(Employee.class, eid);
        if (e == null || !e.getTenant().getId().equals(actor.tenantId())
                || !actor.canSee(e.getHomeBranch().getId())) {
            throw ProblemException.notFound("Không tìm thấy nhân viên.");
        }
        if (in.chiTieu() != null && in.chiTieu() < 0) {
            throw ProblemException.field(400, "Chỉ tiêu không hợp lệ.", "chiTieu", "Chỉ tiêu không được âm.");
        }

        List<KpiTarget> cu = em.createQuery("select k from KpiTarget k where k.tenant.id = :t "
                        + "and k.scope = 'employee' and k.employee.id = :e and k.metricCode = :m "
                        + "and k.basis = :b and k.targetKind = 'target' and k.periodStart = :p", KpiTarget.class)
                .setParameter("t", actor.tenantId())
                .setParameter("e", e.getId())
                .setParameter("m", METRIC)
                .setParameter("b", BASIS)
                .setParameter("p", k.thang().atDay(1))
                .getResultList();

        if (in.chiTieu() == null || in.chiTieu() == 0) {
            cu.forEach(em::remove);
            return;
        }
        BigDecimal giaTri = BigDecimal.valueOf(in.chiTieu());
        if (!cu.isEmpty()) {
            KpiTarget t = cu.getFirst();
            t.setTargetValue(giaTri);
            t.setBranch(e.getHomeBranch());
            cu.stream().skip(1).forEach(em::remove);
            return;
        }
        em.persist(KpiTarget.builder()
                .tenant(actor.tenant())
                .branch(e.getHomeBranch())
                .employee(e)
                .scope("employee")
                .metricCode(METRIC)
                .basis(BASIS)
                .targetKind("target")
                .periodStart(k.thang().atDay(1))
                .periodEnd(k.thang().atEndOfMonth())
                .targetValue(giaTri)
                .build());
    }

    /* ════════════════════════ GET /lead/hieu-suat/theo-nguon ════════════════════════ */

    /**
     * Lead TẠO trong kỳ, gom theo nguồn → nguồn chi tiết, và đường đi của chúng tới hôm nay.
     * Lọc CLB như danh sách lead: lead chưa gắn CLB (kho chung) hiện ở mọi CLB.
     */
    @Transactional(readOnly = true)
    @PreAuthorize(QUAN_LY)
    public HieuSuatViews.HieuSuatTheoNguon theoNguon(String ky, String locationId) {
        LeadActorResolver.Actor actor = actors.current();
        Ky k = Ky.of(ky);
        Long loc = clb(actor, locationId);
        Set<Long> scope = actor.branchScope();

        StringBuilder ld = new StringBuilder("select l.id, l.source_id, l.source_detail_id from leads l "
                + "where l.tenant_id = :t and l.created_at >= :tu and l.created_at < :den");
        if (scope != null) {
            if (scope.isEmpty()) return new HieuSuatViews.HieuSuatTheoNguon(k.ma(), ChiSoNguon.RONG, List.of());
            ld.append(" and (l.branch_id is null or l.branch_id in (:scope))");
        }
        if (loc != null) ld.append(" and (l.branch_id is null or l.branch_id = :loc)");

        String sql = "with ld as (" + ld + "), "
                + "buoc as (" + BUOC_LEAD.formatted("select id from ld") + "), "
                + "tien as (select o.lead_id, sum(" + TIEN_CO_DAU + ") as tien from payments p "
                + "  join orders o on o.id = p.order_id where o.lead_id in (select id from ld) "
                + "  and p.status = 'confirmed' and o.status <> 'cancelled' group by o.lead_id) "
                + "select ld.source_id, ld.source_detail_id, count(*), "
                + "count(*) filter (where b.co_lien_he or b.hang >= 2), "
                + "count(*) filter (where b.hang >= 2), count(*) filter (where b.hang >= 3), "
                + "count(*) filter (where b.hang >= 4), count(*) filter (where b.hang >= 6), "
                + "coalesce(sum(tien.tien), 0) "
                + "from ld join buoc b on b.lead_id = ld.id left join tien on tien.lead_id = ld.id "
                + "group by ld.source_id, ld.source_detail_id";
        Query q = em.createNativeQuery(sql)
                .setParameter("t", actor.tenantId())
                .setParameter("tu", k.tu())
                .setParameter("den", k.den());
        if (scope != null) q.setParameter("scope", scope);
        if (loc != null) q.setParameter("loc", loc);

        /* nguồn → (chi tiết → số) ; khoá null = không ghi */
        Map<Long, Map<Long, ChiSoNguon>> so = new HashMap<>();
        ChiSoNguon tong = ChiSoNguon.RONG;
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            ChiSoNguon c = new ChiSoNguon(num(r[2]), num(r[3]), num(r[4]), num(r[5]), num(r[6]), num(r[7]), vnd(r[8]));
            so.computeIfAbsent(idOf(r[0]), x -> new HashMap<>()).merge(idOf(r[1]), c, ChiSoNguon::cong);
            tong = tong.cong(c);
        }

        List<LeadSource> nguon = em.createQuery("select s from LeadSource s where s.tenant.id = :t order by s.id",
                LeadSource.class).setParameter("t", actor.tenantId()).getResultList();
        List<SourceDetail> chiTiet = em.createQuery("select d from SourceDetail d left join fetch d.source "
                + "where d.tenant.id = :t order by d.id", SourceDetail.class)
                .setParameter("t", actor.tenantId()).getResultList();
        Map<Long, SourceDetail> chiTietTheoId = new HashMap<>();
        chiTiet.forEach(d -> chiTietTheoId.put(d.getId(), d));

        List<HieuSuatViews.DongNguon> out = new ArrayList<>();
        for (LeadSource s : nguon) {
            /* Không dùng Map.of(): bản bất biến đó ném NPE khi containsKey(null) — nguồn
               chưa có lead nào trong kỳ làm cả báo cáo lỗi 500. */
            Map<Long, ChiSoNguon> cuaNguon = so.getOrDefault(s.getId(), Collections.emptyMap());
            if (!Boolean.TRUE.equals(s.getIsActive()) && cuaNguon.isEmpty()) continue;
            List<HieuSuatViews.DongNguonChiTiet> dong = new ArrayList<>();
            /* chi tiết đang dùng của nguồn này (kể cả chưa có lead) + chi tiết có lead */
            for (SourceDetail d : chiTiet) {
                boolean cuaCha = d.getSource() != null && d.getSource().getId().equals(s.getId());
                if ((cuaCha && Boolean.TRUE.equals(d.getIsActive())) || cuaNguon.containsKey(d.getId())) {
                    dong.add(new HieuSuatViews.DongNguonChiTiet(str(d.getId()), d.getCode(), d.getName(),
                            cuaNguon.getOrDefault(d.getId(), ChiSoNguon.RONG)));
                }
            }
            if (cuaNguon.containsKey(null)) {
                dong.add(new HieuSuatViews.DongNguonChiTiet(null, KHONG_GHI, null, cuaNguon.get(null)));
            }
            ChiSoNguon cong = cuaNguon.values().stream().reduce(ChiSoNguon.RONG, ChiSoNguon::cong);
            dong.sort(Comparator.comparingLong((HieuSuatViews.DongNguonChiTiet d) -> -d.chiSo().leadMoi()));
            out.add(new HieuSuatViews.DongNguon(str(s.getId()), s.getCode(), s.getName(), cong, dong));
        }
        Map<Long, ChiSoNguon> khongNguon = so.get(null);
        if (khongNguon != null) {
            List<HieuSuatViews.DongNguonChiTiet> dong = new ArrayList<>();
            khongNguon.forEach((did, c) -> {
                SourceDetail d = did == null ? null : chiTietTheoId.get(did);
                dong.add(d == null
                        ? new HieuSuatViews.DongNguonChiTiet(null, KHONG_GHI, null, c)
                        : new HieuSuatViews.DongNguonChiTiet(str(d.getId()), d.getCode(), d.getName(), c));
            });
            out.add(new HieuSuatViews.DongNguon(null, KHONG_GHI, null,
                    khongNguon.values().stream().reduce(ChiSoNguon.RONG, ChiSoNguon::cong), dong));
        }
        out.sort(Comparator.comparingLong((HieuSuatViews.DongNguon d) -> -d.chiSo().leadMoi()));
        return new HieuSuatViews.HieuSuatTheoNguon(k.ma(), tong, out);
    }

    /** Mã của dòng "không ghi nguồn / nguồn chi tiết" — frontend dịch nhãn. */
    public static final String KHONG_GHI = "__none";

    /* ════════════════════════ SQL dùng chung ════════════════════════ */

    private static String hangSql(String col) {
        /* Đọc cả hai bộ từ vựng: leads.stage đã theo SRS (V31) nhưng lead_stage_history giữ dòng
           cũ (caring, booked, trial_*). Đã giao / Đang liên hệ / Đang tư vấn không phải bằng chứng
           của bước nào (liên hệ đếm bằng hoạt động; tư vấn có thể nhảy thẳng tới) nên chỉ là 1. */
        return "(case " + col + " when 'assigned' then 1 when 'contacted' then 1 when 'caring' then 1 "
                + "when 'consulting' then 1 when 'appointment' then 2 when 'booked' then 2 when 'visited' then 3 "
                + "when 'trial' then 4 when 'trial_club' then 4 when 'trial_pt' then 4 when 'won' then 6 else 0 end)";
    }

    /**
     * Bước xa nhất mỗi lead từng tới (0 mới · 1 chăm sóc · 2 book hẹn · 3 lên CLB · 4 tập thử
     * · 6 chốt), và có hoạt động liên hệ hay chưa. %s = truy vấn trả danh sách lead id.
     * "lost" không phải một bước: lead đóng giữ bước xa nhất trước khi đóng (qua lịch sử).
     */
    static final String BUOC_LEAD = "select l.id as lead_id, greatest("
            + hangSql("l.stage") + ", "
            + "coalesce((select max(" + hangSql("h.to_stage") + ") from lead_stage_history h where h.lead_id = l.id), 0), "
            + "case when exists (select 1 from bookings bk where bk.lead_id = l.id and bk.is_trial) then 4 "
            + "     when exists (select 1 from club_visits v where v.lead_id = l.id) then 3 "
            + "     when exists (select 1 from consultation_appointments a where a.lead_id = l.id) then 2 "
            + "     else 0 end) as hang, "
            + "exists (select 1 from lead_activities a where a.lead_id = l.id "
            + "  and a.activity_type in ('call','message','meeting')) as co_lien_he "
            + "from leads l where l.id in (%s)";

    /** Số tiền có dấu của một phiếu: thu (receipt) dương, hoàn (refund) âm — từ vựng của V0 / V25. */
    private static final String TIEN_CO_DAU = "case when p.direction = 'receipt' then p.amount else -p.amount end";

    /**
     * Người được ghi doanh số của một hợp đồng gắn lead khi hợp đồng chưa gán người bán: sale phụ
     * trách lead. 31/10: KHÔNG lùi về người lập — admin / lễ tân lập hợp đồng không phải người bán.
     */
    private static final String NGUOI_GHI_DOANH_SO = "l.assigned_sale_id";

    /**
     * Ai được ghi một hợp đồng, và phần bao nhiêu — {@code (order_id, k, ty)}.
     *
     * <p>30/10: hợp đồng ghi được tối đa 2 sale bán ({@code sales_attributions}, nhóm SALE). Có khai
     * thì mỗi người một phần bằng nhau ({@code 1 / số người}); không khai (hợp đồng cũ) thì như trước:
     * sale phụ trách lead, không có thì người lập — và chỉ hợp đồng gắn lead.
     *
     * <p>{@code dong_ban} = người này là sale bán nhưng KHÔNG phải sale phụ trách lead: được tính thêm
     * 1 hợp đồng chốt (phễu chốt của lead chỉ tính cho người giữ lead).
     */
    private static final String NGUOI_CUA_DON = "ban as (select distinct oi.order_id, sa.employee_id from sales_attributions sa "
            + "  join order_items oi on oi.id = sa.order_item_id where sa.tenant_id = :t and sa.credit_group = 'SALE'), "
            + "nb as (select order_id, count(*) as so from ban group by order_id), "
            + "nguoi as (select b.order_id, b.employee_id as k, 1.0 / nb.so as ty, "
            + "  (l.assigned_sale_id is null or l.assigned_sale_id <> b.employee_id) as dong_ban "
            + "  from ban b join nb on nb.order_id = b.order_id join orders o on o.id = b.order_id "
            + "  left join leads l on l.id = o.lead_id "
            + "union all select o.id, " + NGUOI_GHI_DOANH_SO + ", 1.0, false from orders o "
            + "  join leads l on l.id = o.lead_id "
            + "  where o.tenant_id = :t and l.assigned_sale_id is not null "
            + "  and not exists (select 1 from ban where ban.order_id = o.id)) ";

    /**
     * Phễu cohort: khoá {@code k} = employee_id (từng người) hoặc 0 (cả đội, mỗi lead một lần).
     * Trả [k, leadNhan, daLienHe, daBookHen, daLenClb, tapThu, chot, phanHoiTbPhut].
     */
    private List<Object[]> pheuCohort(Long tenantId, List<Long> ids, Ky k, boolean theoNguoi) {
        /* Không dùng hằng 0 trong DISTINCT ON/ORDER BY: Postgres hiểu số trần là vị trí cột. */
        String nhom = theoNguoi ? "o.employee_id, " : "";
        String sql = "with nhan as (select distinct on (" + nhom + "o.lead_id) "
                + (theoNguoi ? "o.employee_id" : "0") + " as k, o.lead_id, o.valid_from "
                + "  from lead_owner_history o where o.tenant_id = :t and o.employee_id in (:ids) "
                + "  and o.valid_from >= :tu and o.valid_from < :den "
                + "  order by " + nhom + "o.lead_id, o.valid_from), "
                + "buoc as (" + BUOC_LEAD.formatted("select lead_id from nhan") + ") "
                + "select n.k, count(*), "
                + "count(*) filter (where b.co_lien_he or b.hang >= 2), "
                + "count(*) filter (where b.hang >= 2), count(*) filter (where b.hang >= 3), "
                + "count(*) filter (where b.hang >= 4), count(*) filter (where b.hang >= 6), "
                + "round(avg(extract(epoch from (fc.dau - n.valid_from)) / 60) filter (where fc.dau is not null)) "
                + "from nhan n join buoc b on b.lead_id = n.lead_id "
                + "left join lateral (select min(a.created_at) as dau from lead_activities a "
                + "  where a.lead_id = n.lead_id and a.activity_type in ('call','message','meeting') "
                + "  and a.created_at >= n.valid_from) fc on true "
                + "group by n.k";
        return rows(em.createNativeQuery(sql)
                .setParameter("t", tenantId)
                .setParameter("ids", ids)
                .setParameter("tu", k.tu())
                .setParameter("den", k.den()));
    }

    /** employee_id → [doanh số đã thu trong kỳ]. */
    private Map<Long, Long> doanhSo(Long tenantId, List<Long> ids, Ky k) {
        String sql = "with " + NGUOI_CUA_DON + "select n.k, sum((" + TIEN_CO_DAU + ") * n.ty) from payments p "
                + "join orders o on o.id = p.order_id join nguoi n on n.order_id = o.id "
                + "where p.tenant_id = :t and p.status = 'confirmed' and o.status <> 'cancelled' "
                + "and p.paid_at >= :tu and p.paid_at < :den and n.k in (:ids) group by n.k";
        Map<Long, Long> out = new HashMap<>();
        for (Object[] r : rows(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids)
                .setParameter("tu", k.tu()).setParameter("den", k.den()))) {
            out.put(((Number) r[0]).longValue(), vnd(r[1]));
        }
        return out;
    }

    /** employee_id → số hợp đồng bán trong kỳ mà người đó là sale bán (đồng bán: mỗi người 1). */
    private Map<Long, Long> soHopDong(Long tenantId, List<Long> ids, Ky k) {
        String sql = "with " + NGUOI_CUA_DON + "select n.k, count(distinct o.id) from orders o "
                + "join nguoi n on n.order_id = o.id "
                + "where o.tenant_id = :t and o.status <> 'cancelled' "
                + "and coalesce(o.sold_at, o.created_at) >= :tu and coalesce(o.sold_at, o.created_at) < :den "
                + "and n.k in (:ids) group by n.k";
        return demTheoNguoi(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids)
                .setParameter("tu", k.tu()).setParameter("den", k.den()));
    }

    /** Số hợp đồng bán trong kỳ của cả đội — mỗi hợp đồng một lần dù có hai sale bán. */
    private long soHopDongDoi(Long tenantId, List<Long> ids, Ky k) {
        String sql = "with " + NGUOI_CUA_DON + "select count(distinct o.id) from orders o "
                + "join nguoi n on n.order_id = o.id "
                + "where o.tenant_id = :t and o.status <> 'cancelled' "
                + "and coalesce(o.sold_at, o.created_at) >= :tu and coalesce(o.sold_at, o.created_at) < :den "
                + "and n.k in (:ids)";
        Object r = em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids)
                .setParameter("tu", k.tu()).setParameter("den", k.den()).getSingleResult();
        return r == null ? 0 : ((Number) r).longValue();
    }

    /**
     * employee_id → số hợp đồng ĐỒNG BÁN được chốt trong kỳ: người đó là sale bán nhưng không giữ lead.
     * "Chốt" = có khoản thu dương đầu tiên được xác nhận trong kỳ — cùng mốc lead thành công.
     * Cộng vào cột Chốt của người đó (phễu lead chỉ tính cho người phụ trách lead).
     */
    private Map<Long, Long> chotDongBan(Long tenantId, List<Long> ids, Ky k) {
        String sql = "with " + NGUOI_CUA_DON + "select n.k, count(distinct o.id) from orders o "
                + "join nguoi n on n.order_id = o.id and n.dong_ban "
                + "join lateral (select min(p.confirmed_at) as luc from payments p where p.order_id = o.id "
                + "  and p.status = 'confirmed' and p.direction = 'receipt' and p.amount > 0) c on true "
                + "where o.tenant_id = :t and o.status <> 'cancelled' and c.luc >= :tu and c.luc < :den "
                + "and n.k in (:ids) group by n.k";
        return demTheoNguoi(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids)
                .setParameter("tu", k.tu()).setParameter("den", k.den()));
    }

    /** employee_id → lead đang mở quá hạn chăm sóc (tại lúc gọi). */
    private Map<Long, Long> quaHan(Long tenantId, List<Long> ids) {
        String sql = "select l.assigned_sale_id, count(*) from leads l where l.tenant_id = :t "
                + "and l.assigned_sale_id in (:ids) and l.stage not in ('won','lost') "
                + "and l.next_follow_up_at < now() group by l.assigned_sale_id";
        return demTheoNguoi(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids));
    }

    /** employee_id → chỉ tiêu doanh số của tháng. */
    private Map<Long, Long> chiTieu(Long tenantId, List<Long> ids, Ky k) {
        String sql = "select employee_id, sum(target_value) from kpi_targets where tenant_id = :t "
                + "and scope = 'employee' and employee_id in (:ids) and metric_code = :m and basis = :b "
                + "and target_kind = 'target' and period_start = :p group by employee_id";
        Map<Long, Long> out = new HashMap<>();
        for (Object[] r : rows(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids)
                .setParameter("m", METRIC).setParameter("b", BASIS).setParameter("p", k.thang().atDay(1)))) {
            out.put(((Number) r[0]).longValue(), vnd(r[1]));
        }
        return out;
    }

    /* ════════════════════════ Gộp chỉ số ════════════════════════ */

    Map<Long, ChiSo> chiSoTheoNguoi(Long tenantId, List<Long> ids, Ky k) {
        Map<Long, ChiSo> out = new LinkedHashMap<>();
        if (ids.isEmpty()) return out;
        Map<Long, Object[]> pheu = new HashMap<>();
        for (Object[] r : pheuCohort(tenantId, ids, k, true)) pheu.put(((Number) r[0]).longValue(), r);
        Map<Long, Long> tien = doanhSo(tenantId, ids, k);
        Map<Long, Long> hd = soHopDong(tenantId, ids, k);
        Map<Long, Long> dongBan = chotDongBan(tenantId, ids, k);
        Map<Long, Long> qh = quaHan(tenantId, ids);
        Map<Long, Long> ct = chiTieu(tenantId, ids, k);
        for (Long id : ids) {
            Object[] p = pheu.get(id);
            out.put(id, new ChiSo(
                    p == null ? 0 : num(p[1]), p == null ? 0 : num(p[2]), p == null ? 0 : num(p[3]),
                    p == null ? 0 : num(p[4]), p == null ? 0 : num(p[5]),
                    (p == null ? 0 : num(p[6])) + dongBan.getOrDefault(id, 0L),
                    p == null || p[7] == null ? null : num(p[7]),
                    tien.getOrDefault(id, 0L), hd.getOrDefault(id, 0L), ct.get(id), qh.getOrDefault(id, 0L)));
        }
        return out;
    }

    /** Số của cả đội: phễu đếm mỗi lead một lần; tiền, hợp đồng, quá hạn, chỉ tiêu cộng từng người. */
    private ChiSo chiSoDoi(Long tenantId, List<Long> ids, Ky k, Map<Long, ChiSo> theoNguoi) {
        if (ids.isEmpty()) return ChiSo.RONG;
        List<Object[]> pheu = pheuCohort(tenantId, ids, k, false);
        Object[] p = pheu.isEmpty() ? null : pheu.getFirst();
        long tien = 0, qh = 0, ct = 0;
        /* Hợp đồng đồng bán ghi cho cả hai người — đội đếm mỗi hợp đồng MỘT lần. */
        long hd = soHopDongDoi(tenantId, ids, k);
        boolean coChiTieu = false;
        for (ChiSo c : theoNguoi.values()) {
            tien += c.doanhSoDaThu();
            qh += c.quaHanChamSoc();
            if (c.chiTieu() != null) {
                ct += c.chiTieu();
                coChiTieu = true;
            }
        }
        return new ChiSo(
                p == null ? 0 : num(p[1]), p == null ? 0 : num(p[2]), p == null ? 0 : num(p[3]),
                p == null ? 0 : num(p[4]), p == null ? 0 : num(p[5]), p == null ? 0 : num(p[6]),
                p == null || p[7] == null ? null : num(p[7]),
                tien, hd, coChiTieu ? ct : null, qh);
    }

    /** Trung bình một người — cùng cách với trungBinh() của hieuSuat.ts. */
    static ChiSo trungBinh(List<ChiSo> ds) {
        int n = Math.max(1, ds.size());
        long ln = 0, lh = 0, bk = 0, clb = 0, tt = 0, ch = 0, tien = 0, hd = 0, qh = 0, ct = 0;
        long tongPhut = 0, coPhanHoi = 0;
        boolean coChiTieu = false;
        for (ChiSo c : ds) {
            ln += c.leadNhan();
            lh += c.daLienHe();
            bk += c.daBookHen();
            clb += c.daLenClb();
            tt += c.tapThu();
            ch += c.chot();
            tien += c.doanhSoDaThu();
            hd += c.soHopDong();
            qh += c.quaHanChamSoc();
            if (c.phanHoiTbPhut() != null) {
                tongPhut += c.phanHoiTbPhut() * c.leadNhan();
                coPhanHoi += c.leadNhan();
            }
            if (c.chiTieu() != null) {
                ct += c.chiTieu();
                coChiTieu = true;
            }
        }
        return new ChiSo(chia(ln, n), chia(lh, n), chia(bk, n), chia(clb, n), chia(tt, n), chia(ch, n),
                coPhanHoi > 0 ? Math.round((double) tongPhut / coPhanHoi) : null,
                chia(tien, n), chia(hd, n), coChiTieu ? chia(ct, n) : null, chia(qh, n));
    }

    /**
     * Hạng theo % chỉ tiêu trong đội. Người gọi chưa có chỉ tiêu thì xếp theo doanh số — vẫn
     * có hạng thay vì trống cả màn khi chưa ai được giao chỉ tiêu.
     */
    private static HieuSuatViews.Hang hang(Long toi, ChiSo cuaToi, Map<Long, ChiSo> nay, List<Long> ids) {
        boolean theoChiTieu = cuaToi.chiTieu() != null && cuaToi.chiTieu() > 0;
        List<Long> xep = new ArrayList<>(ids);
        xep.sort(Comparator.comparingDouble((Long id) -> {
            ChiSo c = nay.getOrDefault(id, ChiSo.RONG);
            if (!theoChiTieu) return c.doanhSoDaThu();
            return c.chiTieu() == null || c.chiTieu() == 0 ? -1d : (double) c.doanhSoDaThu() / c.chiTieu();
        }).reversed().thenComparing(Comparator.naturalOrder()));
        return new HieuSuatViews.Hang(xep.indexOf(toi) + 1, xep.size());
    }

    /** Doanh số của một người theo tuần 1–7, 8–14, 15–21, 22–cuối tháng; chỉ các tuần đã bắt đầu. */
    private List<HieuSuatViews.DoanhSoTuan> theoTuan(Long tenantId, Long empId, Ky k) {
        String sql = "with " + NGUOI_CUA_DON + "select least(3, (cast(extract(day from p.paid_at at time zone '" + LeadFlow.MUI_GIO_MAC_DINH
                + "') as integer) - 1) / 7) as tuan, sum((" + TIEN_CO_DAU + ") * n.ty) from payments p "
                + "join orders o on o.id = p.order_id join nguoi n on n.order_id = o.id "
                + "where p.tenant_id = :t and p.status = 'confirmed' and o.status <> 'cancelled' "
                + "and p.paid_at >= :tu and p.paid_at < :den and n.k = :e group by 1";
        long[] tien = new long[4];
        for (Object[] r : rows(em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("e", empId)
                .setParameter("tu", k.tu()).setParameter("den", k.den()))) {
            tien[((Number) r[0]).intValue()] = vnd(r[1]);
        }
        LocalDate homNay = LocalDate.now(VN);
        int soNgay = k.thang().lengthOfMonth();
        int hom = YearMonth.from(homNay).equals(k.thang()) ? homNay.getDayOfMonth()
                : homNay.isBefore(k.thang().atDay(1)) ? 0 : soNgay;
        int[] moc = {1, 8, 15, 22};
        List<HieuSuatViews.DoanhSoTuan> out = new ArrayList<>();
        for (int i = 0; i < moc.length; i++) {
            if (moc[i] > Math.max(hom, 1)) break;
            int cuoi = i == moc.length - 1 ? soNgay : moc[i] + 6;
            out.add(new HieuSuatViews.DoanhSoTuan(i + 1,
                    k.thang().atDay(moc[i]).toString(), k.thang().atDay(cuoi).toString(), tien[i],
                    hom >= moc[i] && hom <= cuoi && hom < soNgay));
        }
        return out;
    }

    /* ════════════════════════ Người bán ════════════════════════ */

    /**
     * Sale (vai trò Quản lý/Trưởng nhóm/Nhân viên hoặc vị trí Sale/CSKH) và PT (vai trò HLV
     * hoặc vị trí PT/Giáo viên) trong phạm vi — cùng nguồn với danh mục lead. Cộng thêm người
     * khác có lead giao trong kỳ hoặc đang giữ lead mở, để tổng đội không hụt.
     */
    List<Nguoi> nguoiBan(LeadActorResolver.Actor actor, Long loc, Ky k) {
        Map<Long, Nguoi> out = new LinkedHashMap<>();
        for (LeadViews.NhanVienRutGon nv : queries.nhanVien(actor, loc, VAI_TRO_SALE, VIEC_SALE)) {
            out.putIfAbsent(Long.valueOf(nv.id()), new Nguoi(Long.valueOf(nv.id()), nv.hoTen(), "SALE",
                    LeadFlow.parseIdOrNull(nv.locationId())));
        }
        for (LeadViews.NhanVienRutGon nv : queries.nhanVien(actor, loc, VAI_TRO_PT, VIEC_PT)) {
            out.putIfAbsent(Long.valueOf(nv.id()), new Nguoi(Long.valueOf(nv.id()), nv.hoTen(), "PT",
                    LeadFlow.parseIdOrNull(nv.locationId())));
        }

        Set<Long> scope = actor.branchScope();
        if (scope != null && scope.isEmpty()) return new ArrayList<>(out.values());
        StringBuilder sql = new StringBuilder("select e.id, e.full_name, e.home_branch_id from employees e "
                + "where e.tenant_id = :t and e.id not in (:biet) and ("
                + " exists (select 1 from lead_owner_history o where o.employee_id = e.id "
                + "   and o.valid_from >= :tu and o.valid_from < :den)"
                + " or exists (select 1 from leads l where l.assigned_sale_id = e.id "
                + "   and l.stage not in ('won','lost')))");
        if (loc != null) sql.append(" and e.home_branch_id = :loc");
        if (scope != null) sql.append(" and e.home_branch_id in (:scope)");
        sql.append(" order by e.full_name, e.id");
        Query q = em.createNativeQuery(sql.toString())
                .setParameter("t", actor.tenantId())
                .setParameter("biet", out.isEmpty() ? List.of(-1L) : List.copyOf(out.keySet()))
                .setParameter("tu", k.tu())
                .setParameter("den", k.den());
        if (loc != null) q.setParameter("loc", loc);
        if (scope != null) q.setParameter("scope", scope);
        for (Object[] r : rows(q)) {
            Long id = ((Number) r[0]).longValue();
            out.putIfAbsent(id, new Nguoi(id, (String) r[1], "SALE", ((Number) r[2]).longValue()));
        }
        return new ArrayList<>(out.values());
    }

    private boolean laPt(Long tenantId, Long empId) {
        Object n = em.createNativeQuery("select count(*) from ("
                        + " select 1 from users u join user_branch_roles ubr on ubr.user_id = u.id "
                        + " join app_roles r on r.id = ubr.role_id where u.tenant_id = :t and u.employee_id = :e "
                        + " and r.code = 'COACH' "
                        + " union all select 1 from employee_job_roles ejr join job_roles jr on jr.id = ejr.job_role_id "
                        + " where ejr.tenant_id = :t and ejr.employee_id = :e and jr.code in ('PT','GIAO_VIEN') "
                        + " and (ejr.valid_to is null or ejr.valid_to >= current_date)) x")
                .setParameter("t", tenantId).setParameter("e", empId).getSingleResult();
        return num(n) > 0;
    }

    private static HieuSuatViews.NguoiBan nguoiBanView(Nguoi n, ChiSo c) {
        return new HieuSuatViews.NguoiBan(str(n.id()), n.hoTen(), n.vaiTro(), str(n.branchId()), c);
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    /** CLB lọc: null = mọi CLB trong phạm vi. CLB ngoài phạm vi → 403. */
    private static Long clb(LeadActorResolver.Actor actor, String locationId) {
        if (LeadFlow.trimToNull(locationId) == null) return null;
        Long loc = LeadFlow.parseIdOrNull(locationId);
        if (loc == null) throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "CLB không hợp lệ.");
        Set<Long> scope = actor.branchScope();
        if (scope != null && !scope.contains(loc)) {
            throw new ProblemException(403, "Bạn không phụ trách CLB này.");
        }
        return loc;
    }

    private static String vaiTroLoc(String vaiTro) {
        String v = LeadFlow.trimToNull(vaiTro);
        if (v == null) return null;
        if (!v.equals("SALE") && !v.equals("PT")) {
            throw ProblemException.field(400, "Vai trò không hợp lệ.", "vaiTro", "Chỉ nhận SALE hoặc PT.");
        }
        return v;
    }

    private static Long idOf(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static long num(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private static long vnd(Object o) {
        if (o == null) return 0L;
        BigDecimal v = o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
        return v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static long chia(long x, int n) {
        return Math.round((double) x / n);
    }

    private static Map<Long, Long> demTheoNguoi(Query q) {
        Map<Long, Long> out = new HashMap<>();
        for (Object[] r : rows(q)) {
            if (r[0] != null) out.put(((Number) r[0]).longValue(), num(r[1]));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query q) {
        List<Object[]> out = new ArrayList<>();
        for (Object o : (List<Object>) q.getResultList()) {
            out.add(o instanceof Object[] a ? a : new Object[]{o});
        }
        return out;
    }
}
