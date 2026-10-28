package vn.vfl.crm.service.baocao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.baocao.TongQuanViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.membership.renewal.GoiSapHetHanService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Màn Tổng quan — gom số của SRS RPT-01, 02, 03, 04, 05, 07 cho một kỳ và một CLB (hoặc mọi CLB xem được).
 *
 * <h2>Tiền (RPT-01)</h2>
 * Thu = phiếu thu {@code confirmed}; chi = phiếu chi (hoàn) {@code confirmed}; thuần = thu − chi. Không
 * tính phiếu {@code pending} / {@code failed} / {@code void}. Số lấy THẲNG từ {@code payments.amount} —
 * không tính lại từ giá (giá niêm yết đang coi là đã gồm VAT, QĐ1 chưa chốt).
 *
 * <p>Ngày của một phiếu = ngày làm việc của ca nó gắn vào ({@code cash_sessions.business_date}); phiếu
 * không gắn ca (chuyển khoản, thẻ) lấy ngày của {@code paid_at} theo giờ CLB. Nhờ vậy tiền mặt của một
 * ngày đã chốt khớp đúng {@code cash_day_closings.cash_total} (chốt ngày đòi hết phiếu chờ xác minh, nên
 * lúc đó "pending + confirmed" của ca = "confirmed" ở đây). CLB của phiếu = CLB của đơn.
 *
 * <h2>Còn lại</h2>
 * <ul>
 *   <li>Công nợ (RPT-02): {@code v_cong_no_don}, đơn đã chốt còn phải trả &gt; 0 — cùng nguồn với PAY-12.</li>
 *   <li>Hội viên đang hoạt động (RPT-03): người dùng (bearer = khách của đơn) của ít nhất một gói thời hạn /
 *       PT / gói buổi {@code active} hoặc {@code frozen} còn hạn tại lúc xem; một người đếm một lần. Gói
 *       tạm khoá vẫn là gói còn hiệu lực. Vé ngày, vé trải nghiệm không tính.</li>
 *   <li>Lượt vào cửa (RPT-05): {@code access_visits} theo ngày vào (giờ CLB); từ chối từ
 *       {@code access_attempts}.</li>
 *   <li>Phễu Lead (RPT-04): Lead TẠO trong kỳ theo giai đoạn hiện tại; tỷ lệ = thành công ÷ tạo. Lead chưa
 *       gắn CLB (kho chung) tính vào mọi CLB, như báo cáo Lead.</li>
 *   <li>Gói sắp hết hạn (RPT-07): {@link GoiSapHetHanService}.</li>
 * </ul>
 *
 * <h2>Quyền (theo CLB)</h2>
 * {@code REPORT_FINANCE} → tiền, công nợ; {@code REPORT_OPERATION} → hội viên, vào cửa;
 * {@code REPORT_SALES} → phễu Lead, gói sắp hết hạn. Mỗi khối chỉ cộng các CLB người xem có quyền đó;
 * không CLB nào thì khối là null. Không có quyền nào cả thì 403.
 */
@Service
public class TongQuanService {

    static final String QUYEN_TAI_CHINH = "REPORT_FINANCE";
    static final String QUYEN_VAN_HANH = "REPORT_OPERATION";
    static final String QUYEN_BAN_HANG = "REPORT_SALES";

    static final int KY_TOI_DA_NGAY = 366;
    static final int GIOI_HAN_SAP_HET_HAN = 10;

    static final Map<String, String> PHUONG_THUC = Map.of(
            "cash", "tien-mat", "bank_transfer", "chuyen-khoan", "card", "the", "other", "khac");
    private static final List<String> THU_TU_PHUONG_THUC = List.of("tien-mat", "chuyen-khoan", "the", "khac");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final GoiSapHetHanService sapHetHan;

    public TongQuanService(PermissionEvaluator permissionEvaluator, GoiSapHetHanService sapHetHan) {
        this.permissionEvaluator = permissionEvaluator;
        this.sapHetHan = sapHetHan;
    }

    /** Kỳ đang xem, kỳ liền trước cùng độ dài, và "hôm nay". Đóng hai đầu. */
    record Ky(LocalDate tu, LocalDate den, LocalDate truocTu, LocalDate truocDen, LocalDate homNay) {
        /** Khoảng ngày bao mọi ngày cần đọc. */
        LocalDate dau() {
            return homNay.isBefore(truocTu) ? homNay : truocTu;
        }

        LocalDate cuoi() {
            return homNay.isAfter(den) ? homNay : den;
        }

        boolean trongKy(LocalDate d) {
            return !d.isBefore(tu) && !d.isAfter(den);
        }

        boolean trongKyTruoc(LocalDate d) {
            return !d.isBefore(truocTu) && !d.isAfter(truocDen);
        }
    }

    @Transactional(readOnly = true)
    public TongQuanViews.TongQuan xem(String fromDate, String toDate, String locationId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        long t = p.getActiveTenantId();

        List<Long> clb = phamVi(t, locationId);
        List<Long> taiChinh = coQuyen(p, clb, QUYEN_TAI_CHINH);
        List<Long> vanHanh = coQuyen(p, clb, QUYEN_VAN_HANH);
        List<Long> banHang = coQuyen(p, clb, QUYEN_BAN_HANG);
        if (taiChinh.isEmpty() && vanHanh.isEmpty() && banHang.isEmpty()) {
            throw new ProblemException(403, "Bạn chưa có quyền xem báo cáo ở CLB này.");
        }

        ZoneId zone = clb.size() == 1 ? zoneCua(t, clb.getFirst()) : ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        LocalDate homNay = LocalDate.now(zone);
        LocalDate den = ngay(toDate, "toDate", homNay);
        LocalDate tu = ngay(fromDate, "fromDate", den);
        if (tu.isAfter(den)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "fromDate",
                "Từ ngày phải trước hoặc bằng đến ngày.");
        long soNgay = ChronoUnit.DAYS.between(tu, den) + 1;
        if (soNgay > KY_TOI_DA_NGAY) throw ProblemException.field(400, "Khoảng ngày quá dài.", "toDate",
                "Xem tối đa " + KY_TOI_DA_NGAY + " ngày.");
        Ky ky = new Ky(tu, den, tu.minusDays(soNgay), tu.minusDays(1), homNay);

        String loc = LeadFlow.trimToNull(locationId) == null ? null : String.valueOf(clb.getFirst());
        return new TongQuanViews.TongQuan(tu.toString(), den.toString(), homNay.toString(), loc,
                taiChinh.isEmpty() ? null : tien(t, taiChinh, ky),
                taiChinh.isEmpty() ? null : congNo(t, taiChinh),
                vanHanh.isEmpty() ? null : hoiVien(t, vanHanh),
                vanHanh.isEmpty() ? null : vaoCua(t, vanHanh, ky),
                banHang.isEmpty() ? null : pheuLead(t, banHang, ky, zone),
                banHang.isEmpty() ? null : sapHetHan(banHang, loc == null ? null : clb.getFirst()));
    }

    /* ════════════════════════ Phạm vi ════════════════════════ */

    /** CLB đang xem: một CLB (404 nếu không có), hoặc mọi CLB đang hoạt động của công ty. */
    private List<Long> phamVi(long t, String locationId) {
        if (LeadFlow.trimToNull(locationId) != null) {
            Long id = LeadFlow.parseIdOrNull(locationId);
            if (id == null) throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "CLB không hợp lệ.");
            if (em.createNativeQuery("select 1 from branches where tenant_id = :t and id = :b")
                    .setParameter("t", t).setParameter("b", id).getResultList().isEmpty()) {
                throw ProblemException.notFound("Không tìm thấy CLB.");
            }
            return List.of(id);
        }
        List<Long> ra = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", t).getResultList()) {
            ra.add(((Number) o).longValue());
        }
        return ra;
    }

    private List<Long> coQuyen(TenantUserPrincipal p, List<Long> clb, String ma) {
        return clb.stream().filter(b -> permissionEvaluator.hasPermission(p, ma, b)).toList();
    }

    /* ════════════════════════ RPT-01 Tiền ════════════════════════ */

    private TongQuanViews.Tien tien(long t, List<Long> clb, Ky ky) {
        /* Lọc thô theo paid_at (nới một ngày mỗi đầu cho ca qua đêm / lệch múi), rồi xếp ngày chính xác
           bằng ngày làm việc của ca hoặc ngày paid_at theo giờ CLB. */
        List<?> rows = em.createNativeQuery("""
                        select x.ngay, x.method, x.direction, sum(x.amount), count(*)
                          from (select coalesce(c.business_date, cast(p.paid_at at time zone b.timezone as date)) as ngay,
                                       p.method, p.direction, p.amount
                                  from payments p
                                  join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                                  join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                                  left join cash_sessions c on c.tenant_id = p.tenant_id and c.id = p.cash_session_id
                                 where p.tenant_id = :t and p.status = 'confirmed' and o.branch_id in (:clb)
                                   and p.paid_at >= :tuRong and p.paid_at < :denRong) x
                         where x.ngay between :dau and :cuoi
                         group by x.ngay, x.method, x.direction
                        """)
                .setParameter("t", t).setParameter("clb", clb)
                .setParameter("tuRong", ky.dau().minusDays(1).atStartOfDay(ZoneId.of("UTC")).toOffsetDateTime())
                .setParameter("denRong", ky.cuoi().plusDays(2).atStartOfDay(ZoneId.of("UTC")).toOffsetDateTime())
                .setParameter("dau", ky.dau()).setParameter("cuoi", ky.cuoi())
                .getResultList();

        CongTien homNay = new CongTien();
        CongTien trongKy = new CongTien();
        CongTien kyTruoc = new CongTien();
        Map<LocalDate, CongTien> theoNgay = new LinkedHashMap<>();
        Map<String, CongTien> theoPt = new HashMap<>();
        for (Object row : rows) {
            Object[] r = (Object[]) row;
            LocalDate d = ngayCua(r[0]);
            boolean chi = "refund".equals(r[2]);
            long so = vnd(r[3]);
            int dem = ((Number) r[4]).intValue();
            if (d.equals(ky.homNay())) homNay.cong(chi, so, dem);
            if (ky.trongKyTruoc(d)) kyTruoc.cong(chi, so, dem);
            if (ky.trongKy(d)) {
                trongKy.cong(chi, so, dem);
                theoNgay.computeIfAbsent(d, k -> new CongTien()).cong(chi, so, dem);
                theoPt.computeIfAbsent(PHUONG_THUC.getOrDefault((String) r[1], "khac"), k -> new CongTien())
                        .cong(chi, so, dem);
            }
        }

        /* Trả thưa: chỉ ngày có phát sinh; frontend tự điền 0. */
        List<TongQuanViews.DiemTien> diem = theoNgay.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new TongQuanViews.DiemTien(e.getKey().toString(), e.getValue().thu, e.getValue().chi,
                        e.getValue().thu - e.getValue().chi, e.getValue().soThu + e.getValue().soChi))
                .toList();
        List<TongQuanViews.TheoPhuongThuc> pt = THU_TU_PHUONG_THUC.stream()
                .filter(theoPt::containsKey)
                .map(k -> new TongQuanViews.TheoPhuongThuc(k, theoPt.get(k).thu, theoPt.get(k).chi,
                        theoPt.get(k).thu - theoPt.get(k).chi))
                .toList();
        return new TongQuanViews.Tien(homNay.so(), trongKy.so(), kyTruoc.so(), diem, pt, caHomNay(t, clb, ky.homNay()));
    }

    private TongQuanViews.CaHomNay caHomNay(long t, List<Long> clb, LocalDate homNay) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select count(*) from cash_sessions where tenant_id = :t and branch_id in (:clb)
                                  and business_date = :d and status = 'open'),
                               (select count(*) from cash_sessions where tenant_id = :t and branch_id in (:clb)
                                  and business_date = :d and status = 'closed'),
                               (select count(*) from cash_day_closings where tenant_id = :t and branch_id in (:clb)
                                  and business_date = :d)
                        """)
                .setParameter("t", t).setParameter("clb", clb).setParameter("d", homNay).getSingleResult();
        return new TongQuanViews.CaHomNay(((Number) r[0]).intValue(), ((Number) r[1]).intValue(),
                ((Number) r[2]).intValue(), clb.size());
    }

    /** Cộng dồn thu / chi. */
    private static final class CongTien {
        long thu;
        long chi;
        int soThu;
        int soChi;

        void cong(boolean laChi, long so, int dem) {
            if (laChi) {
                chi += so;
                soChi += dem;
            } else {
                thu += so;
                soThu += dem;
            }
        }

        TongQuanViews.SoTien so() {
            return new TongQuanViews.SoTien(thu, chi, thu - chi, soThu, soChi);
        }
    }

    /* ════════════════════════ RPT-02 Công nợ ════════════════════════ */

    private TongQuanViews.CongNo congNo(long t, List<Long> clb) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select coalesce(sum(con_phai_tra), 0), count(*), coalesce(sum(cho_xac_minh), 0)
                          from v_cong_no_don
                         where tenant_id = :t and branch_id in (:clb) and order_status = 'confirmed' and con_phai_tra > 0
                        """)
                .setParameter("t", t).setParameter("clb", clb).getSingleResult();
        return new TongQuanViews.CongNo(vnd(r[0]), ((Number) r[1]).intValue(), vnd(r[2]));
    }

    /* ════════════════════════ RPT-03 Hội viên đang hoạt động ════════════════════════ */

    private TongQuanViews.HoiVien hoiVien(long t, List<Long> clb) {
        Number n = (Number) em.createNativeQuery("""
                        select count(distinct coalesce(mp.customer_id, o.customer_id))
                          from memberships m
                          join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                          join orders o on o.tenant_id = oi.tenant_id and o.id = oi.order_id
                          join product_versions v on v.tenant_id = oi.tenant_id and v.id = oi.product_version_id
                          join products pr on pr.tenant_id = v.tenant_id and pr.id = v.product_id
                          left join membership_participants mp on mp.tenant_id = m.tenant_id and mp.membership_id = m.id
                                and mp.valid_from <= now() and (mp.valid_until is null or mp.valid_until > now())
                         where m.tenant_id = :t and o.branch_id in (:clb)
                           and m.status in ('active', 'frozen')
                           and (m.valid_from is null or m.valid_from <= now())
                           and (m.valid_until is null or m.valid_until > now())
                           and pr.product_type in ('membership', 'pt_package', 'class_pack')
                           and coalesce(mp.customer_id, o.customer_id) is not null
                        """)
                .setParameter("t", t).setParameter("clb", clb).getSingleResult();
        return new TongQuanViews.HoiVien(n.intValue());
    }

    /* ════════════════════════ RPT-05 Lượt vào cửa ════════════════════════ */

    private TongQuanViews.VaoCua vaoCua(long t, List<Long> clb, Ky ky) {
        Map<LocalDate, Integer> luot = demTheoNgay(t, clb, ky, """
                select cast(v.checked_in_at at time zone b.timezone as date), count(*)
                  from access_visits v
                  join branches b on b.tenant_id = v.tenant_id and b.id = v.branch_id
                 where v.tenant_id = :t and v.branch_id in (:clb)
                   and v.checked_in_at >= :tuRong and v.checked_in_at < :denRong
                 group by 1
                """);
        Map<LocalDate, Integer> tuChoi = demTheoNgay(t, clb, ky, """
                select cast(a.attempted_at at time zone b.timezone as date), count(*)
                  from access_attempts a
                  join branches b on b.tenant_id = a.tenant_id and b.id = a.branch_id
                 where a.tenant_id = :t and a.branch_id in (:clb) and a.result = 'denied'
                   and a.attempted_at >= :tuRong and a.attempted_at < :denRong
                 group by 1
                """);
        int homNay = luot.getOrDefault(ky.homNay(), 0);
        int trongKy = 0;
        int truoc = 0;
        List<TongQuanViews.DiemDem> diem = new ArrayList<>();
        for (Map.Entry<LocalDate, Integer> e : luot.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            if (ky.trongKy(e.getKey())) {
                trongKy += e.getValue();
                diem.add(new TongQuanViews.DiemDem(e.getKey().toString(), e.getValue()));
            }
            if (ky.trongKyTruoc(e.getKey())) truoc += e.getValue();
        }
        int tuChoiKy = tuChoi.entrySet().stream().filter(e -> ky.trongKy(e.getKey()))
                .mapToInt(Map.Entry::getValue).sum();
        return new TongQuanViews.VaoCua(homNay, trongKy, truoc, tuChoiKy, diem);
    }

    private Map<LocalDate, Integer> demTheoNgay(long t, List<Long> clb, Ky ky, String sql) {
        Map<LocalDate, Integer> ra = new HashMap<>();
        for (Object row : em.createNativeQuery(sql)
                .setParameter("t", t).setParameter("clb", clb)
                .setParameter("tuRong", ky.dau().minusDays(1).atStartOfDay(ZoneId.of("UTC")).toOffsetDateTime())
                .setParameter("denRong", ky.cuoi().plusDays(2).atStartOfDay(ZoneId.of("UTC")).toOffsetDateTime())
                .getResultList()) {
            Object[] r = (Object[]) row;
            ra.merge(ngayCua(r[0]), ((Number) r[1]).intValue(), Integer::sum);
        }
        return ra;
    }

    /* ════════════════════════ RPT-04 Phễu Lead ════════════════════════ */

    private TongQuanViews.PheuLead pheuLead(long t, List<Long> clb, Ky ky, ZoneId zone) {
        OffsetDateTime tu = ky.tu().atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime den = ky.den().plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        Map<String, Integer> theoGiaiDoan = new HashMap<>();
        for (Object row : em.createNativeQuery("""
                        select l.stage, count(*) from leads l
                         where l.tenant_id = :t and (l.branch_id is null or l.branch_id in (:clb))
                           and l.created_at >= :tu and l.created_at < :den
                         group by l.stage
                        """)
                .setParameter("t", t).setParameter("clb", clb).setParameter("tu", tu).setParameter("den", den)
                .getResultList()) {
            Object[] r = (Object[]) row;
            theoGiaiDoan.put((String) r[0], ((Number) r[1]).intValue());
        }
        int truoc = ((Number) em.createNativeQuery("""
                        select count(*) from leads l
                         where l.tenant_id = :t and (l.branch_id is null or l.branch_id in (:clb))
                           and l.created_at >= :tu and l.created_at < :den
                        """)
                .setParameter("t", t).setParameter("clb", clb)
                .setParameter("tu", ky.truocTu().atStartOfDay(zone).toOffsetDateTime())
                .setParameter("den", tu).getSingleResult()).intValue();

        int tao = theoGiaiDoan.values().stream().mapToInt(Integer::intValue).sum();
        int thanhCong = theoGiaiDoan.getOrDefault(LeadFlow.WON, 0);
        Double tyLe = tao == 0 ? null
                : BigDecimal.valueOf(thanhCong * 100.0 / tao).setScale(1, RoundingMode.HALF_UP).doubleValue();
        /* Đủ 9 giai đoạn, kể cả giai đoạn 0 lead — phễu luôn cùng hình. Giá trị cũ (trước V31) nếu
           còn sót thì vẫn nằm trong tổng "tạo trong kỳ" nhưng không có cột riêng. */
        List<TongQuanViews.GiaiDoan> giaiDoan = LeadFlow.STAGES.stream()
                .map(s -> new TongQuanViews.GiaiDoan(s, theoGiaiDoan.getOrDefault(s, 0)))
                .toList();
        return new TongQuanViews.PheuLead(tao, truoc, thanhCong, tyLe, giaiDoan);
    }

    /* ════════════════════════ RPT-07 Gói sắp hết hạn ════════════════════════ */

    private TongQuanViews.SapHetHan sapHetHan(List<Long> clb, Long motClb) {
        List<GoiSapHetHanService.Dong> ds;
        try {
            ds = sapHetHan.danhSach(motClb);
        } catch (AccessDeniedException e) {
            return null;
        }
        /* danhSach(null) trả mọi CLB của công ty: chỉ giữ CLB người xem có REPORT_SALES. */
        List<String> duoc = clb.stream().map(String::valueOf).toList();
        List<GoiSapHetHanService.Dong> loc = ds.stream().filter(d -> duoc.contains(d.locationId())).toList();
        int pt = (int) loc.stream().filter(d -> "pt".equals(d.loai())).count();
        return new TongQuanViews.SapHetHan(loc.size(), loc.size() - pt, pt,
                loc.stream().limit(GIOI_HAN_SAP_HET_HAN).toList());
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private ZoneId zoneCua(long t, long branch) {
        Object tz = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", t).setParameter("b", branch)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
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

    private static LocalDate ngayCua(Object o) {
        if (o instanceof java.sql.Date sd) return sd.toLocalDate();
        if (o instanceof LocalDate ld) return ld;
        return LocalDate.parse(String.valueOf(o));
    }

    private static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal b) return b.setScale(0, RoundingMode.HALF_UP).longValueExact();
        return ((Number) o).longValue();
    }
}
