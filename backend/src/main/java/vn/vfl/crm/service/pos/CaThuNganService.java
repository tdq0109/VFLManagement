package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.finance.PhanBoThanhToan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Ca thu ngân tại quầy (SRS PAY-15) và bán vé ngày / bán lẻ tại quầy — đợt B, việc 9.
 *
 * <h2>Dữ liệu (V28)</h2>
 * {@code cash_sessions}: một ca gắn với MỘT két ({@code register_code}, hiện chỉ có {@code MAIN}) của
 * một CLB; mỗi két chỉ một ca {@code open} ({@code ux_cash_sessions_one_open}). Phiếu thu tại quầy và
 * phiếu thu TIỀN MẶT ở mọi nơi khác đều gắn vào ca qua {@code payments.cash_session_id}.
 * {@code cash_day_closings}: chốt ngày, chỉ thêm. Trigger {@code crm_guard_cash_day} khoá ngày đã chốt
 * (không mở ca, không thêm / sửa phiếu của ngày đó) và chỉ cho chốt khi mọi ca trong ngày đã đóng.
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Ngày làm việc của ca = ngày mở ca theo múi giờ CLB (ca qua đêm thuộc ngày mở).</li>
 *   <li>Chỉ người giữ ca mới bán vào ca. Người khác thấy ca đang mở ({@code cuaToi = false}) và chỉ
 *       có thể nhận ca bằng "Chuyển ca".</li>
 *   <li>V73: ca tự động ({@code cashier_user_id} NULL, xem {@link CashSessionAutomation}) không có người
 *       giữ riêng — ai có {@code SHIFT_OPEN_CLOSE} tại CLB đều bán / đóng / chuyển được.</li>
 *   <li>Tiền mặt kỳ vọng = tiền đầu ca + tiền mặt thu − tiền mặt chi, chỉ tính phiếu
 *       {@code pending}/{@code confirmed}; phiếu {@code void} không tính.</li>
 *   <li>Đóng ca lệch két bắt buộc ghi lý do. Còn yêu cầu huỷ đang chờ thì chưa đóng được ca.</li>
 *   <li>Chốt ngày (kế toán / quản lý): mọi ca đã đóng, không còn yêu cầu huỷ chờ duyệt, không còn
 *       phiếu tiền mặt chưa xác minh trong ngày.</li>
 * </ul>
 *
 * <h2>Quyền (theo CLB)</h2>
 * {@code SHIFT_OPEN_CLOSE} — mở / đóng / chuyển ca, bán tại quầy, xem ngày làm việc của CLB.
 * {@code SHIFT_RECONCILE} — xem mọi ca (Giám sát ca), đóng hộ ca, chốt ngày.
 * Không dùng {@code @PreAuthorize}: quyền phụ thuộc CLB của từng ca.
 *
 * <p>SQL viết native; mốc thời gian đọc ra dạng epoch ms; tiền là số nguyên đồng.
 */
@Service
public class CaThuNganService {

    static final String QUYEN_CA = "SHIFT_OPEN_CLOSE";
    static final String QUYEN_DOI_SOAT = "SHIFT_RECONCILE";

    static final String KET_MAC_DINH = "MAIN";
    /** Loại sản phẩm bán được tại quầy, không cần hợp đồng. */
    static final Set<String> LOAI_BAN_QUAY = Set.of("day_pass", "pool_ticket", "retail");

    static final Map<String, String> PHUONG_THUC_VAO = Map.of(
            "tien-mat", "cash", "chuyen-khoan", "bank_transfer", "the", "card");
    static final Map<String, String> PHUONG_THUC_RA = Map.of(
            "cash", "tien-mat", "bank_transfer", "chuyen-khoan", "card", "the", "other", "chuyen-khoan");

    private static final int DONG_TOI_DA = 50;
    private static final int SO_LUONG_TOI_DA = 999;
    private static final long TIEN_TOI_DA = 10_000_000_000L;
    private static final int LOC_TOI_DA_NGAY = 62;
    static final String TIEN_TO_KHACH = "Khách vãng lai: ";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final PhanBoThanhToan phanBoThanhToan;
    private final GanCaThuNgan ganCa;
    private final CashSessionAutomation automation;
    /** ĐIỂM MÓC ĐỢT C — sự kiện "khoản thu đã xác nhận" (biên nhận PAY-08). Trường, không qua constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;

    public CaThuNganService(PermissionEvaluator permissionEvaluator, AuditService auditService,
                            PhanBoThanhToan phanBoThanhToan, GanCaThuNgan ganCa,
                            CashSessionAutomation automation) {
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.phanBoThanhToan = phanBoThanhToan;
        this.ganCa = ganCa;
        this.automation = automation;
    }

    /* ════════════════════════ Người đang thao tác ════════════════════════ */

    final class Nguoi {
        final TenantUserPrincipal principal;
        final long tenantId;
        final long userId;
        private final Map<String, Boolean> quyen = new HashMap<>();

        Nguoi() {
            principal = TenantContext.getCurrentPrincipal();
            if (principal == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
            tenantId = principal.getActiveTenantId();
            userId = principal.getUserId();
        }

        boolean co(long branchId, String ma) {
            return quyen.computeIfAbsent(branchId + ":" + ma,
                    k -> permissionEvaluator.hasPermission(principal, ma, branchId));
        }

        boolean lamCa(long branchId) {
            return co(branchId, QUYEN_CA);
        }

        boolean doiSoat(long branchId) {
            return co(branchId, QUYEN_DOI_SOAT);
        }

        /** CLB của tham số locationId; không có / không thấy được thì 404 (không lộ là có). */
        long clb(String locationId, boolean canDoiSoat) {
            Long id = LeadFlow.parseIdOrNull(locationId);
            if (id == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
            Object ok = em.createNativeQuery("select 1 from branches where tenant_id = :t and id = :b")
                    .setParameter("t", tenantId).setParameter("b", id)
                    .getResultList().stream().findFirst().orElse(null);
            if (ok == null) throw ProblemException.notFound("Không tìm thấy CLB.");
            boolean duoc = canDoiSoat ? doiSoat(id) : (lamCa(id) || doiSoat(id));
            if (!duoc) throw new ProblemException(403, canDoiSoat
                    ? "Bạn không có quyền đối soát ca ở CLB này."
                    : "Bạn không có quyền làm ca thu ngân ở CLB này.");
            return id;
        }

        /** Mọi CLB đang hoạt động mà người này làm ca hoặc đối soát được. */
        List<Long> clbThayDuoc() {
            List<Long> ra = new ArrayList<>();
            for (Object o : em.createNativeQuery(
                            "select id from branches where tenant_id = :t and is_active order by id")
                    .setParameter("t", tenantId).getResultList()) {
                long b = ((Number) o).longValue();
                if (lamCa(b) || doiSoat(b)) ra.add(b);
            }
            return ra;
        }
    }

    /** Một dòng cash_sessions đã khoá để ghi. */
    record Ca(long id, long branchId, String code, Long cashierId, String status, long openingCash,
              LocalDate businessDate) {
        /** V73: automatic session — no single holder, anyone with SHIFT_OPEN_CLOSE at the club works in it. */
        boolean automatic() {
            return cashierId == null;
        }

        /** The user holds this session: their own, or the club's automatic session. */
        boolean heldBy(Nguoi n) {
            return (automatic() || cashierId == n.userId) && n.lamCa(branchId);
        }
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    /**
     * Ca đang mở của két chính tại CLB. Trả cả ca của người khác (cuaToi = false) để người nhận ca
     * thấy và bấm Chuyển ca. Chưa có ca = null.
     */
    @Transactional(readOnly = true)
    public PosViews.CaThuNgan caDangMo(String locationId) {
        Nguoi n = new Nguoi();
        long branch = n.clb(locationId, false);
        Object id = em.createNativeQuery("""
                        select id from cash_sessions
                         where tenant_id = :t and branch_id = :b and register_code = :k and status = 'open'
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("k", KET_MAC_DINH)
                .getResultList().stream().findFirst().orElse(null);
        if (id == null) return null;
        return docCa(n, List.of(((Number) id).longValue())).getFirst();
    }

    @Transactional(readOnly = true)
    public List<PosViews.HangQuay> hangQuay(String locationId) {
        Nguoi n = new Nguoi();
        n.clb(locationId, false);
        List<PosViews.HangQuay> ra = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_HANG + " order by p.product_type, p.name")
                .setParameter("t", n.tenantId).setParameter("loai", LOAI_BAN_QUAY)
                .getResultList()) {
            Object[] r = (Object[]) row;
            ra.add(new PosViews.HangQuay(String.valueOf(((Number) r[0]).longValue()), (String) r[1],
                    (String) r[2], vnd(r[3]), (String) r[4],
                    r[6] == null ? 0d : ((Number) r[6]).doubleValue()));
        }
        return ra;
    }

    /** Sản phẩm bán tại quầy + phiên bản giá đang hiệu lực (phiên bản mới nhất còn trong hạn). */
    private static final String SQL_HANG = """
            select p.id, p.code, p.name, v.list_price_gross, p.product_type, v.id, v.tax_rate
              from products p
              join lateral (
                    select pv.id, pv.list_price_gross, pv.tax_rate from product_versions pv
                     where pv.tenant_id = p.tenant_id and pv.product_id = p.id
                       and pv.valid_from <= now() and (pv.valid_to is null or pv.valid_to > now())
                     order by pv.version_no desc limit 1) v on true
             where p.tenant_id = :t and p.is_active and p.product_type in (:loai)
            """;

    /** Giám sát ca: mọi ca trong bộ lọc. Người chỉ có quyền làm ca thấy ca của chính mình. */
    @Transactional(readOnly = true)
    public List<PosViews.CaThuNgan> danhSachCa(String fromDate, String toDate, String locationId,
                                               String cashierId, String status) {
        Nguoi n = new Nguoi();
        LocalDate den = ngay(toDate, "toDate", LocalDate.now(ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH)));
        LocalDate tu = ngay(fromDate, "fromDate", den.minusDays(6));
        if (tu.isAfter(den)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "fromDate",
                "Từ ngày phải trước hoặc bằng đến ngày.");
        if (tu.plusDays(LOC_TOI_DA_NGAY).isBefore(den)) throw ProblemException.field(400,
                "Khoảng ngày quá dài.", "toDate", "Lọc tối đa " + LOC_TOI_DA_NGAY + " ngày.");

        List<Long> clb = LeadFlow.trimToNull(locationId) == null ? n.clbThayDuoc()
                : List.of(n.clb(locationId, false));
        if (clb.isEmpty()) throw new ProblemException(403, "Bạn chưa có quyền xem ca thu ngân ở CLB nào.");
        List<Long> clbDoiSoat = clb.stream().filter(n::doiSoat).toList();
        List<Long> clbCuaMinh = clb.stream().filter(b -> !n.doiSoat(b)).toList();

        String tt = LeadFlow.trimToNull(status);
        String trangThai = tt == null ? "" : switch (tt) {
            case "dang-mo" -> "open";
            case "da-dong" -> "closed";
            case "cho-doi-soat" -> "closed-unreconciled";
            case "da-doi-soat" -> "reconciled";
            default -> throw ProblemException.field(400, "Trạng thái không hợp lệ.", "status",
                    "Chọn dang-mo, da-dong, cho-doi-soat hoặc da-doi-soat.");
        };
        long thuNgan = idLoc(cashierId);

        List<Object> ids = em.createNativeQuery("""
                        select c.id from cash_sessions c
                         where c.tenant_id = :t and c.business_date between :tu and :den
                           and (c.branch_id in (:dsDoiSoat)
                                or (c.branch_id in (:dsCuaMinh) and (c.cashier_user_id = :u or c.cashier_user_id is null)))
                           and (:tt = '' or c.status = :tt
                                or (:tt = 'closed-unreconciled' and c.status = 'closed' and c.reconciled_at is null)
                                or (:tt = 'reconciled' and c.reconciled_at is not null))
                           and (:tn = 0 or c.cashier_user_id = :tn)
                         order by c.opened_at desc
                         limit 500
                        """)
                .setParameter("t", n.tenantId).setParameter("tu", tu).setParameter("den", den)
                .setParameter("dsDoiSoat", clbDoiSoat.isEmpty() ? List.of(-1L) : clbDoiSoat)
                .setParameter("dsCuaMinh", clbCuaMinh.isEmpty() ? List.of(-1L) : clbCuaMinh)
                .setParameter("u", n.userId).setParameter("tt", trangThai).setParameter("tn", thuNgan)
                .getResultList();
        return docCa(n, ids.stream().map(o -> ((Number) o).longValue()).toList());
    }

    @Transactional(readOnly = true)
    public PosViews.CaThuNgan chiTietCa(String caId) {
        Nguoi n = new Nguoi();
        Object[] r = motDong(em.createNativeQuery(
                        "select id, branch_id, cashier_user_id from cash_sessions where tenant_id = :t and id = :c")
                .setParameter("t", n.tenantId).setParameter("c", idBatBuoc(caId, "caId")), "Không tìm thấy ca.");
        long branch = ((Number) r[1]).longValue();
        boolean cuaMinh = r[2] == null || ((Number) r[2]).longValue() == n.userId;
        if (!n.doiSoat(branch) && !(cuaMinh && n.lamCa(branch))) throw ProblemException.notFound("Không tìm thấy ca.");
        return docCa(n, List.of(((Number) r[0]).longValue())).getFirst();
    }

    /** Một ngày làm việc của CLB: mọi ca + trạng thái chốt. Thu ngân xem được ngày của CLB mình. */
    @Transactional(readOnly = true)
    public PosViews.NgayLamViecQuay ngayLamViec(String date, String locationId) {
        Nguoi n = new Nguoi();
        long branch = n.clb(locationId, false);
        LocalDate d = ngay(date, "date", LocalDate.now(zoneCua(n.tenantId, branch)));
        List<Object> ids = em.createNativeQuery("""
                        select id from cash_sessions where tenant_id = :t and branch_id = :b and business_date = :d
                         order by opened_at
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getResultList();
        return new PosViews.NgayLamViecQuay(d.toString(), String.valueOf(branch),
                docCa(n, ids.stream().map(o -> ((Number) o).longValue()).toList()), docChotNgay(n, branch, d));
    }

    /* ════════════════════════ Mở / đóng / chuyển ca ════════════════════════ */

    @Transactional
    public PosViews.CaThuNgan moCa(PosViews.MoCa in) {
        Nguoi n = new Nguoi();
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu mở ca.");
        long branch = n.clb(in.locationId(), false);
        if (!n.lamCa(branch)) throw new ProblemException(403, "Bạn không có quyền mở ca ở CLB này.");
        long tienDau = tien(in.tienDauCa(), "tienDauCa", "Nhập tiền đầu ca.");
        long id = taoCa(n, branch, tienDau, 0L);
        auditService.log("CashSession", id, "OPEN", null, Map.of("tienDauCa", tienDau), branch);
        return docCa(n, List.of(id)).getFirst();
    }

    @Transactional
    public PosViews.CaThuNgan dongCa(String caId, PosViews.DongCa in) {
        Nguoi n = new Nguoi();
        Ca ca = khoaCa(n, caId);
        dong(n, ca, in, false);
        return docCa(n, List.of(ca.id())).getFirst();
    }

    /**
     * Chuyển ca: đóng ca đang chạy rồi mở ngay ca kế tiếp cho NGƯỜI BẤM, trong một giao dịch. Tiền
     * đầu ca sau = tiền đếm cuối ca trước. Người nhận ca bấm sau khi cùng người giao đếm két.
     */
    @Transactional
    public PosViews.KetQuaChuyenCa chuyenCa(String caId, PosViews.DongCa in) {
        Nguoi n = new Nguoi();
        Ca ca = khoaCa(n, caId);
        if (!n.lamCa(ca.branchId())) throw new ProblemException(403, "Bạn không có quyền nhận ca ở CLB này.");
        long dem = dong(n, ca, in, true);
        long moi = taoCa(n, ca.branchId(), dem, ca.id());
        auditService.log("CashSession", moi, "HANDOVER", Map.of("tuCa", ca.code()), Map.of("tienDauCa", dem),
                ca.branchId());
        List<PosViews.CaThuNgan> hai = docCa(n, List.of(ca.id(), moi));
        return new PosViews.KetQuaChuyenCa(hai.get(0), hai.get(1));
    }

    private long taoCa(Nguoi n, long branch, long tienDau, long tuCa) {
        /* Một khoá cho cả việc đặt mã ca lẫn kiểm "đang có ca mở" — cùng khoá với job tự mở / đóng ca (V73). */
        automation.lockBranch(n.tenantId, branch);
        return automation.insertSession(n.tenantId, branch, LocalDate.now(zoneCua(n.tenantId, branch)), n.userId, tienDau, tuCa);
    }

    /** Đóng ca đã khoá. Trả tiền đếm được. */
    private long dong(Nguoi n, Ca ca, PosViews.DongCa in, boolean chuyenCa) {
        if (!"open".equals(ca.status())) throw ProblemException.conflict("Ca " + ca.code() + " đã đóng.");
        boolean cuaMinh = ca.heldBy(n);
        if (!cuaMinh && !n.doiSoat(ca.branchId()) && !(chuyenCa && n.lamCa(ca.branchId()))) {
            throw new ProblemException(403, "Chỉ người giữ ca hoặc người đối soát mới đóng được ca này.");
        }
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu đóng ca.");
        long dem = tien(in.tienDemCuoiCa(), "tienDemCuoiCa", "Nhập tiền mặt đếm được.");
        String ghiChu = LeadFlow.trimToNull(in.ghiChu());

        if (HuyPhieuThuService.coBang(em) && soYeuCauHuyCho(n.tenantId, ca.id()) > 0) {
            throw ProblemException.conflict("Ca còn yêu cầu huỷ phiếu đang chờ duyệt. Nhờ quản lý duyệt / từ chối, "
                    + "hoặc rút yêu cầu trước khi đóng ca.");
        }
        long kyVong = tienMatKyVong(n.tenantId, ca.id(), ca.openingCash());
        if (dem != kyVong && ghiChu == null) {
            throw ProblemException.field(400, "Két lệch " + (dem - kyVong) + " đ — ghi lý do trước khi đóng ca.",
                    "ghiChu", "Lệch két thì bắt buộc ghi lý do.");
        }
        try {
            em.createNativeQuery("""
                            update cash_sessions
                               set status = 'closed', closed_at = now(), closed_by = :u, counted_cash = :dem,
                                   expected_cash = :kv, close_note = nullif(:gc, ''), updated_at = now()
                             where tenant_id = :t and id = :c and status = 'open'
                            """)
                    .setParameter("u", n.userId).setParameter("dem", BigDecimal.valueOf(dem))
                    .setParameter("kv", BigDecimal.valueOf(Math.max(0, kyVong)))
                    .setParameter("gc", ghiChu == null ? "" : ghiChu)
                    .setParameter("t", n.tenantId).setParameter("c", ca.id())
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw doiLoiDb(e);
        }
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("tienDem", dem);
        sau.put("tienKyVong", kyVong);
        sau.put("chenhLech", dem - kyVong);
        if (ghiChu != null) sau.put("ghiChu", ghiChu);
        auditService.log("CashSession", ca.id(), chuyenCa ? "CLOSE_HANDOVER" : "CLOSE", null, sau, ca.branchId());
        return dem;
    }

    /**
     * Đối soát ca đã chốt (PAY-15, AC-036, BR-65): người thứ hai — Quản lý CLB hoặc Kế toán
     * ({@code SHIFT_RECONCILE}) — xem tiền đếm / kỳ vọng / chênh lệch rồi xác nhận. Người thu không tự
     * đối soát ca của mình ({@code SELF_RECONCILE_NOT_ALLOWED}; DB cũng chặn bằng
     * {@code ck_cash_sessions_not_self_reconcile}). Két lệch thì nhận xét đối soát bắt buộc.
     */
    @Transactional
    public PosViews.CaThuNgan doiSoatCa(String caId, PosViews.DoiSoatCa in) {
        Nguoi n = new Nguoi();
        Ca ca = khoaCa(n, caId);
        if (!n.doiSoat(ca.branchId())) {
            throw new ProblemException(403, "Đối soát ca cần quyền SHIFT_RECONCILE tại CLB này.", null, "PERMISSION_DENIED");
        }
        if (ca.cashierId() != null && ca.cashierId() == n.userId) {
            throw new ProblemException(403, "Người thu không tự đối soát ca của mình — nhờ Quản lý CLB hoặc Kế toán.",
                    null, "SELF_RECONCILE_NOT_ALLOWED");
        }
        if ("open".equals(ca.status())) {
            throw new ProblemException(409, "Ca " + ca.code() + " chưa chốt — người thu đóng ca trước.", null, "SHIFT_NOT_CLOSED");
        }
        Object[] r = (Object[]) em.createNativeQuery("""
                        select reconciled_at is not null, coalesce(counted_cash, 0), coalesce(expected_cash, 0)
                          from cash_sessions where tenant_id = :t and id = :c
                        """)
                .setParameter("t", n.tenantId).setParameter("c", ca.id()).getSingleResult();
        if (Boolean.TRUE.equals(r[0])) {
            return docCa(n, List.of(ca.id())).getFirst();
        }
        /* V73: a day closed by the system still waits for review — its sessions can be reconciled until then. */
        if (daChot(n.tenantId, ca.branchId(), ca.businessDate()) && !choDuyet(n.tenantId, ca.branchId(), ca.businessDate())) {
            throw ProblemException.conflict("Ngày " + ca.businessDate() + " đã chốt.");
        }
        long chenh = vnd(r[1]) - vnd(r[2]);
        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        if (chenh != 0 && ghiChu == null) {
            throw ProblemException.field(400, "Ca lệch " + chenh + " đ — ghi nhận xét đối soát.",
                    "ghiChu", "Két lệch thì người đối soát phải ghi nhận xét.");
        }
        try {
            em.createNativeQuery("""
                            update cash_sessions
                               set reconciled_at = now(), reconciled_by = :u, reconcile_note = nullif(:gc, ''),
                                   updated_at = now()
                             where tenant_id = :t and id = :c and status = 'closed' and reconciled_at is null
                            """)
                    .setParameter("u", n.userId).setParameter("gc", ghiChu == null ? "" : ghiChu)
                    .setParameter("t", n.tenantId).setParameter("c", ca.id())
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw doiLoiDb(e);
        }
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("chenhLech", chenh);
        if (ghiChu != null) sau.put("ghiChu", ghiChu);
        auditService.log("CashSession", ca.id(), "RECONCILE", null, sau, ca.branchId());
        return docCa(n, List.of(ca.id())).getFirst();
    }

    /* ════════════════════════ Bán tại quầy ════════════════════════ */

    /**
     * Bán vé ngày / bán lẻ: một đơn kênh {@code pos} đã xác nhận + một phiếu thu đã xác minh gắn vào
     * ca. Giá lấy từ phiên bản giá đang hiệu lực, KHÔNG tin đơn giá client gửi.
     */
    @Transactional
    public PosViews.GiaoDich banHang(String caId, PosViews.BanHang in) {
        Nguoi n = new Nguoi();
        Ca ca = khoaCa(n, caId);
        if (!"open".equals(ca.status())) throw ProblemException.conflict("Ca " + ca.code() + " đã đóng.");
        if (!n.lamCa(ca.branchId())) throw new ProblemException(403, "Bạn không có quyền bán tại quầy ở CLB này.");
        if (!ca.heldBy(n)) {
            throw ProblemException.conflict("Ca " + ca.code() + " đang do người khác giữ. Bấm Chuyển ca để nhận ca "
                    + "trước khi bán.");
        }
        if (in == null || in.dong() == null || in.dong().isEmpty()) {
            throw ProblemException.field(400, "Giỏ hàng trống.", "dong", "Chọn ít nhất một món.");
        }
        if (in.dong().size() > DONG_TOI_DA) {
            throw ProblemException.field(400, "Giỏ quá nhiều dòng.", "dong", "Tối đa " + DONG_TOI_DA + " dòng.");
        }
        String method = PHUONG_THUC_VAO.get(LeadFlow.trimToNull(in.phuongThuc()));
        if (method == null) {
            throw ProblemException.field(400, "Chọn phương thức thanh toán.", "phuongThuc",
                    "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        String khachTen = catNgan(LeadFlow.trimToNull(in.khachTen()), 100);
        String khachSdt = LeadFlow.trimToNull(in.khachSdt());
        if (khachSdt != null) {
            khachSdt = khachSdt.replaceAll("[\\s.\\-]", "");
            if (!khachSdt.matches("\\+?[0-9]{8,15}")) {
                throw ProblemException.field(400, "Số điện thoại không hợp lệ.", "khachSdt",
                        "Số điện thoại gồm 8–15 chữ số.");
            }
        }

        /* Gom dòng trùng sản phẩm, đọc giá hiệu lực. */
        Map<Long, Integer> soLuong = new LinkedHashMap<>();
        ProblemException.Errors loi = new ProblemException.Errors();
        for (int i = 0; i < in.dong().size(); i++) {
            PosViews.DongBan d = in.dong().get(i);
            Long sp = d == null ? null : LeadFlow.parseIdOrNull(d.sanPhamId());
            int sl = d == null || d.soLuong() == null ? 0 : d.soLuong();
            if (sp == null) {
                loi.add("dong[" + i + "].sanPhamId", "Sản phẩm không hợp lệ.");
            } else if (sl < 1 || sl > SO_LUONG_TOI_DA) {
                loi.add("dong[" + i + "].soLuong", "Số lượng từ 1 đến " + SO_LUONG_TOI_DA + ".");
            } else {
                soLuong.merge(sp, sl, Integer::sum);
            }
        }
        loi.throwIfAny("Giỏ hàng chưa hợp lệ.");

        Map<Long, Object[]> hang = new HashMap<>();
        for (Object row : em.createNativeQuery(SQL_HANG + " and p.id in (:ids)")
                .setParameter("t", n.tenantId).setParameter("loai", LOAI_BAN_QUAY)
                .setParameter("ids", List.copyOf(soLuong.keySet())).getResultList()) {
            Object[] r = (Object[]) row;
            hang.put(((Number) r[0]).longValue(), r);
        }
        for (Long sp : soLuong.keySet()) {
            if (!hang.containsKey(sp)) {
                throw ProblemException.field(400, "Có món không còn bán tại quầy.", "dong",
                        "Sản phẩm " + sp + " không bán tại quầy hoặc chưa có giá hiệu lực. Tải lại danh sách hàng.");
            }
        }

        Tenant tenant = em.getReference(Tenant.class, n.tenantId);
        User nguoiBan = em.getReference(User.class, n.userId);
        OffsetDateTime luc = OffsetDateTime.now();

        Order don = Order.builder()
                .tenant(tenant)
                .orderNo(soKeTiep(n.tenantId, "ORD-%05d", "orders", "order_no", 4))
                .branch(em.getReference(Branch.class, ca.branchId()))
                .channel("pos")
                .status("confirmed")
                .currency("VND")
                .soldAt(luc)
                .createdBy(nguoiBan)
                .notes(ghiChuKhach(khachTen, khachSdt))
                .build();
        em.persist(don);

        BigDecimal tong = BigDecimal.ZERO;
        int lineNo = 0;
        for (Map.Entry<Long, Integer> e : soLuong.entrySet()) {
            Object[] r = hang.get(e.getKey());
            ProductVersion pv = em.find(ProductVersion.class, ((Number) r[5]).longValue());
            BigDecimal donGia = pv.getListPriceGross();
            BigDecimal thue = pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate();
            /* QĐ1: giá niêm yết chưa VAT; thuế cộng theo dòng (ThueVat, cùng phép tính với hợp đồng). */
            vn.vfl.crm.service.sales.pricing.ThueVat.Dong tien =
                    vn.vfl.crm.service.sales.pricing.ThueVat.dongDon(donGia, e.getValue(), BigDecimal.ZERO, BigDecimal.ZERO, thue);
            BigDecimal gross = tien.gross();
            lineNo++;
            em.persist(OrderItem.builder()
                    .tenant(tenant).order(don).lineNo(lineNo).productVersion(pv)
                    .saleType("new")
                    .descriptionSnapshot(catNgan((String) r[2], 255))
                    .quantity(e.getValue())
                    .unitPriceGross(donGia)
                    .discountRate(BigDecimal.ZERO)
                    .discountAmount(BigDecimal.ZERO)
                    .taxRate(thue)
                    .grossAmount(gross)
                    .taxAmount(tien.tax())
                    .netAmount(tien.net())
                    .priceIncludesTax(false)
                    .isGift(false)
                    .bonusSessions(0).bonusDays(0).bonusMonths(0)
                    .build());
            tong = tong.add(gross);
        }
        if (tong.signum() <= 0) {
            throw ProblemException.field(400, "Tổng tiền phải lớn hơn 0.", "dong",
                    "Giỏ toàn món 0 đ — không cần lập phiếu thu.");
        }

        Payment phieu = Payment.builder()
                .tenant(tenant)
                .receiptNo(soPhieuThu(n.tenantId))
                .order(don)
                .direction("receipt")
                .method(method)
                .status("confirmed")
                .amount(tong)
                .posFee(BigDecimal.ZERO)
                .paidAt(luc)
                .confirmedAt(luc)
                .receivedBy(nguoiBan)
                .confirmedBy(nguoiBan)
                .idempotencyKey("POS-" + ca.id() + "-" + UUID.randomUUID())
                .build();
        em.persist(phieu);
        em.flush();
        ganCa.ganVaoCa(n.tenantId, phieu.getId(), ca.id());
        phanBoThanhToan.phanBo(phieu, don);
        // ĐIỂM MÓC ĐỢT C — PAY-08: phiếu bán quầy đã xác nhận → biên nhận (c_tien nghe).
        vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien,
                new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(n.tenantId, phieu.getId(), don.getId()));

        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("ca", ca.code());
        sau.put("phieu", phieu.getReceiptNo());
        sau.put("tongTien", tong.toPlainString());
        sau.put("phuongThuc", method);
        auditService.log("Payment", phieu.getId(), "POS_SALE", null, sau, ca.branchId());

        em.flush();
        return docGiaoDich(n, List.of(ca.id())).getOrDefault(ca.id(), List.of()).stream()
                .filter(g -> g.id().equals(String.valueOf(phieu.getId())))
                .findFirst().orElseThrow();
    }

    /* ════════════════════════ Chốt ngày ════════════════════════ */

    @Transactional
    public PosViews.ChotNgay chotNgay(PosViews.ChotNgayInput in) {
        Nguoi n = new Nguoi();
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu chốt ngày.");
        long branch = n.clb(in.locationId(), true);
        LocalDate d = ngay(in.ngay(), "ngay", null);
        if (d == null) throw ProblemException.field(400, "Chọn ngày cần chốt.", "ngay", "Chọn ngày cần chốt.");
        if (d.isAfter(LocalDate.now(zoneCua(n.tenantId, branch)))) {
            throw ProblemException.field(400, "Chưa tới ngày này.", "ngay", "Không chốt được ngày trong tương lai.");
        }
        em.createNativeQuery("select pg_advisory_xact_lock(cast(:a as int), cast(:b as int))")
                .setParameter("a", (int) n.tenantId).setParameter("b", ("cash_sessions:" + branch).hashCode())
                .getSingleResult();
        if (daChot(n.tenantId, branch, d)) throw ProblemException.conflict("Ngày " + d + " đã chốt.");

        List<?> dangMo = em.createNativeQuery("""
                        select session_code from cash_sessions
                         where tenant_id = :t and branch_id = :b and business_date = :d and status = 'open'
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getResultList();
        if (!dangMo.isEmpty()) {
            throw ProblemException.conflict("Còn ca chưa đóng: " + String.join(", ", dangMo.stream().map(String::valueOf).toList())
                    + ". Đóng hết ca trong ngày rồi mới chốt.");
        }
        /* PAY-15: mọi ca trong ngày phải được người thứ hai đối soát rồi mới chốt ngày. */
        List<?> chuaDoiSoat = em.createNativeQuery("""
                        select session_code from cash_sessions
                         where tenant_id = :t and branch_id = :b and business_date = :d
                           and status = 'closed' and reconciled_at is null
                         order by session_code
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getResultList();
        if (!chuaDoiSoat.isEmpty()) {
            throw new ProblemException(409, "Còn ca chưa đối soát: "
                    + String.join(", ", chuaDoiSoat.stream().map(String::valueOf).toList())
                    + ". Quản lý CLB hoặc Kế toán (không phải người thu) đối soát từng ca trước khi chốt ngày.",
                    null, "SHIFT_NOT_RECONCILED");
        }
        if (HuyPhieuThuService.coBang(em)) {
            long cho = ((Number) em.createNativeQuery("""
                            select count(*) from payment_void_requests r
                              join cash_sessions c on c.tenant_id = r.tenant_id and c.id = r.cash_session_id
                             where r.tenant_id = :t and r.status = 'pending' and c.branch_id = :b and c.business_date = :d
                            """)
                    .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d)
                    .getSingleResult()).longValue();
            if (cho > 0) throw ProblemException.conflict("Còn " + cho + " yêu cầu huỷ phiếu chờ duyệt trong ngày.");
        }
        List<?> chuaXacMinh = em.createNativeQuery("""
                        select p.receipt_no from payments p
                          join cash_sessions c on c.tenant_id = p.tenant_id and c.id = p.cash_session_id
                         where p.tenant_id = :t and c.branch_id = :b and c.business_date = :d and p.status = 'pending'
                         order by p.receipt_no limit 20
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getResultList();
        if (!chuaXacMinh.isEmpty()) {
            throw ProblemException.conflict("Còn phiếu thu chưa xác minh trong ngày: "
                    + String.join(", ", chuaXacMinh.stream().map(String::valueOf).toList())
                    + ". Xác minh (hoặc huỷ) trước khi chốt ngày.");
        }

        Object[] tong = (Object[]) em.createNativeQuery("""
                        select count(distinct c.id),
                               coalesce(sum(case when p.method = 'cash' then x.so end), 0),
                               coalesce(sum(case when p.method = 'bank_transfer' then x.so end), 0),
                               coalesce(sum(case when p.method = 'card' then x.so end), 0),
                               coalesce(sum(case when p.method not in ('cash', 'bank_transfer', 'card') then x.so end), 0)
                          from cash_sessions c
                          left join payments p on p.tenant_id = c.tenant_id and p.cash_session_id = c.id
                                              and p.status in ('pending', 'confirmed')
                          left join lateral (select case p.direction when 'refund' then -p.amount else p.amount end so) x on true
                         where c.tenant_id = :t and c.branch_id = :b and c.business_date = :d
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getSingleResult();
        Object[] ket = (Object[]) em.createNativeQuery("""
                        select coalesce(sum(expected_cash), 0), coalesce(sum(counted_cash), 0)
                          from cash_sessions where tenant_id = :t and branch_id = :b and business_date = :d
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getSingleResult();

        String ghiChu = LeadFlow.trimToNull(in.ghiChu());
        long id = soMoi("cash_day_closings");
        try {
            em.createNativeQuery("""
                            insert into cash_day_closings (id, tenant_id, branch_id, business_date, closed_at, closed_by,
                                                           session_count, cash_total, transfer_total, card_total,
                                                           other_total, expected_cash, counted_cash, note)
                            values (:id, :t, :b, :d, now(), :u, :sc, :tm, :ck, :the, :khac, :kv, :dem, nullif(:gc, ''))
                            """)
                    .setParameter("id", id).setParameter("t", n.tenantId).setParameter("b", branch)
                    .setParameter("d", d).setParameter("u", n.userId)
                    .setParameter("sc", ((Number) tong[0]).intValue())
                    .setParameter("tm", tong[1]).setParameter("ck", tong[2]).setParameter("the", tong[3])
                    .setParameter("khac", tong[4]).setParameter("kv", ket[0]).setParameter("dem", ket[1])
                    .setParameter("gc", ghiChu == null ? "" : ghiChu)
                    .executeUpdate();
        } catch (RuntimeException e) {
            throw doiLoiDb(e);
        }
        auditService.log("CashDayClosing", id, "CLOSE_DAY", null,
                Map.of("ngay", d.toString(), "soCa", ((Number) tong[0]).intValue()), branch);
        return docChotNgay(n, branch, d);
    }

    /**
     * V73: a manager / accountant ({@code SHIFT_RECONCILE}) confirms a day closing saved by the system. Like the
     * manual "Chốt ngày" (PAY-15), every session of the day must be reconciled by a second person first.
     */
    @Transactional
    public PosViews.ChotNgay reviewDayClosing(String closingId, PosViews.ReviewDayClosing in) {
        Nguoi n = new Nguoi();
        Object[] r = motDong(em.createNativeQuery("""
                        select id, branch_id, business_date, is_auto, reviewed_at is not null
                          from cash_day_closings where tenant_id = :t and id = :k for update
                        """)
                .setParameter("t", n.tenantId).setParameter("k", idBatBuoc(closingId, "closingId")),
                "Không tìm thấy bản chốt ngày.");
        long branch = ((Number) r[1]).longValue();
        LocalDate day = CashSessionAutomation.toDate(r[2]);
        if (!n.doiSoat(branch)) {
            throw new ProblemException(403, "Duyệt chốt ngày cần quyền SHIFT_RECONCILE tại CLB này.", null,
                    "PERMISSION_DENIED");
        }
        if (!Boolean.TRUE.equals(r[3])) throw ProblemException.conflict("Ngày " + day + " do người chốt tay, không cần duyệt.");
        if (Boolean.TRUE.equals(r[4])) return docChotNgay(n, branch, day);
        List<?> notReconciled = em.createNativeQuery("""
                        select session_code from cash_sessions
                         where tenant_id = :t and branch_id = :b and business_date = :d and reconciled_at is null
                         order by session_code
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", day).getResultList();
        if (!notReconciled.isEmpty()) {
            throw new ProblemException(409, "Còn ca chưa đối soát: "
                    + String.join(", ", notReconciled.stream().map(String::valueOf).toList())
                    + ". Đếm két và đối soát từng ca trước khi duyệt chốt ngày.", null, "SHIFT_NOT_RECONCILED");
        }
        String note = in == null ? null : LeadFlow.trimToNull(in.note());
        em.createNativeQuery("""
                        update cash_day_closings set reviewed_at = now(), reviewed_by = :u, review_note = nullif(:n, '')
                         where tenant_id = :t and id = :k and reviewed_at is null
                        """)
                .setParameter("u", n.userId).setParameter("n", note == null ? "" : catNgan(note, 1000))
                .setParameter("t", n.tenantId).setParameter("k", ((Number) r[0]).longValue())
                .executeUpdate();
        auditService.log("CashDayClosing", ((Number) r[0]).longValue(), "REVIEW_DAY", null,
                Map.of("ngay", day.toString()), branch);
        return docChotNgay(n, branch, day);
    }

    /** V73: saved monthly summary of a club ({@code month} = yyyy-MM); null when the job has not saved it yet. */
    @Transactional(readOnly = true)
    public PosViews.MonthSummary monthSummary(String locationId, String month) {
        Nguoi n = new Nguoi();
        long branch = idBatBuoc(locationId, "locationId");
        /* Same readers as the monthly reconciliation screen (DoiSoatThangService) plus shift reconcilers. */
        if (!n.co(branch, "PAYMENT_RECONCILE_MONTH") && !n.co(branch, "REPORT_FINANCE") && !n.doiSoat(branch)) {
            throw new ProblemException(403, "Bạn không có quyền xem tổng hợp tháng ở CLB này.");
        }
        java.time.YearMonth ym;
        try {
            ym = java.time.YearMonth.parse(LeadFlow.trimToNull(month) == null ? "" : month.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw ProblemException.field(400, "Tháng không hợp lệ.", "month", "Chọn tháng dạng yyyy-MM.");
        }
        List<?> rows = em.createNativeQuery("""
                        select cash_in, transfer_in, card_in, other_in, refund_out, payment_count, closed_day_count,
                               unreviewed_day_count, expected_cash, counted_cash,
                               cast(extract(epoch from created_at) * 1000 as bigint)
                          from cash_month_summaries where tenant_id = :t and branch_id = :b and month_start = :m
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("m", ym.atDay(1)).getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = (Object[]) rows.getFirst();
        long in = vnd(r[0]) + vnd(r[1]) + vnd(r[2]) + vnd(r[3]);
        return new PosViews.MonthSummary(ym.toString(), String.valueOf(branch), vnd(r[0]), vnd(r[1]), vnd(r[2]),
                vnd(r[3]), vnd(r[4]), in - vnd(r[4]), ((Number) r[5]).intValue(), ((Number) r[6]).intValue(),
                ((Number) r[7]).intValue(), vnd(r[8]), vnd(r[9]), isoMs(r[10]));
    }

    /* ════════════════════════ Đọc chi tiết ════════════════════════ */

    private static final String SQL_CA = """
            select c.id, c.session_code, c.cashier_user_id, coalesce(e.full_name, u.login), c.branch_id, b.name,
                   c.business_date, cast(extract(epoch from c.opened_at) * 1000 as bigint),
                   cast(extract(epoch from c.closed_at) * 1000 as bigint), c.opening_cash, c.counted_cash,
                   c.close_note, c.status, c.handover_from_id, c.closed_by, coalesce(e2.full_name, u2.login),
                   cast(extract(epoch from c.reconciled_at) * 1000 as bigint), coalesce(e3.full_name, u3.login),
                   c.reconcile_note, c.auto_opened, c.auto_closed
              from cash_sessions c
              join branches b on b.tenant_id = c.tenant_id and b.id = c.branch_id
              left join users u on u.tenant_id = c.tenant_id and u.id = c.cashier_user_id
              left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
              left join users u2 on u2.tenant_id = c.tenant_id and u2.id = c.closed_by
              left join employees e2 on e2.tenant_id = u2.tenant_id and e2.id = u2.employee_id
              left join users u3 on u3.tenant_id = c.tenant_id and u3.id = c.reconciled_by
              left join employees e3 on e3.tenant_id = u3.tenant_id and e3.id = u3.employee_id
             where c.tenant_id = :t and c.id in (:ids)
            """;

    /**
     * Tổng thu − chi của từng ca theo phương thức: [tiền mặt, chuyển khoản, thẻ] (SRS v2.2 — chốt ca tổng hợp
     * cả tiền mặt và chuyển khoản). Tiền mặt = phiếu gắn ca. Chuyển khoản / thẻ không gắn ca: tính phiếu do
     * chính thu ngân của ca lập tại CLB của ca, trong khung giờ mở → đóng (ca đang mở: tới bây giờ).
     */
    @SuppressWarnings("unchecked")
    Map<Long, long[]> tongTheoPhuongThuc(long tenantId, List<Long> ids) {
        Map<Long, long[]> kq = new HashMap<>();
        for (Object[] r : (List<Object[]>) em.createNativeQuery("""
                        select c.id,
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p where p.tenant_id = c.tenant_id and p.cash_session_id = c.id
                                            and p.status in ('pending', 'confirmed')), 0),
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                                          where p.tenant_id = c.tenant_id and o.branch_id = c.branch_id
                                            and (c.cashier_user_id is null or p.received_by = c.cashier_user_id)
                                            and p.method = 'bank_transfer'
                                            and p.status in ('pending', 'confirmed') and p.cash_session_id is null
                                            and p.paid_at >= c.opened_at and p.paid_at < coalesce(c.closed_at, now())), 0),
                               coalesce((select sum(case p.direction when 'refund' then -p.amount else p.amount end)
                                           from payments p join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                                          where p.tenant_id = c.tenant_id and o.branch_id = c.branch_id
                                            and (c.cashier_user_id is null or p.received_by = c.cashier_user_id)
                                            and p.method = 'card'
                                            and p.status in ('pending', 'confirmed') and p.cash_session_id is null
                                            and p.paid_at >= c.opened_at and p.paid_at < coalesce(c.closed_at, now())), 0)
                          from cash_sessions c
                         where c.tenant_id = :t and c.id in (:ids)
                        """).setParameter("t", tenantId).setParameter("ids", ids).getResultList()) {
            kq.put(((Number) r[0]).longValue(), new long[]{vnd(r[1]), vnd(r[2]), vnd(r[3])});
        }
        return kq;
    }

    /** Đọc các ca theo đúng thứ tự id truyền vào, kèm giao dịch. */
    List<PosViews.CaThuNgan> docCa(Nguoi n, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        em.flush();
        Map<Long, List<PosViews.GiaoDich>> gd = docGiaoDich(n, ids);
        Map<Long, Integer> cho = soYeuCauHuyChoTheoCa(n.tenantId, ids);
        Map<Long, long[]> theoPt = tongTheoPhuongThuc(n.tenantId, ids);
        Map<Long, PosViews.CaThuNgan> theoId = new HashMap<>();
        for (Object row : em.createNativeQuery(SQL_CA).setParameter("t", n.tenantId).setParameter("ids", ids)
                .getResultList()) {
            Object[] r = (Object[]) row;
            long id = ((Number) r[0]).longValue();
            List<PosViews.GiaoDich> ds = gd.getOrDefault(id, List.of());
            long dau = vnd(r[9]);
            long kyVong = dau + ds.stream().filter(g -> !g.daHuy() && "tien-mat".equals(g.phuongThuc()))
                    .mapToLong(PosViews.GiaoDich::tongTien).sum();
            Long thuNgan = r[2] == null ? null : ((Number) r[2]).longValue();
            long clbCa = ((Number) r[4]).longValue();
            boolean tuDongDong = Boolean.TRUE.equals(r[20]);
            theoId.put(id, new PosViews.CaThuNgan(
                    String.valueOf(id), (String) r[1], thuNgan == null ? null : String.valueOf(thuNgan),
                    thuNgan == null ? "Ca tự động" : (String) r[3],
                    String.valueOf(((Number) r[4]).longValue()), (String) r[5], String.valueOf(r[6]),
                    isoMs(r[7]), isoMs(r[8]), dau, r[10] == null ? null : vnd(r[10]), (String) r[11],
                    "open".equals(r[12]) ? "dang-mo" : "da-dong", /* đã đối soát: doiSoatLuc != null */
                    thuNgan == null ? n.lamCa(clbCa) : thuNgan == n.userId,
                    r[13] == null ? null : String.valueOf(((Number) r[13]).longValue()),
                    r[14] == null ? null : String.valueOf(((Number) r[14]).longValue()),
                    tuDongDong ? "Hệ thống" : (String) r[15],
                    kyVong, cho.getOrDefault(id, 0), ds,
                    r[16] == null ? null : isoMs(r[16]), (String) r[17], (String) r[18],
                    theoPt.getOrDefault(id, new long[3])[0], theoPt.getOrDefault(id, new long[3])[1],
                    theoPt.getOrDefault(id, new long[3])[2],
                    Boolean.TRUE.equals(r[19]), tuDongDong));
        }
        return ids.stream().map(theoId::get).filter(Objects::nonNull).toList();
    }

    private static final String SQL_GIAO_DICH = """
            select p.id, p.receipt_no, p.cash_session_id, p.method, p.status, p.direction, p.amount,
                   cast(extract(epoch from p.paid_at) * 1000 as bigint), o.channel, o.order_no, o.notes,
                   p.received_by, coalesce(e.full_name, u.login), k.contract_no
              from payments p
              join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
              join users u on u.tenant_id = p.tenant_id and u.id = p.received_by
              left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
              left join contracts k on k.tenant_id = o.tenant_id and k.order_id = o.id
             where p.tenant_id = :t and p.cash_session_id in (:ids)
             order by p.paid_at, p.id
            """;

    /** Giao dịch của các ca, theo id ca. */
    Map<Long, List<PosViews.GiaoDich>> docGiaoDich(Nguoi n, List<Long> caIds) {
        Map<Long, List<PosViews.GiaoDich>> ra = new HashMap<>();
        if (caIds.isEmpty()) return ra;
        List<Object[]> phieu = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_GIAO_DICH).setParameter("t", n.tenantId)
                .setParameter("ids", caIds).getResultList()) {
            phieu.add((Object[]) row);
        }
        if (phieu.isEmpty()) return ra;
        List<Long> pIds = phieu.stream().map(r -> ((Number) r[0]).longValue()).toList();

        /* Dòng hàng: chỉ đơn bán tại quầy mới hiện từng món. */
        Map<Long, List<PosViews.DongHang>> dong = new HashMap<>();
        for (Object row : em.createNativeQuery("""
                        select p.id, pv.product_id, oi.description_snapshot, oi.unit_price_gross, oi.quantity
                          from payments p
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id and o.channel = 'pos'
                          join order_items oi on oi.tenant_id = o.tenant_id and oi.order_id = o.id
                          join product_versions pv on pv.tenant_id = oi.tenant_id and pv.id = oi.product_version_id
                         where p.tenant_id = :t and p.id in (:ids)
                         order by p.id, oi.line_no
                        """)
                .setParameter("t", n.tenantId).setParameter("ids", pIds).getResultList()) {
            Object[] r = (Object[]) row;
            dong.computeIfAbsent(((Number) r[0]).longValue(), k -> new ArrayList<>())
                    .add(new PosViews.DongHang(String.valueOf(((Number) r[1]).longValue()), (String) r[2],
                            vnd(r[3]), ((Number) r[4]).intValue()));
        }

        Map<Long, PosViews.YeuCauHuyDangCho> choHuy = new HashMap<>();
        Map<Long, String> lyDoHuy = new HashMap<>();
        if (HuyPhieuThuService.coBang(em)) {
            for (Object row : em.createNativeQuery("""
                            select distinct on (r.payment_id) r.payment_id, r.id, r.status, r.reason, r.requested_by,
                                   coalesce(e.full_name, u.login), cast(extract(epoch from r.requested_at) * 1000 as bigint)
                              from payment_void_requests r
                              join users u on u.tenant_id = r.tenant_id and u.id = r.requested_by
                              left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                             where r.tenant_id = :t and r.payment_id in (:ids) and r.status in ('pending', 'approved')
                             order by r.payment_id, r.requested_at desc
                            """)
                    .setParameter("t", n.tenantId).setParameter("ids", pIds).getResultList()) {
                Object[] r = (Object[]) row;
                long p = ((Number) r[0]).longValue();
                if ("pending".equals(r[2])) {
                    choHuy.put(p, new PosViews.YeuCauHuyDangCho(String.valueOf(((Number) r[1]).longValue()),
                            (String) r[3], String.valueOf(((Number) r[4]).longValue()), (String) r[5], isoMs(r[6])));
                } else {
                    lyDoHuy.put(p, (String) r[3]);
                }
            }
        }

        for (Object[] r : phieu) {
            long id = ((Number) r[0]).longValue();
            long ca = ((Number) r[2]).longValue();
            String status = (String) r[4];
            boolean chi = "refund".equals(r[5]);
            long tien = vnd(r[6]) * (chi ? -1 : 1);
            boolean quay = "pos".equals(r[8]);
            String[] khach = quay ? tachKhach((String) r[10]) : new String[]{null, null};
            List<PosViews.DongHang> ds = dong.get(id);
            if (ds == null) {
                /* Phiếu chi (hoàn tiền có duyệt, đợt C) ghi rõ hợp đồng để người đối soát ca lần ra yêu cầu hoàn. */
                String moTa = chi ? "Phiếu chi hoàn tiền — " + (r[13] != null ? "hợp đồng " + r[13] : "đơn " + r[9])
                        : r[13] != null ? "Thu tiền hợp đồng " + r[13] : "Thu tiền đơn " + r[9];
                ds = List.of(new PosViews.DongHang("", moTa, tien, 1));
            }
            boolean daHuy = "void".equals(status) || "failed".equals(status);
            String lyDo = daHuy ? lyDoHuy.getOrDefault(id, "failed".equals(status) ? "Giao dịch thất bại." : null) : null;
            ra.computeIfAbsent(ca, k -> new ArrayList<>()).add(new PosViews.GiaoDich(
                    String.valueOf(id), (String) r[1], ds, tien, PHUONG_THUC_RA.getOrDefault((String) r[3], "chuyen-khoan"),
                    khach[0], khach[1], isoMs(r[7]), daHuy, lyDo, chi ? "khac" : quay ? "quay" : "hop-dong",
                    String.valueOf(((Number) r[11]).longValue()), (String) r[12], daHuy ? null : choHuy.get(id)));
        }
        return ra;
    }

    private PosViews.ChotNgay docChotNgay(Nguoi n, long branch, LocalDate d) {
        List<?> rows = em.createNativeQuery("""
                        select k.id, k.business_date, k.branch_id, b.name, cast(extract(epoch from k.closed_at) * 1000 as bigint),
                               k.closed_by, coalesce(e.full_name, u.login), k.note, k.session_count, k.cash_total,
                               k.transfer_total, k.card_total, k.expected_cash, k.counted_cash, k.is_auto,
                               cast(extract(epoch from k.reviewed_at) * 1000 as bigint), coalesce(e4.full_name, u4.login),
                               k.review_note
                          from cash_day_closings k
                          join branches b on b.tenant_id = k.tenant_id and b.id = k.branch_id
                          left join users u on u.tenant_id = k.tenant_id and u.id = k.closed_by
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                          left join users u4 on u4.tenant_id = k.tenant_id and u4.id = k.reviewed_by
                          left join employees e4 on e4.tenant_id = u4.tenant_id and e4.id = u4.employee_id
                         where k.tenant_id = :t and k.branch_id = :b and k.business_date = :d
                        """)
                .setParameter("t", n.tenantId).setParameter("b", branch).setParameter("d", d).getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = (Object[]) rows.getFirst();
        long kv = vnd(r[12]);
        long dem = vnd(r[13]);
        return new PosViews.ChotNgay(String.valueOf(((Number) r[0]).longValue()), String.valueOf(r[1]),
                String.valueOf(((Number) r[2]).longValue()), (String) r[3], isoMs(r[4]),
                r[5] == null ? null : String.valueOf(((Number) r[5]).longValue()),
                r[5] == null ? "Hệ thống" : (String) r[6], (String) r[7], ((Number) r[8]).intValue(),
                vnd(r[9]), vnd(r[10]), vnd(r[11]), kv, dem, dem - kv,
                Boolean.TRUE.equals(r[14]), r[15] == null ? null : isoMs(r[15]), (String) r[16], (String) r[17]);
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private Ca khoaCa(Nguoi n, String caId) {
        Object[] r = motDong(em.createNativeQuery("""
                        select id, branch_id, session_code, cashier_user_id, status, opening_cash, business_date
                          from cash_sessions where tenant_id = :t and id = :c for update
                        """)
                .setParameter("t", n.tenantId).setParameter("c", idBatBuoc(caId, "caId")), "Không tìm thấy ca.");
        long branch = ((Number) r[1]).longValue();
        if (!n.lamCa(branch) && !n.doiSoat(branch)) throw ProblemException.notFound("Không tìm thấy ca.");
        Object bd = r[6];
        LocalDate ngay = bd instanceof java.sql.Date sd ? sd.toLocalDate()
                : bd instanceof LocalDate ld ? ld : LocalDate.parse(String.valueOf(bd));
        return new Ca(((Number) r[0]).longValue(), branch, (String) r[2],
                r[3] == null ? null : ((Number) r[3]).longValue(),
                (String) r[4], vnd(r[5]), ngay);
    }

    /** Tiền mặt kỳ vọng trong két của một ca (đọc từ DB, không tin số client). */
    long tienMatKyVong(long tenantId, long caId, long tienDau) {
        Object tong = em.createNativeQuery("""
                        select coalesce(sum(case direction when 'refund' then -amount else amount end), 0)
                          from payments
                         where tenant_id = :t and cash_session_id = :c and method = 'cash'
                           and status in ('pending', 'confirmed')
                        """)
                .setParameter("t", tenantId).setParameter("c", caId).getSingleResult();
        return tienDau + vnd(tong);
    }

    private long soYeuCauHuyCho(long tenantId, long caId) {
        return ((Number) em.createNativeQuery("""
                        select count(*) from payment_void_requests
                         where tenant_id = :t and cash_session_id = :c and status = 'pending'
                        """)
                .setParameter("t", tenantId).setParameter("c", caId).getSingleResult()).longValue();
    }

    private Map<Long, Integer> soYeuCauHuyChoTheoCa(long tenantId, List<Long> caIds) {
        Map<Long, Integer> ra = new HashMap<>();
        if (caIds.isEmpty() || !HuyPhieuThuService.coBang(em)) return ra;
        for (Object row : em.createNativeQuery("""
                        select cash_session_id, count(*) from payment_void_requests
                         where tenant_id = :t and cash_session_id in (:ids) and status = 'pending'
                         group by cash_session_id
                        """)
                .setParameter("t", tenantId).setParameter("ids", caIds).getResultList()) {
            Object[] r = (Object[]) row;
            ra.put(((Number) r[0]).longValue(), ((Number) r[1]).intValue());
        }
        return ra;
    }

    /** V73: the day was closed by the system and nobody has reviewed it yet. */
    private boolean choDuyet(long tenantId, long branch, LocalDate d) {
        return !em.createNativeQuery("""
                        select 1 from cash_day_closings where tenant_id = :t and branch_id = :b and business_date = :d
                           and is_auto and reviewed_at is null
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", d)
                .getResultList().isEmpty();
    }

    private boolean daChot(long tenantId, long branch, LocalDate d) {
        return !em.createNativeQuery("""
                        select 1 from cash_day_closings where tenant_id = :t and branch_id = :b and business_date = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", d)
                .getResultList().isEmpty();
    }

    /**
     * Số chứng từ kế tiếp theo mẫu (PT-00001, ORD-00001), dưới khoá tư vấn cùng khoá mà
     * LeadHopDongService dùng cho cùng loại chứng từ.
     */
    private String soKeTiep(long tenantId, String mau, String bang, String cot, int batDau) {
        em.createNativeQuery("select pg_advisory_xact_lock(cast(:a as int), cast(:b as int))")
                .setParameter("a", (int) tenantId).setParameter("b", mau.hashCode()).getSingleResult();
        String tienTo = mau.substring(0, mau.indexOf('%'));
        Object max = em.createNativeQuery("select max(cast(substring(" + cot + " from " + (batDau + 1)
                        + ") as bigint)) from " + bang + " where tenant_id = :t and " + cot + " ~ :re")
                .setParameter("t", tenantId).setParameter("re", "^" + tienTo + "[0-9]+$").getSingleResult();
        long so = max == null ? 1 : ((Number) max).longValue() + 1;
        return String.format(mau, so);
    }

    private String soPhieuThu(long tenantId) {
        /* Hai đường cấp số phiếu thu đang dùng hai khoá khác nhau (HopDongCommandService: 8801,
           LeadHopDongService: hash của mẫu). Giữ cả hai để xếp hàng được với cả hai. */
        em.createNativeQuery("select pg_advisory_xact_lock(cast(:a as int), 8801)")
                .setParameter("a", (int) tenantId).getSingleResult();
        return soKeTiep(tenantId, "PT-%05d", "payments", "receipt_no", 3);
    }

    private long soMoi(String bang) {
        return ((Number) em.createNativeQuery("select nextval(pg_get_serial_sequence('public." + bang + "', 'id'))")
                .getSingleResult()).longValue();
    }

    private ZoneId zoneCua(long tenantId, long branch) {
        Object tz = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branch)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        try {
            return ZoneId.of(tz == null ? LeadFlow.MUI_GIO_MAC_DINH : tz.toString());
        } catch (Exception e) {
            return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        }
    }

    /** Lỗi trigger / ràng buộc của DB → 409 có câu dễ hiểu. */
    static RuntimeException doiLoiDb(RuntimeException e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            String m = c.getMessage();
            if (m == null) continue;
            if (m.contains("ux_cash_sessions_one_open")) return ProblemException.conflict("CLB đang có ca chưa đóng.");
            if (m.contains("đã chốt")) return ProblemException.conflict("Ngày làm việc đã chốt, không sửa được nữa.");
            if (m.contains("Còn ca chưa đóng")) return ProblemException.conflict("Còn ca chưa đóng trong ngày.");
            if (m.contains("đã đóng")) return ProblemException.conflict("Ca đã đóng.");
            if (m.contains("uq_cash_day_closings_day")) return ProblemException.conflict("Ngày này đã chốt.");
        }
        return e;
    }

    static Object[] motDong(Query q, String khongThay) {
        Object r = q.getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (r == null) throw ProblemException.notFound(khongThay);
        return (Object[]) r;
    }

    public static long idBatBuoc(String v, String field) {
        Long id = LeadFlow.parseIdOrNull(v);
        if (id == null || id <= 0) throw ProblemException.notFound("Không tìm thấy.");
        return id;
    }

    public static long idLoc(String v) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return 0L;
        Long id = LeadFlow.parseIdOrNull(s);
        return id == null || id <= 0 ? -1L : id;
    }

    private static long tien(Long v, String field, String thieu) {
        if (v == null) throw ProblemException.field(400, thieu, field, thieu);
        if (v < 0 || v > TIEN_TOI_DA) throw ProblemException.field(400, "Số tiền không hợp lệ.", field,
                "Số tiền phải từ 0 tới " + TIEN_TOI_DA + ".");
        return v;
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

    static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal b) return b.setScale(0, RoundingMode.HALF_UP).longValueExact();
        return ((Number) o).longValue();
    }

    /**
     * Mốc thời gian ra ISO-8601 KÈM offset giờ Việt Nam ({@code 2026-10-16T10:36:00.000+07:00}), không
     * phải giờ UTC: màn quầy (khungCa.ts) cắt chuỗi lấy giờ địa phương để xếp ca vào khung sáng /
     * chiều và tính ngày làm việc. Chuỗi vẫn là ISO hợp lệ nên {@code new Date(...)} đọc đúng.
     */
    public static String isoMs(Object epochMs) {
        if (epochMs == null) return null;
        return ISO_VN.format(Instant.ofEpochMilli(((Number) epochMs).longValue()));
    }

    private static final DateTimeFormatter ISO_VN = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
            .withZone(ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH));

    private static String catNgan(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    /** Thông tin khách vãng lai lưu ở orders.notes: "Khách vãng lai: Tên · SĐT". */
    static String ghiChuKhach(String ten, String sdt) {
        if (ten == null && sdt == null) return null;
        return TIEN_TO_KHACH + (ten == null ? "" : ten) + " · " + (sdt == null ? "" : sdt);
    }

    static String[] tachKhach(String notes) {
        if (notes == null || !notes.startsWith(TIEN_TO_KHACH)) return new String[]{null, null};
        String than = notes.substring(TIEN_TO_KHACH.length());
        int i = than.lastIndexOf(" · ");
        String ten = i < 0 ? than : than.substring(0, i);
        String sdt = i < 0 ? "" : than.substring(i + 3);
        return new String[]{ten.isBlank() ? null : ten.trim(), sdt.isBlank() ? null : sdt.trim()};
    }
}
