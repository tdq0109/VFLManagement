package vn.vfl.crm.service.tien;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.entity.tien.Receipt;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.ReceiptRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.pos.CaThuNganService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Biên nhận thu tiền — SRS PAY-08, QĐ1, việc 12 đợt C.
 *
 * <h2>Khi nào sinh</h2>
 * Mỗi khoản thu ({@code payments.direction = 'receipt'}) vừa sang {@code confirmed} sinh ĐÚNG MỘT biên
 * nhận, trong CÙNG transaction với lệnh xác nhận: {@link #khiKhoanThuDaXacNhan} nghe sự kiện
 * {@link KhoanThuDaXacNhan} mà bốn nơi xác nhận phát đồng bộ (xác nhận hợp đồng một nút, API thanh
 * toán cũ, thu từ Lead, bán quầy). Sinh hỏng thì lệnh xác nhận lùi theo — không có khoản thu đã xác
 * nhận mà thiếu biên nhận. Phiếu chờ xác minh / thất bại / huỷ và phiếu chi KHÔNG có biên nhận.
 *
 * <p>Khoản thu xác nhận trước V35 (chưa có biên nhận) được sinh bù ở lần đọc đầu tiên, cùng luật.
 *
 * <h2>Số</h2>
 * Khoản thu thuộc phiếu thu {@code BN-} mang luôn số phiếu đó ({@link #soTheoPhieu}). Còn lại:
 * {@code BN-<mã CLB>-<6 chữ số>} đếm riêng từng CLB của ĐƠN (giả định G1): {@code receipt_counters}
 * tăng bằng {@code INSERT … ON CONFLICT DO UPDATE … RETURNING} — câu lệnh tự khoá dòng đếm nên hai
 * thu ngân xác nhận cùng lúc ở một CLB nhận hai số liên tiếp, không trùng, không phải khoá tư vấn.
 * Có mã CLB trong số nên vẫn duy nhất trong công ty (PAY-08). Không đặt lại theo năm.
 *
 * <h2>Chụp số liệu</h2>
 * Người trả, phương thức, số tiền, tiền trước thuế / VAT chụp lúc sinh: in lại phải ra đúng con số lần
 * đầu dù sau đó khách đổi tên. Thuế lấy từ {@code payment_allocations} của chính phiếu (đã tách theo
 * thuế suất từng dòng — QĐ1 "VAT theo dòng"); phiếu không có phân bổ thì tách theo tỷ trọng các dòng
 * đơn.
 *
 * <h2>In</h2>
 * {@code RECEIPT_PRINT} tại CLB của đơn. Lần in đầu là bản chính; từ lần thứ hai ghi "BẢN SAO".
 * Mỗi lần in tăng {@code print_count} và ghi nhật ký {@code RECEIPT_PRINT}. Khoản thu đã huỷ (PAY-13)
 * không in được (409).
 */
@Service
@Slf4j
public class BienNhanService {

    /** SRS v2.2: cảnh báo Quản lý CLB khi in lại. Trường, không qua constructor: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    /** Ai được XEM biên nhận (không in): người thu / xác minh / in / xem hợp đồng / duyệt hoàn tại CLB. */
    static final Set<String> QUYEN_XEM = Set.of(MaQuyenSrs.RECEIPT_PRINT, MaQuyenSrs.PAYMENT_COLLECT,
            MaQuyenSrs.PAYMENT_CONFIRM, "CONTRACT_VIEW", "FINANCE_WRITE", MaQuyenSrs.REFUND_REQUEST,
            MaQuyenSrs.REFUND_APPROVE, MaQuyenSrs.REFUND_PAY, "SHIFT_OPEN_CLOSE", "SHIFT_RECONCILE");

    static final String KHACH_LE = "Khách lẻ";

    @PersistenceContext
    private EntityManager em;

    private final ReceiptRepository receiptRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public BienNhanService(ReceiptRepository receiptRepository, PermissionEvaluator permissionEvaluator,
                           AuditService auditService, ObjectMapper objectMapper) {
        this.receiptRepository = receiptRepository;
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    /* ════════════════════════ Sinh ════════════════════════ */

    /**
     * ĐIỂM MÓC ĐỢT C — nghe khoản thu vừa xác nhận. Đồng bộ, trong transaction của bên phát (không
     * {@code @TransactionalEventListener}): biên nhận và trạng thái {@code confirmed} cùng sống / cùng chết.
     */
    @EventListener
    public void khiKhoanThuDaXacNhan(KhoanThuDaXacNhan e) {
        if (e == null || e.tenantId() == null || e.paymentId() == null) return;
        sinhNeuChua(e.tenantId(), e.paymentId(), nguoiDangNhap());
    }

    /**
     * Sinh biên nhận cho một khoản thu nếu nó đủ điều kiện và chưa có. Trả biên nhận (cũ hoặc mới),
     * hoặc null khi khoản thu không đủ điều kiện (chưa xác nhận, phiếu chi...).
     */
    Receipt sinhNeuChua(long tenantId, long paymentId, Long issuedBy) {
        /* Bên phát vừa đổi trạng thái qua entity; đẩy xuống DB trước khi đọc lại bằng SQL. */
        em.flush();
        Receipt daCo = receiptRepository.findByTenantIdAndPaymentId(tenantId, paymentId).orElse(null);
        if (daCo != null) return daCo;

        /* Khoá dòng phiếu: hai lượt cùng sinh cho MỘT phiếu (xác nhận + đọc sinh bù song song) thì lượt
           sau chờ, rồi thấy biên nhận của lượt trước. Lượt cùng transaction với lệnh xác nhận vốn đã giữ
           khoá này nên không tự chặn mình. */
        List<?> rows = em.createNativeQuery("""
                        select p.direction, p.status, p.amount, p.method, p.order_id, p.received_by,
                               o.branch_id, o.customer_id, o.notes, b.code, c.full_name,
                               ph.so_phieu,
                               (select count(*) from payments q where q.tenant_id = p.tenant_id and q.phieu_thu_id = p.phieu_thu_id),
                               (select count(*) from payments q where q.tenant_id = p.tenant_id and q.phieu_thu_id = p.phieu_thu_id
                                   and q.id <= p.id)
                          from payments p
                          left join phieu_thu ph on ph.tenant_id = p.tenant_id and ph.id = p.phieu_thu_id
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                          join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                          left join customers c on c.tenant_id = o.tenant_id and c.id = o.customer_id
                         where p.tenant_id = :t and p.id = :p
                           for update of p
                        """)
                .setParameter("t", tenantId).setParameter("p", paymentId).getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = (Object[]) rows.getFirst();
        if (!"receipt".equals(r[0]) || !"confirmed".equals(r[1])) return null;
        daCo = receiptRepository.findByTenantIdAndPaymentId(tenantId, paymentId).orElse(null);
        if (daCo != null) return daCo;

        BigDecimal soTien = (BigDecimal) r[2];
        if (soTien == null || soTien.signum() <= 0) return null;
        long orderId = ((Number) r[4]).longValue();
        long branchId = ((Number) r[6]).longValue();
        Long customerId = r[7] == null ? null : ((Number) r[7]).longValue();
        String nguoiTra = r[10] != null ? (String) r[10] : khachVangLai((String) r[8]);

        BigDecimal[] netThue = tachThue(tenantId, paymentId, orderId, soTien);

        Number seq = (Number) em.createNativeQuery("""
                        insert into receipt_counters (tenant_id, branch_id, last_seq)
                        values (:t, :b, 1)
                        on conflict (tenant_id, branch_id)
                        do update set last_seq = receipt_counters.last_seq + 1, updated_at = now()
                        returning last_seq
                        """)
                .setParameter("t", tenantId).setParameter("b", branchId).getSingleResult();
        String so = soTheoPhieu((String) r[11], r[12], r[13]);
        if (so == null) so = String.format(TuVungDotC.MAU_SO_BIEN_NHAN, r[9], seq.longValue());

        Receipt bn = receiptRepository.save(Receipt.builder()
                .tenantId(tenantId)
                .branchId(branchId)
                .paymentId(paymentId)
                .orderId(orderId)
                .receiptNo(so)
                .seqNo(seq.longValue())
                .issuedBy(issuedBy)
                .payerCustomerId(customerId)
                .payerNameSnapshot(catNgan(nguoiTra, 200))
                .methodSnapshot((String) r[3])
                .amountSnapshot(soTien)
                .netAmountSnapshot(netThue[0])
                .taxAmountSnapshot(netThue[1])
                .collectedBy(((Number) r[5]).longValue())
                .printCount(0)
                .build());
        em.flush();

        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("soBienNhan", so);
        sau.put("phieuThuId", paymentId);
        sau.put("soTien", soTien.toPlainString());
        if (issuedBy != null) {
            auditService.log("Receipt", bn.getId(), "RECEIPT_ISSUE", null, sau, branchId);
        } else {
            auditService.logHeThong(tenantId, "Receipt", bn.getId(), "RECEIPT_ISSUE", null, sau);
        }
        return bn;
    }

    /**
     * Khoản thu nằm trong một phiếu thu số {@code BN-} (phản hồi 29/10): biên nhận mang ĐÚNG số phiếu khách
     * cầm, để "In biên nhận" và phiếu thu không ra hai số BN khác nhau. Phiếu nhiều hợp đồng: thêm
     * {@code /<thứ tự khoản>} ({@code BN-WESTBAY-0012/2}). Phiếu số cũ {@code GD-} hoặc khoản ngoài phiếu
     * (bán quầy…) → null, dùng bộ đếm biên nhận như trước.
     */
    static String soTheoPhieu(String soPhieu, Object soKhoan, Object thuTu) {
        if (soPhieu == null || !soPhieu.startsWith("BN-")) return null;
        long n = soKhoan == null ? 0 : ((Number) soKhoan).longValue();
        long i = thuTu == null ? 0 : ((Number) thuTu).longValue();
        if (n <= 1) return soPhieu;
        return soPhieu + "/" + Math.max(i, 1);
    }

    /**
     * Tiền trước thuế + thuế của phiếu, tổng đúng bằng số tiền phiếu (CHECK ck_receipts_amounts).
     * Ưu tiên phân bổ của chính phiếu; thiếu / lệch thì tách theo tỷ trọng thuế các dòng đơn.
     */
    private BigDecimal[] tachThue(long tenantId, long paymentId, long orderId, BigDecimal soTien) {
        Object[] pb = (Object[]) em.createNativeQuery("""
                        select coalesce(sum(gross_amount), 0), coalesce(sum(tax_amount), 0)
                          from payment_allocations where tenant_id = :t and payment_id = :p
                        """)
                .setParameter("t", tenantId).setParameter("p", paymentId).getSingleResult();
        BigDecimal gross = (BigDecimal) pb[0];
        BigDecimal thue;
        if (gross.compareTo(soTien) == 0) {
            thue = ((BigDecimal) pb[1]).setScale(2, RoundingMode.HALF_UP);
        } else {
            Object[] don = (Object[]) em.createNativeQuery("""
                            select coalesce(sum(gross_amount), 0), coalesce(sum(tax_amount), 0)
                              from order_items where tenant_id = :t and order_id = :o
                            """)
                    .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
            BigDecimal g = (BigDecimal) don[0];
            thue = g.signum() == 0 ? BigDecimal.ZERO.setScale(2)
                    : soTien.multiply((BigDecimal) don[1]).divide(g, 2, RoundingMode.HALF_UP);
        }
        if (thue.signum() < 0 || thue.compareTo(soTien) > 0) thue = BigDecimal.ZERO.setScale(2);
        return new BigDecimal[]{soTien.subtract(thue), thue};
    }

    /* ════════════════════════ Đọc / in ════════════════════════ */

    /** GET biên nhận của một khoản thu; khoản thu đã xác nhận mà chưa có (dữ liệu trước V35) thì sinh bù. */
    @Transactional
    public TienViews.BienNhan xem(String paymentId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Phieu ph = napPhieu(p, paymentId);
        if (QUYEN_XEM.stream().noneMatch(q -> permissionEvaluator.hasPermission(p, q, ph.branchId))) {
            throw ProblemException.notFound("Không tìm thấy khoản thu.");
        }
        Receipt bn = layHoacSinh(p, ph);
        return dung(p.getActiveTenantId(), bn, ph, false);
    }

    /** In (hoặc in lại) biên nhận: tăng số lần in, lần thứ hai trở đi là "bản sao". */
    @Transactional
    public TienViews.BienNhan in(String paymentId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Phieu ph = napPhieu(p, paymentId);
        permissionEvaluator.requirePermission(p, MaQuyenSrs.RECEIPT_PRINT, ph.branchId);
        if (ph.daHuy()) {
            throw new ProblemException(409, "Khoản thu " + ph.so + " đã huỷ — biên nhận không in được nữa.",
                    null, "PAYMENT_VOIDED");
        }
        Receipt bn = layHoacSinh(p, ph);
        /* Khoá dòng biên nhận: hai lần bấm in cùng lúc vẫn đếm đủ hai lần, lần sau là bản sao. */
        em.createNativeQuery("select id from receipts where tenant_id = :t and id = :id for update")
                .setParameter("t", p.getActiveTenantId()).setParameter("id", bn.getId()).getResultList();
        em.refresh(bn);
        int truoc = bn.getPrintCount() == null ? 0 : bn.getPrintCount();
        bn.setPrintCount(truoc + 1);
        bn.setLastPrintedAt(OffsetDateTime.now());
        bn.setLastPrintedBy(p.getUserId());
        receiptRepository.save(bn);
        em.flush();
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("soBienNhan", bn.getReceiptNo());
        sau.put("lanIn", truoc + 1);
        sau.put("banSao", truoc > 0);
        auditService.log("Receipt", bn.getId(), "RECEIPT_PRINT", Map.of("lanIn", truoc), sau, ph.branchId);
        /* SRS v2.2 (sau demo): in lại biên nhận → cảnh báo Quản lý CLB. */
        if (truoc > 0 && thongBaoGhi != null) {
            thongBaoGhi.baoQuanLyClb(p.getActiveTenantId(), ph.branchId, p.getUserId(), "canh_bao.in_lai_bien_nhan",
                    "receipt", bn.getId(), "In lại biên nhận " + bn.getReceiptNo() + " (lần " + (truoc + 1) + ")",
                    "Bản in lại ghi BẢN SAO.");
        }
        return dung(p.getActiveTenantId(), bn, ph, truoc > 0);
    }

    /**
     * Dữ liệu cho bản PDF: KHÔNG tăng số lần in (bấm "In" mới đếm). Bản PDF ghi "BẢN SAO" khi biên
     * nhận đã được in quá một lần — tức bản đang tải về là bản in lại.
     */
    @Transactional
    public TienViews.BienNhan choPdf(String paymentId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Phieu ph = napPhieu(p, paymentId);
        permissionEvaluator.requirePermission(p, MaQuyenSrs.RECEIPT_PRINT, ph.branchId);
        if (ph.daHuy()) {
            throw new ProblemException(409, "Khoản thu " + ph.so + " đã huỷ — biên nhận không in được nữa.",
                    null, "PAYMENT_VOIDED");
        }
        Receipt bn = layHoacSinh(p, ph);
        int lan = bn.getPrintCount() == null ? 0 : bn.getPrintCount();
        return dung(p.getActiveTenantId(), bn, ph, lan > 1);
    }

    private Receipt layHoacSinh(TenantUserPrincipal p, Phieu ph) {
        Receipt bn = receiptRepository.findByTenantIdAndPaymentId(p.getActiveTenantId(), ph.id).orElse(null);
        if (bn != null) return bn;
        if (!"receipt".equals(ph.direction)) {
            throw new ProblemException(409, "Phiếu chi không có biên nhận thu tiền.", null, "NOT_A_RECEIPT");
        }
        if (!"confirmed".equals(ph.status)) {
            throw new ProblemException(409, ph.daHuy()
                    ? "Khoản thu " + ph.so + " đã huỷ — không có biên nhận."
                    : "Khoản thu " + ph.so + " chưa được xác nhận — chưa có biên nhận (PAY-08).",
                    null, "PAYMENT_NOT_CONFIRMED");
        }
        bn = sinhNeuChua(p.getActiveTenantId(), ph.id, p.getUserId());
        if (bn == null) throw new ProblemException(409, "Không sinh được biên nhận.", null, "RECEIPT_GENERATION_FAILED");
        return bn;
    }

    record Phieu(long id, String so, String direction, String status, long branchId) {
        boolean daHuy() {
            return "void".equals(status) || "failed".equals(status);
        }
    }

    private Phieu napPhieu(TenantUserPrincipal p, String paymentId) {
        Long id = LeadFlow.parseIdOrNull(paymentId);
        if (id == null || id <= 0) throw ProblemException.notFound("Không tìm thấy khoản thu.");
        List<?> rows = em.createNativeQuery("""
                        select p.id, p.receipt_no, p.direction, p.status, o.branch_id
                          from payments p join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                         where p.tenant_id = :t and p.id = :p
                        """)
                .setParameter("t", p.getActiveTenantId()).setParameter("p", id).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy khoản thu.");
        Object[] r = (Object[]) rows.getFirst();
        return new Phieu(((Number) r[0]).longValue(), (String) r[1], (String) r[2], (String) r[3],
                ((Number) r[4]).longValue());
    }

    private TienViews.BienNhan dung(long tenantId, Receipt bn, Phieu ph, boolean banSao) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select p.receipt_no, p.external_reference, cast(extract(epoch from p.paid_at) * 1000 as bigint),
                               o.order_no, k.id, k.contract_no,
                               b.code, b.name, b.address, b.phone,
                               coalesce(eu.full_name, u.login),
                               coalesce(ei.full_name, ui.login),
                               t.name, cast(t.settings as text)
                          from payments p
                          join orders o on o.tenant_id = p.tenant_id and o.id = p.order_id
                          join branches b on b.tenant_id = o.tenant_id and b.id = o.branch_id
                          join tenants t on t.id = p.tenant_id
                          left join contracts k on k.tenant_id = o.tenant_id and k.order_id = o.id
                          join users u on u.tenant_id = p.tenant_id and u.id = :thu
                          left join employees eu on eu.tenant_id = u.tenant_id and eu.id = u.employee_id
                          left join users ui on ui.tenant_id = p.tenant_id and ui.id = :inLanCuoi
                          left join employees ei on ei.tenant_id = ui.tenant_id and ei.id = ui.employee_id
                         where p.tenant_id = :t and p.id = :p
                        """)
                .setParameter("t", tenantId).setParameter("p", bn.getPaymentId())
                .setParameter("thu", bn.getCollectedBy())
                .setParameter("inLanCuoi", bn.getLastPrintedBy() == null ? -1L : bn.getLastPrintedBy())
                .getSingleResult();

        List<TienViews.MucThue> thue = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select oi.tax_rate, sum(a.net_amount), sum(a.tax_amount)
                          from payment_allocations a
                          join order_items oi on oi.tenant_id = a.tenant_id and oi.id = a.order_item_id
                         where a.tenant_id = :t and a.payment_id = :p
                         group by oi.tax_rate order by oi.tax_rate
                        """)
                .setParameter("t", tenantId).setParameter("p", bn.getPaymentId()).getResultList()) {
            Object[] x = (Object[]) row;
            thue.add(new TienViews.MucThue(x[0] == null ? 0 : ((BigDecimal) x[0]).doubleValue(), vnd(x[1]), vnd(x[2])));
        }
        long tong = vnd(bn.getAmountSnapshot());
        long truocThue = vnd(bn.getNetAmountSnapshot());
        long tienThue = vnd(bn.getTaxAmountSnapshot());
        /* Bảng theo mức chỉ hiện khi khớp đúng số đã chụp; lệch (phiếu không phân bổ) thì một dòng tổng. */
        long cong = thue.stream().mapToLong(m -> m.tienTruocThue() + m.tienThue()).sum();
        if (thue.isEmpty() || cong != tong) {
            thue = List.of(new TienViews.MucThue(truocThue == 0 ? 0
                    : BigDecimal.valueOf(tienThue).divide(BigDecimal.valueOf(truocThue), 2, RoundingMode.HALF_UP)
                    .doubleValue(), truocThue, tienThue));
        }

        List<String> noiDung = new ArrayList<>();
        for (Object o : em.createNativeQuery("""
                        select description_snapshot || case when quantity > 1 then ' ×' || quantity else '' end
                          from order_items where tenant_id = :t and order_id = :o order by line_no
                        """)
                .setParameter("t", tenantId).setParameter("o", bn.getOrderId()).getResultList()) {
            if (o != null) noiDung.add((String) o);
        }

        JsonNode party = docParty((String) r[13]);
        String tenTenant = (String) r[12];
        TienViews.CongTy congTy = new TienViews.CongTy(
                chuoi(party, "brandName", tenTenant), chuoi(party, "legalName", tenTenant),
                chuoi(party, "taxCode", null), chuoi(party, "address", null), chuoi(party, "phone", null));

        ThanhPhan tp = thanhPhan(tenantId, bn.getPaymentId(), bn.getOrderId(), bn.getPayerCustomerId(), tong);

        return new TienViews.BienNhan(
                String.valueOf(bn.getId()), bn.getReceiptNo(), String.valueOf(bn.getPaymentId()), (String) r[0],
                String.valueOf(bn.getOrderId()), (String) r[3],
                r[4] == null ? null : String.valueOf(((Number) r[4]).longValue()), (String) r[5],
                new TienViews.Clb(String.valueOf(bn.getBranchId()), (String) r[6], (String) r[7], (String) r[8],
                        (String) r[9]),
                congTy,
                bn.getPayerCustomerId() == null ? null : String.valueOf(bn.getPayerCustomerId()),
                bn.getPayerNameSnapshot() == null ? KHACH_LE : bn.getPayerNameSnapshot(),
                tong, truocThue, tienThue, thue, noiDung,
                PHUONG_THUC_RA.getOrDefault(bn.getMethodSnapshot(), "khac"), (String) r[1],
                String.valueOf(bn.getCollectedBy()), (String) r[10],
                CaThuNganService.isoMs(r[2]), iso(bn.getIssuedAt()),
                bn.getPrintCount() == null ? 0 : bn.getPrintCount(), banSao,
                iso(bn.getLastPrintedAt()), (String) r[11], ph.daHuy(),
                tp.sdt(), tp.nhanVien(), tp.loaiThanhToan(), tp.phiHoiVien(), tp.phiPt(), tp.phiKhac());
    }

    /** 03/11 — các ô của mẫu biên nhận The A. */
    record ThanhPhan(String sdt, String nhanVien, String loaiThanhToan, long phiHoiVien, long phiPt, long phiKhac) {
    }

    /**
     * Số điện thoại khách, nhân viên tư vấn (người bán của đơn; không có thì để null — trang in dùng người thu),
     * loại lần thu (đặt cọc / thanh toán đủ / trả phần thiếu) và tiền tách theo nhóm doanh thu (MBS / PT / khác)
     * theo phân bổ của phiếu; phiếu không phân bổ thì chia theo tỷ lệ thành tiền các dòng của đơn.
     */
    private ThanhPhan thanhPhan(long tenantId, long paymentId, long orderId, Long khachId, long tong) {
        @SuppressWarnings("unchecked")
        List<Object> sdt = em.createNativeQuery("""
                        select c.phone from orders o
                          join customers c on c.tenant_id = o.tenant_id
                               and c.id = case when :kh > 0 then :kh else o.customer_id end
                         where o.tenant_id = :t and o.id = :o""")
                .setParameter("t", tenantId).setParameter("o", orderId)
                .setParameter("kh", khachId == null ? -1L : khachId).getResultList();
        @SuppressWarnings("unchecked")
        List<Object> nv = em.createNativeQuery("""
                        select coalesce(e.display_name, e.full_name) from sales_attributions s
                          join employees e on e.tenant_id = s.tenant_id and e.id = s.employee_id
                          join order_items i on i.tenant_id = s.tenant_id and i.id = s.order_item_id
                         where s.tenant_id = :t and i.order_id = :o and s.credit_group = 'SALE'
                         group by e.id, e.display_name, e.full_name order by min(s.id)""")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        String nhanVien = nv.isEmpty() ? null
                : String.join(" · ", nv.stream().map(String::valueOf).toList());

        Object[] tien = (Object[]) em.createNativeQuery("""
                        select (select coalesce(sum(gross_amount), 0) from order_items where tenant_id = :t and order_id = :o),
                               (select coalesce(sum(case when direction = 'refund' then -amount else amount end), 0)
                                  from payments where tenant_id = :t and order_id = :o and status = 'confirmed' and id < :p)
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).setParameter("p", paymentId).getSingleResult();
        long phaiTra = vnd(tien[0]);
        long truoc = vnd(tien[1]);
        String loai = truoc + tong >= phaiTra ? (truoc <= 0 ? "du" : "phan-thieu") : (truoc <= 0 ? "dat-coc" : "phan-thieu");

        java.util.Map<String, Long> theoNhom = new java.util.HashMap<>();
        long daPhanBo = 0;
        for (Object row : em.createNativeQuery("""
                        select pr.revenue_category, sum(a.gross_amount)
                          from payment_allocations a
                          join order_items i on i.tenant_id = a.tenant_id and i.id = a.order_item_id
                          join product_versions v on v.tenant_id = i.tenant_id and v.id = i.product_version_id
                          join products pr on pr.tenant_id = v.tenant_id and pr.id = v.product_id
                         where a.tenant_id = :t and a.payment_id = :p group by pr.revenue_category""")
                .setParameter("t", tenantId).setParameter("p", paymentId).getResultList()) {
            Object[] x = (Object[]) row;
            theoNhom.merge(String.valueOf(x[0]), vnd(x[1]), Long::sum);
            daPhanBo += vnd(x[1]);
        }
        if (daPhanBo != tong) {
            theoNhom.clear();
            List<Object[]> dong = new ArrayList<>();
            for (Object row : em.createNativeQuery("""
                            select pr.revenue_category, sum(i.gross_amount)
                              from order_items i
                              join product_versions v on v.tenant_id = i.tenant_id and v.id = i.product_version_id
                              join products pr on pr.tenant_id = v.tenant_id and pr.id = v.product_id
                             where i.tenant_id = :t and i.order_id = :o group by pr.revenue_category""")
                    .setParameter("t", tenantId).setParameter("o", orderId).getResultList()) {
                dong.add((Object[]) row);
            }
            long tongDong = dong.stream().mapToLong(x -> vnd(x[1])).sum();
            long con = tong;
            for (int k = 0; k < dong.size(); k++) {
                long phan = k == dong.size() - 1 || tongDong == 0 ? con
                        : BigDecimal.valueOf(tong).multiply(BigDecimal.valueOf(vnd(dong.get(k)[1])))
                                .divide(BigDecimal.valueOf(tongDong), 0, RoundingMode.HALF_UP).longValue();
                theoNhom.merge(String.valueOf(dong.get(k)[0]), phan, Long::sum);
                con -= phan;
            }
            if (dong.isEmpty()) theoNhom.put("OTHER", tong);
        }
        long mbs = theoNhom.getOrDefault("MBS", 0L);
        long pt = theoNhom.getOrDefault("PT", 0L);
        return new ThanhPhan(sdt.isEmpty() || sdt.get(0) == null ? null : String.valueOf(sdt.get(0)), nhanVien, loai,
                mbs, pt, tong - mbs - pt);
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    static final Map<String, String> PHUONG_THUC_RA = Map.of(
            "cash", "tien-mat", "bank_transfer", "chuyen-khoan", "card", "the", "other", "khac");

    private Long nguoiDangNhap() {
        try {
            return TenantContext.getCurrentUserId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Đơn quầy không gắn khách: tên khách vãng lai ghi ở orders.notes ("Khách vãng lai: Tên · SĐT"). */
    static String khachVangLai(String notes) {
        String tienTo = "Khách vãng lai: ";
        if (notes == null || !notes.startsWith(tienTo)) return KHACH_LE;
        String than = notes.substring(tienTo.length());
        int i = than.lastIndexOf(" · ");
        String ten = (i < 0 ? than : than.substring(0, i)).trim();
        return ten.isEmpty() ? KHACH_LE : ten;
    }

    private JsonNode docParty(String settings) {
        if (settings == null || settings.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(settings).path("contract").path("party");
        } catch (Exception e) {
            log.warn("settings của tenant không đọc được — biên nhận in tên tenant");
            return objectMapper.createObjectNode();
        }
    }

    private static String chuoi(JsonNode n, String khoa, String macDinh) {
        JsonNode v = n == null ? null : n.get(khoa);
        if (v == null || v.isNull() || v.asText().isBlank()) return macDinh;
        return v.asText().trim();
    }

    static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal b) return b.setScale(0, RoundingMode.HALF_UP).longValueExact();
        return ((Number) o).longValue();
    }

    static String iso(OffsetDateTime t) {
        return t == null ? null : CaThuNganService.isoMs(t.toInstant().toEpochMilli());
    }

    private static String catNgan(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
