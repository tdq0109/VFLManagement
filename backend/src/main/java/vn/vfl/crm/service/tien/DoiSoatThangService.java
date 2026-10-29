package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.tien.PhieuThuViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.pos.CaThuNganService;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Đối soát tháng của kế toán (PAY-23, SRS v2.2 — sau demo 24/10/2026).
 *
 * <p>Người thu (Sale / Lễ tân / Thu ngân) xác nhận khoản thu ngay khi thu — mọi phương thức trừ công ty tài
 * chính — nên gói kích hoạt không phải chờ kế toán. Cuối tháng kế toán đối chiếu từng khoản đã xác nhận với
 * sao kê ngân hàng / sổ quỹ / máy POS: đánh dấu Khớp hoặc Lệch (Lệch bắt buộc ghi chú và báo Quản lý CLB xử
 * lý bằng huỷ phiếu / hoàn tiền), rồi CHỐT tháng. Tháng đã chốt không đánh dấu lại được và phiếu thu của tháng
 * đó không sửa được nữa.
 *
 * <p>Khoản thuộc tháng theo ngày thu ({@code paid_at}) theo giờ CLB. Gồm cả phiếu chi hoàn tiền đã xác nhận.
 */
@Service
public class DoiSoatThangService {

    static final String QUYEN = "PAYMENT_RECONCILE_MONTH";
    static final String QUYEN_XEM = "REPORT_FINANCE";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final PhieuThuService phieuThu;

    public DoiSoatThangService(PermissionEvaluator permissionEvaluator, AuditService auditService,
                               PhieuThuService phieuThu) {
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.phieuThu = phieuThu;
    }

    private static TenantUserPrincipal nguoi() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return p;
    }

    private void canXem(TenantUserPrincipal p, long branch) {
        if (!permissionEvaluator.hasPermission(p, QUYEN, branch) && !permissionEvaluator.hasPermission(p, QUYEN_XEM, branch)) {
            throw new ProblemException(403, "Bạn không có quyền xem đối soát tháng ở CLB này.");
        }
    }

    private void canDoiSoat(TenantUserPrincipal p, long branch) {
        if (!permissionEvaluator.hasPermission(p, QUYEN, branch)) {
            throw new ProblemException(403, "Chỉ kế toán (PAYMENT_RECONCILE_MONTH) mới đối soát tháng.");
        }
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    public PhieuThuViews.BangThang bang(String locationId, String ky) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long branch = CaThuNganService.idBatBuoc(locationId, "locationId");
        canXem(p, branch);
        String k = ky(ky, t, branch);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select x.id, x.receipt_no, ph.id, ph.so_phieu, x.direction, k.contract_no,
                               coalesce(c.full_name, ph.payer_name), x.method, coalesce(ph.ma_giao_dich, x.external_reference),
                               x.amount, cast(floor(extract(epoch from x.paid_at) * 1000) as bigint),
                               coalesce(eu.full_name, u.login), cs.session_code, x.doi_soat_trang_thai, x.doi_soat_ghi_chu,
                               coalesce(ed.full_name, ud.login), cast(floor(extract(epoch from x.doi_soat_luc) * 1000) as bigint)
                          from payments x
                          join orders o on o.tenant_id = x.tenant_id and o.id = x.order_id
                          join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                          left join phieu_thu ph on ph.tenant_id = x.tenant_id and ph.id = x.phieu_thu_id
                          left join contracts k on k.tenant_id = x.tenant_id and k.order_id = x.order_id
                          left join customers c on c.tenant_id = o.tenant_id and c.id = o.customer_id
                          left join users u on u.tenant_id = x.tenant_id and u.id = x.received_by
                          left join employees eu on eu.tenant_id = u.tenant_id and eu.id = u.employee_id
                          left join users ud on ud.tenant_id = x.tenant_id and ud.id = x.doi_soat_boi
                          left join employees ed on ed.tenant_id = ud.tenant_id and ed.id = ud.employee_id
                          left join cash_sessions cs on cs.tenant_id = x.tenant_id and cs.id = x.cash_session_id
                         where x.tenant_id = :t and o.branch_id = :b and x.status = 'confirmed'
                           and to_char(x.paid_at at time zone b.timezone, 'YYYY-MM') = :ky
                         order by x.paid_at, x.id
                        """)
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", k).getResultList();

        List<PhieuThuViews.KhoanDoiSoat> khoan = new ArrayList<>();
        Map<String, long[]> theoPt = new LinkedHashMap<>();
        for (String m : List.of("tien-mat", "chuyen-khoan", "the", "khac")) theoPt.put(m, new long[4]);
        int khop = 0, lech = 0, chua = 0;
        for (Object[] r : rows) {
            String pt = PhieuThuService.PT_RA.getOrDefault((String) r[7], "khac");
            boolean chi = "refund".equals(r[4]);
            long so = PhieuThuService.vnd(r[9]);
            long[] a = theoPt.get(pt);
            if (chi) a[1] += so; else a[0] += so;
            a[3]++;
            String ds = (String) r[13];
            if ("khop".equals(ds)) khop++;
            else if ("lech".equals(ds)) lech++;
            else chua++;
            khoan.add(new PhieuThuViews.KhoanDoiSoat(str(r[0]), (String) r[1], str(r[2]), (String) r[3],
                    chi ? "chi" : "thu", (String) r[5], (String) r[6], pt, (String) r[8], so,
                    CaThuNganService.isoMs(r[10]), (String) r[11], (String) r[12], ds, (String) r[14], (String) r[15],
                    CaThuNganService.isoMs(r[16])));
        }
        List<PhieuThuViews.TongPhuongThuc> tong = new ArrayList<>();
        theoPt.forEach((m, a) -> {
            if (a[3] > 0) tong.add(new PhieuThuViews.TongPhuongThuc(m, a[0], a[1], a[0] - a[1], (int) a[3]));
        });

        @SuppressWarnings("unchecked")
        List<Object[]> caRows = em.createNativeQuery("""
                        select c.id, c.session_code, cast(c.business_date as text), coalesce(e.full_name, u.login),
                               case when c.status = 'open' then 'dang-mo' when c.reconciled_at is not null then 'da-doi-soat'
                                    else 'da-dong' end,
                               coalesce(c.counted_cash, 0) - coalesce(c.expected_cash, 0)
                          from cash_sessions c
                          join users u on u.tenant_id = c.tenant_id and u.id = c.cashier_user_id
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                         where c.tenant_id = :t and c.branch_id = :b and to_char(c.business_date, 'YYYY-MM') = :ky
                         order by c.business_date, c.id
                        """)
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", k).getResultList();
        List<Long> caIds = caRows.stream().map(r -> ((Number) r[0]).longValue()).toList();
        Map<Long, long[]> tongCa = caIds.isEmpty() ? Map.of() : tongCa(t, caIds);
        List<PhieuThuViews.CaTrongThang> ca = new ArrayList<>();
        for (Object[] r : caRows) {
            long[] a = tongCa.getOrDefault(((Number) r[0]).longValue(), new long[3]);
            ca.add(new PhieuThuViews.CaTrongThang(str(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                    a[0], a[1], a[2], PhieuThuService.vnd(r[5])));
        }

        List<?> chot = em.createNativeQuery("""
                        select cast(floor(extract(epoch from d.chot_luc) * 1000) as bigint), coalesce(e.full_name, u.login), d.ghi_chu
                          from doi_soat_thang d
                          join users u on u.tenant_id = d.tenant_id and u.id = d.chot_boi
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                         where d.tenant_id = :t and d.branch_id = :b and d.ky = :ky
                        """)
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", k).getResultList();
        Object[] c = chot.isEmpty() ? null : (Object[]) chot.getFirst();
        return new PhieuThuViews.BangThang(String.valueOf(branch), k, c != null,
                c == null ? null : CaThuNganService.isoMs(c[0]), c == null ? null : (String) c[1],
                c == null ? null : (String) c[2], khoan.size(), khop, lech, chua, tong, ca, khoan);
    }

    /* ════════════════════════ Ghi ════════════════════════ */

    /**
     * Đánh dấu khoản thu: {@code ketQua} = khop | lech | bo (bỏ đánh dấu). Lệch bắt buộc ghi chú và báo Quản lý
     * CLB. Mọi khoản phải cùng CLB, cùng một tháng chưa chốt.
     */
    @Transactional
    public PhieuThuViews.BangThang danhDau(String locationId, PhieuThuViews.DanhDau in) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long branch = CaThuNganService.idBatBuoc(locationId, "locationId");
        canDoiSoat(p, branch);
        if (in == null || in.khoanThuIds() == null || in.khoanThuIds().isEmpty()) {
            throw ProblemException.field(400, "Chọn khoản thu.", "khoanThuIds", "Chọn ít nhất một khoản thu.");
        }
        String kq = LeadFlow.trimToNull(in.ketQua());
        if (!"khop".equals(kq) && !"lech".equals(kq) && !"bo".equals(kq)) {
            throw ProblemException.field(400, "Kết quả không hợp lệ.", "ketQua", "Chọn Khớp, Lệch hoặc Bỏ đánh dấu.");
        }
        String ghiChu = LeadFlow.trimToNull(in.ghiChu());
        if ("lech".equals(kq) && ghiChu == null) {
            throw ProblemException.field(400, "Ghi lý do lệch.", "ghiChu", "Khoản lệch bắt buộc ghi lý do.");
        }
        List<Long> ids = new ArrayList<>();
        for (String s : in.khoanThuIds()) {
            Long id = LeadFlow.parseIdOrNull(s);
            if (id == null) throw ProblemException.field(400, "Khoản thu không hợp lệ.", "khoanThuIds", "Khoản thu không hợp lệ.");
            ids.add(id);
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select x.id, o.branch_id, to_char(x.paid_at at time zone b.timezone, 'YYYY-MM'), x.status,
                               x.receipt_no, ph.so_phieu, x.amount
                          from payments x
                          join orders o on o.tenant_id = x.tenant_id and o.id = x.order_id
                          join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                          left join phieu_thu ph on ph.tenant_id = x.tenant_id and ph.id = x.phieu_thu_id
                         where x.tenant_id = :t and x.id = any(cast(:ids as bigint[]))
                         for update of x
                        """)
                .setParameter("t", t).setParameter("ids", ids.toArray(new Long[0])).getResultList();
        if (rows.size() != ids.size()) throw ProblemException.notFound("Không tìm thấy khoản thu.");
        String ky = null;
        for (Object[] r : rows) {
            if (((Number) r[1]).longValue() != branch) throw ProblemException.conflict("Khoản thu " + r[4] + " không thuộc CLB này.");
            if (!"confirmed".equals(r[3])) throw ProblemException.conflict("Khoản thu " + r[4] + " chưa xác nhận hoặc đã huỷ.");
            if (ky == null) ky = (String) r[2];
            else if (!ky.equals(r[2])) throw ProblemException.conflict("Các khoản thu phải cùng một tháng.");
        }
        daChotThi409(t, branch, ky);
        em.createNativeQuery("""
                        update payments
                           set doi_soat_trang_thai = cast(nullif(:kq, 'bo') as varchar),
                               doi_soat_ky = case when :kq = 'bo' then null else :ky end,
                               doi_soat_boi = case when :kq = 'bo' then null else cast(:u as bigint) end,
                               doi_soat_luc = case when :kq = 'bo' then null else now() end,
                               doi_soat_ghi_chu = case when :kq = 'bo' then null else nullif(:gc, '') end,
                               updated_at = now()
                         where tenant_id = :t and id = any(cast(:ids as bigint[]))
                        """)
                .setParameter("kq", kq).setParameter("ky", ky).setParameter("u", p.getUserId())
                .setParameter("gc", ghiChu == null ? "" : ghiChu).setParameter("t", t)
                .setParameter("ids", ids.toArray(new Long[0])).executeUpdate();
        auditService.log("DoiSoatThang", (long) branch, "MARK_" + kq.toUpperCase(), null,
                Map.of("ky", ky, "khoanThu", ids, "ghiChu", ghiChu == null ? "" : ghiChu), branch);
        if ("lech".equals(kq)) {
            for (Object[] r : rows) {
                long id = ((Number) r[0]).longValue();
                String so = r[5] != null ? (String) r[5] : (String) r[4];
                phieuThu.baoQuanLy(t, branch, p.getUserId(), "canh_bao.doi_soat_lech", "payment", id,
                        "Đối soát tháng " + ky + ": lệch " + so + " (" + PhieuThuService.vnd(r[6]) + "đ)",
                        "Kế toán ghi: " + ghiChu + ". Xử lý bằng huỷ phiếu hoặc hoàn tiền.");
            }
        }
        return bang(String.valueOf(branch), ky);
    }

    /** Chốt tháng: mọi khoản đã xác nhận của tháng phải được đánh dấu. Chụp số liệu vào doi_soat_thang. */
    @Transactional
    public PhieuThuViews.BangThang chot(PhieuThuViews.ChotThang in) {
        TenantUserPrincipal p = nguoi();
        long t = p.getActiveTenantId();
        long branch = CaThuNganService.idBatBuoc(in == null ? null : in.locationId(), "locationId");
        canDoiSoat(p, branch);
        String ky = ky(in.ky(), t, branch);
        if (YearMonth.parse(ky).isAfter(YearMonth.now(zone(t, branch)))) {
            throw ProblemException.conflict("Chưa tới tháng " + ky + ".");
        }
        daChotThi409(t, branch, ky);
        PhieuThuViews.BangThang b = bang(String.valueOf(branch), ky);
        if (b.soChua() > 0) {
            throw ProblemException.conflict("Còn " + b.soChua() + " khoản thu chưa đối soát trong tháng " + ky + ".");
        }
        long[] pt = new long[5];
        for (PhieuThuViews.TongPhuongThuc x : b.tong()) {
            switch (x.phuongThuc()) {
                case "tien-mat" -> pt[0] += x.thu();
                case "chuyen-khoan" -> pt[1] += x.thu();
                case "the" -> pt[2] += x.thu();
                default -> pt[3] += x.thu();
            }
            pt[4] += x.chi();
        }
        em.createNativeQuery("""
                        insert into doi_soat_thang (tenant_id, branch_id, ky, so_khoan, so_lech, tong_tien_mat,
                                                    tong_chuyen_khoan, tong_the, tong_khac, tong_hoan, ghi_chu, chot_boi)
                        values (:t, :b, :ky, :sk, :sl, :tm, :ck, :the, :khac, :hoan, nullif(:gc, ''), :u)
                        """)
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", ky)
                .setParameter("sk", b.soKhoan()).setParameter("sl", b.soLech())
                .setParameter("tm", pt[0]).setParameter("ck", pt[1]).setParameter("the", pt[2])
                .setParameter("khac", pt[3]).setParameter("hoan", pt[4])
                .setParameter("gc", LeadFlow.trimToNull(in.ghiChu()) == null ? "" : in.ghiChu().trim())
                .setParameter("u", p.getUserId()).executeUpdate();
        auditService.log("DoiSoatThang", (long) branch, "CLOSE_MONTH", null,
                Map.of("ky", ky, "soKhoan", b.soKhoan(), "soLech", b.soLech()), branch);
        return bang(String.valueOf(branch), ky);
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private void daChotThi409(long t, long branch, String ky) {
        boolean daChot = !em.createNativeQuery("select 1 from doi_soat_thang where tenant_id = :t and branch_id = :b and ky = :ky")
                .setParameter("t", t).setParameter("b", branch).setParameter("ky", ky).getResultList().isEmpty();
        if (daChot) throw ProblemException.conflict("Tháng " + ky + " đã chốt đối soát.");
    }

    private String ky(String ky, long t, long branch) {
        String s = LeadFlow.trimToNull(ky);
        if (s == null) return YearMonth.now(zone(t, branch)).toString();
        try {
            return YearMonth.parse(s).toString();
        } catch (RuntimeException e) {
            throw ProblemException.field(400, "Kỳ không hợp lệ.", "ky", "Kỳ dạng YYYY-MM.");
        }
    }

    private ZoneId zone(long t, long branch) {
        Object z = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", t).setParameter("b", branch).getSingleResult();
        try {
            return ZoneId.of(String.valueOf(z));
        } catch (RuntimeException e) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Long, long[]> tongCa(long t, List<Long> ids) {
        Map<Long, long[]> kq = new LinkedHashMap<>();
        for (Object[] r : (List<Object[]>) em.createNativeQuery("""
                        select c.id,
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p where p.tenant_id = c.tenant_id and p.cash_session_id = c.id
                                            and p.status in ('pending', 'confirmed')), 0),
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                                          where p.tenant_id = c.tenant_id and o.branch_id = c.branch_id
                                            and p.received_by = c.cashier_user_id and p.method = 'bank_transfer'
                                            and p.status in ('pending', 'confirmed') and p.cash_session_id is null
                                            and p.paid_at >= c.opened_at and p.paid_at < coalesce(c.closed_at, now())), 0),
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                                          where p.tenant_id = c.tenant_id and o.branch_id = c.branch_id
                                            and p.received_by = c.cashier_user_id and p.method = 'card'
                                            and p.status in ('pending', 'confirmed') and p.cash_session_id is null
                                            and p.paid_at >= c.opened_at and p.paid_at < coalesce(c.closed_at, now())), 0)
                          from cash_sessions c where c.tenant_id = :t and c.id in (:ids)
                        """).setParameter("t", t).setParameter("ids", ids).getResultList()) {
            kq.put(((Number) r[0]).longValue(),
                    new long[]{PhieuThuService.vnd(r[1]), PhieuThuService.vnd(r[2]), PhieuThuService.vnd(r[3])});
        }
        return kq;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(((Number) o).longValue());
    }
}
