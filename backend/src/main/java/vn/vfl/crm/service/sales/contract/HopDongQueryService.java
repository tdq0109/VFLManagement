package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.ContractDocument;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Đọc hợp đồng: danh sách và chi tiết.
 *
 * <h2>Phạm vi lấy từ grant, không từ tên vai trò</h2>
 *
 * Hợp đồng nằm ở CLB bán. Người chỉ có quyền tại CLB A không được thấy hợp đồng của CLB B —
 * kể cả trong danh sách, vì một dòng danh sách đã lộ tên khách và số tiền.
 *
 * <h2>Tiền hiển thị theo quyền</h2>
 *
 * Không có {@code MEMBER_FINANCE_READ} / {@code FINANCE_WRITE} thì phần phiếu thu và nguồn
 * giảm bị bỏ khỏi phản hồi — <strong>không gửi rồi để frontend ẩn bằng CSS</strong>. Dữ liệu
 * đã rời khỏi server là dữ liệu đã lộ.
 */
@Service
@RequiredArgsConstructor
public class HopDongQueryService {

    /**
     * Ai được nhìn thấy hợp đồng.
     *
     * <p>Mã chính là {@code CONTRACT_VIEW} (V14); {@code ORDER_CREATE} và {@code SALES_WRITE}
     * là hai mã CŨ được chấp nhận trong giai đoạn chuyển đổi, vì V14 không cấp mã mới cho ai
     * và đòi mã mới ngay sẽ tắt màn Hợp đồng cho tất cả mọi người. Xem {@link QuyenHopDong}.
     */
    private static final Set<String> QUYEN_DOC = Set.copyOf(QuyenHopDong.XEM);
    /** Ai được nhìn thấy tiền trên hợp đồng. */
    private static final Set<String> QUYEN_TIEN =
            Set.of("FINANCE_WRITE", "MEMBER_FINANCE_READ", "PAYMENT_COLLECT", "PAYMENT_CONFIRM");

    private static final Map<String, String> PHUONG_THUC_RA = Map.of(
            "cash", "tien-mat",
            "bank_transfer", "chuyen-khoan",
            "card", "the");

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemParticipantRepository orderItemParticipantRepository;
    private final PaymentRepository paymentRepository;
    private final ContractDiscountRepository discountRepository;
    private final MemberRepository memberRepository;
    private final vn.vfl.crm.repository.MembershipRepository membershipRepository;
    private final ContractDocumentRepository documentRepository;
    private final PermissionEvaluator permissionEvaluator;
    /** ĐIỂM MÓC ĐỢT C — ORD-01 (c_donhang): tình trạng duyệt giảm tay cho nhãn / chặn nút Chốt bán. */
    private final vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;
    /** 30/10: sale bán của hợp đồng (tối đa 2). */
    private final SaleBanHopDong saleBan;
    private final TraGopHopDong traGop;
    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    /**
     * Bộ lọc thêm của màn Hợp đồng (04/11/2026). Mọi trường tuỳ chọn.
     *
     * @param theo      mốc thời gian: {@code lap} (mặc định) | {@code ban} | {@code ky} | {@code kich-hoat}
     * @param tuNgay    yyyy-MM-dd, tính cả ngày đó
     * @param tuGio     HH:mm — khung giờ trong MỖI ngày của khoảng; từ &gt; đến = qua nửa đêm
     * @param loaiGoi   {@code hoi-vien} | {@code pt}
     * @param saleId    nhân viên tư vấn (sales_attributions)
     * @param thanhToan {@code chua-thu} | {@code con-no} | {@code da-du}
     */
    public record BoLoc(String theo, String tuNgay, String denNgay, String tuGio, String denGio,
                        String loaiGoi, String saleId, String thanhToan) {
        public static final BoLoc TRONG = new BoLoc(null, null, null, null, null, null, null, null);
    }

    private static final Set<String> MOC_THOI_GIAN = Set.of("lap", "ban", "ky", "kich-hoat");
    private static final java.util.Map<String, String> LOAI_GOI = java.util.Map.of("hoi-vien", "membership", "pt", "pt_package");
    private static final Set<String> THANH_TOAN = Set.of("chua-thu", "con-no", "da-du");

    @Transactional(readOnly = true)
    public HopDongViews.Paged<HopDongViews.HopDong> list(int page, int pageSize, String search,
                                                         String trangThai, String locationId) {
        return list(page, pageSize, search, trangThai, locationId, BoLoc.TRONG);
    }

    @Transactional(readOnly = true)
    public HopDongViews.Paged<HopDongViews.HopDong> list(int page, int pageSize, String search,
                                                         String trangThai, String locationId, BoLoc boLoc) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        PhamVi phamVi = phamVi(principal);
        BoLoc loc = boLoc != null ? boLoc : BoLoc.TRONG;

        String theo = rongThanhNull(loc.theo());
        if (theo != null && !MOC_THOI_GIAN.contains(theo)) throw loiTruong("theo", "Giá trị hợp lệ: lap, ban, ky, kich-hoat");
        java.time.LocalDate tuNgay = ngay("tuNgay", loc.tuNgay());
        java.time.LocalDate denNgay = ngay("denNgay", loc.denNgay());
        if (tuNgay != null && denNgay != null && denNgay.isBefore(tuNgay)) throw loiTruong("denNgay", "Ngày đến phải sau hoặc bằng ngày từ");
        Integer tuPhut = phut("tuGio", loc.tuGio());
        Integer denPhut = phut("denGio", loc.denGio());
        boolean locThoiGian = tuNgay != null || denNgay != null || tuPhut != null || denPhut != null;
        String loaiGoiFe = rongThanhNull(loc.loaiGoi());
        String loaiGoi = loaiGoiFe == null ? "" : LOAI_GOI.get(loaiGoiFe);
        if (loaiGoi == null) throw loiTruong("loaiGoi", "Giá trị hợp lệ: hoi-vien, pt");
        String thanhToan = rongThanhNull(loc.thanhToan());
        if (thanhToan != null && !THANH_TOAN.contains(thanhToan)) throw loiTruong("thanhToan", "Giá trị hợp lệ: chua-thu, con-no, da-du");
        long saleId = so("saleId", loc.saleId());
        String workflow = TrangThaiHopDong.workflowChoBoLoc(trangThai);
        String tim = search == null || search.isBlank() ? "" : search.trim();

        Page<Contract> trang = contractRepository.timKiem(
                tenantId,
                phamVi.tenantWide(),
                phamVi.branchIdsOrSentinel(),
                workflow == null ? "" : workflow,
                locationId == null || locationId.isBlank() ? 0L : Long.parseLong(locationId.trim()),
                tim,
                "%" + tim.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%",
                theo == null ? "lap" : theo,
                locThoiGian,
                (tuNgay == null ? java.time.LocalDate.of(1900, 1, 1) : tuNgay).toString(),
                (denNgay == null ? java.time.LocalDate.of(9999, 12, 31) : denNgay).toString(),
                tuPhut == null ? 0 : tuPhut,
                denPhut == null ? 1439 : denPhut,
                loaiGoi,
                saleId,
                thanhToan == null ? "" : thanhToan,
                PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(pageSize, 1), 100)));

        List<HopDongViews.HopDong> items = trang.getContent().stream()
                .map(c -> dung(c, principal))
                .toList();
        return new HopDongViews.Paged<>(items, page, pageSize,
                trang.getTotalElements(), trang.getTotalPages());
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /**
     * Lead chưa đóng của khách — màn Hợp đồng cảnh báo trước khi lưu (xem {@link HopDongViews.LeadDangMo}).
     * Null khi khách không có lead nào đang mở. Quyền như lập hợp đồng tại CLB đang chọn.
     */
    @Transactional(readOnly = true)
    public HopDongViews.LeadDangMo leadDangMo(Long customerId, Long branchId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.TAO, branchId);
        vn.vfl.crm.entity.customer.Lead l = timLeadDangMo(principal.getActiveTenantId(), customerId, branchId);
        if (l == null) return null;
        var sale = l.getAssignedSale();
        return new HopDongViews.LeadDangMo(
                String.valueOf(l.getId()),
                l.getStage(),
                l.getBranch() == null ? null : l.getBranch().getName(),
                sale == null ? null : sale.getDisplayName() != null ? sale.getDisplayName() : sale.getFullName());
    }

    /** 15/12/2026: seller pre-filled on "Bán thêm gói" — the customer's take-care Sale, else latest seller. */
    @Transactional(readOnly = true)
    public SaleBanHopDong.SuggestedSeller suggestedSeller(Long customerId, Long branchId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.TAO, branchId);
        return saleBan.suggest(principal.getActiveTenantId(), customerId);
    }

    /**
     * Lead chưa đóng (không phải won / lost) của khách, ưu tiên lead ở CLB bán rồi tới lead mới
     * nhất. Màn Hợp đồng gắn đơn vào lead này khi lưu mà không chỉ định lead
     * ({@link HopDongCommandService#tao}).
     */
    vn.vfl.crm.entity.customer.Lead timLeadDangMo(Long tenantId, Long customerId, Long branchId) {
        if (customerId == null) return null;
        return em.createQuery("select l from Lead l left join fetch l.branch left join fetch l.assignedSale "
                        + "where l.tenant.id = :t and l.customer.id = :c and l.stage not in ('won', 'lost') "
                        + "order by case when l.branch.id = :b then 0 else 1 end, l.id desc",
                        vn.vfl.crm.entity.customer.Lead.class)
                .setParameter("t", tenantId)
                .setParameter("c", customerId)
                .setParameter("b", branchId == null ? -1L : branchId)
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public HopDongViews.HopDong detail(Long id) {
        return dung(napDeDoc(id), TenantContext.getCurrentPrincipal());
    }

    /**
     * Hợp đồng mà người đang gọi được xem — cùng luật với {@link #detail}. Dùng chung cho mọi
     * đường đọc khác của hợp đồng (tải PDF, xem trước) để không nơi nào tự viết lại phép kiểm.
     *
     * @throws ResourceNotFoundException khi không tồn tại HOẶC ngoài phạm vi xem
     */
    @Transactional(readOnly = true)
    public Contract napDeDoc(Long id) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Contract c = contractRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Contract", id));

        Long branchId = c.getOrder() == null || c.getOrder().getBranch() == null
                ? null : c.getOrder().getBranch().getId();
        boolean duocDoc = QUYEN_DOC.stream()
                .anyMatch(q -> permissionEvaluator.hasPermission(principal, q, branchId));
        if (!duocDoc) {
            /* 404 chứ không 403: trả 403 cho một ID ngoài phạm vi là xác nhận rằng hợp đồng
               đó tồn tại. Người không được xem thì không nên biết cả điều đó. */
            throw new ResourceNotFoundException("Contract", id);
        }
        return c;
    }

    // ════════════════════════════════════════════════════════════════════
    // Dựng DTO
    // ════════════════════════════════════════════════════════════════════

    private HopDongViews.HopDong dung(Contract c, TenantUserPrincipal principal) {
        Order o = c.getOrder();
        Long branchId = o != null && o.getBranch() != null ? o.getBranch().getId() : null;
        boolean thayTien = QUYEN_TIEN.stream()
                .anyMatch(q -> permissionEvaluator.hasPermission(principal, q, branchId));

        List<OrderItem> items = o == null ? List.of() : orderItemRepository.findByOrderId(o.getId());
        List<Payment> payments = o == null ? List.of() : paymentRepository.findByOrderId(o.getId());
        boolean coPhieuChoXacMinh = payments.stream()
                .anyMatch(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()));

        /* Nạp MỘT lần rồi dùng cho danh sách link sang gói lẫn ngày bắt đầu dự kiến. "Chờ kích
           hoạt" nay là trạng thái LƯU (V35) — không còn suy từ gói ở đây. */
        java.util.Map<Long, List<vn.vfl.crm.entity.membership.Membership>> goiTheoDong = new java.util.HashMap<>();
        for (OrderItem i : items) goiTheoDong.put(i.getId(), membershipRepository.findByOrderItemId(i.getId()));
        List<vn.vfl.crm.entity.membership.Membership> goi = items.stream()
                .flatMap(i -> goiTheoDong.get(i.getId()).stream())
                .toList();
        List<HopDongViews.GoiDaCap> goiDaCap = goi.stream()
                .map(m -> new HopDongViews.GoiDaCap(
                        String.valueOf(m.getId()), m.getMembershipNo(), m.getStatus(),
                        m.getActivationBlockCode(), m.getActivationBlockDetail()))
                .toList();

        Customer khach = o == null ? null : o.getCustomer();
        String hoiVienId = khach == null ? null
                : memberRepository.findByTenantIdAndCustomerId(c.getTenant().getId(), khach.getId())
                        .map(m -> String.valueOf(m.getId())).orElse(null);

        /* Đợt C: KM và giảm tay CỘNG DỒN — đơn có nhiều dòng (mỗi chương trình một dòng program — 31/10 —
           và một dòng manual). Bản Optional cũ
           ném lỗi khi có hai dòng, nên đọc danh sách. Quy ước khớp form sửa báo giá (c_donhang):
           khuyenMai / promotionId từ dòng program; manualAmount / manualReason từ dòng manual (kể
           cả khi có KM); discountSource = program nếu có, rồi manual, rồi none. */
        List<ContractDiscount> dsGiam = !thayTien || o == null ? List.of()
                : discountRepository.findAllByTenantIdAndOrderIdOrderByIdAsc(c.getTenant().getId(), o.getId());
        ContractDiscount giamKm = dsGiam.stream().filter(d -> "program".equals(d.getSource()))
                .findFirst().orElse(null);
        ContractDiscount giamTay = dsGiam.stream().filter(d -> "manual".equals(d.getSource()))
                .findFirst().orElse(null);
        ContractDiscount giam = giamKm != null ? giamKm : giamTay;
        String wf = c.getWorkflowStatus();
        boolean duocHuy = QuyenHopDong.co(permissionEvaluator, principal,
                QuyenHopDong.huyTheoTrangThai(wf), branchId);

        return new HopDongViews.HopDong(
                String.valueOf(c.getId()),
                c.getContractNo(),
                c.getContractType(),
                hoiVienId,
                khach == null ? null : String.valueOf(khach.getId()),
                khach == null ? null : khach.getFullName(),
                khach == null ? null : khach.getPhone(),
                branchId == null ? null : String.valueOf(branchId),
                o != null && o.getBranch() != null ? o.getBranch().getName() : null,
                c.getCreatedBy() == null ? null : String.valueOf(c.getCreatedBy()),
                null,
                items.stream().map(i -> dong(i, goiTheoDong.get(i.getId()))).toList(),
                giamKm == null ? null : khuyenMai(giamKm),
                giam == null ? (thayTien ? "none" : null) : giam.getSource(),
                giamKm == null || giamKm.getPromotion() == null ? null
                        : String.valueOf(giamKm.getPromotion().getId()),
                giamTay == null || giamTay.getSourceDiscount() == null ? null
                        : giamTay.getSourceDiscount().toPlainString(),
                giamTay == null ? null : giamTay.getManualReason(),
                giam == null ? null : giam.getPricingFingerprint(),
                // Không có quyền tiền: danh sách phiếu thu là RỖNG, không phải bị ẩn ở client.
                thayTien ? payments.stream().map(this::thanhToan).toList() : List.of(),
                TrangThaiHopDong.choFrontend(wf, coPhieuChoXacMinh),
                iso(c.getCreatedAt()),
                iso(hieuLucTu(c, goi)),
                iso(hieuLucDen(c, goi)),
                iso(c.getIssuedAt()),
                iso(c.getSignedAt()),
                chuKy(c),
                null,
                null,
                null,
                List.of(),
                TrangThaiHopDong.hanhDongChoPhep(wf, duocHuy, conNo(items, payments)),
                goiDaCap,
                taiLieu(c),
                o == null ? null : duyetGiamTayFe(c.getTenant().getId(), o.getId()),
                ContractWorkflow.AWAITING_ACTIVATION.equals(wf) ? iso(ngayBatDauDuKien(goi)) : null,
                dsGiam.stream().map(HopDongQueryService::nguonGiam).toList(),
                thayTien ? dsGiam.stream()
                        .map(d -> d.getSourceDiscount() == null ? BigDecimal.ZERO : d.getSourceDiscount())
                        .map(HopDongQueryService::vnd).reduce(0L, Long::sum) : null,
                iso(c.getTerminatedAt()),
                c.getTerminationReason(),
                o == null ? List.of() : saleBan.doc(c.getTenant().getId(), o.getId()),
                dsGiam.stream().filter(d -> "program".equals(d.getSource())).map(this::khuyenMai).toList(),
                dsGiam.stream().filter(d -> "program".equals(d.getSource()) && d.getPromotion() != null)
                        .map(d -> String.valueOf(d.getPromotion().getId())).toList(),
                !thayTien || o == null ? null
                        : TraGopHopDong.vnd(traGop.nguongPhatHanh(c.getTenant().getId(), o.getId())),
                !thayTien || o == null ? List.of() : lichTraGop(c, o, payments),
                khach == null ? List.of() : hoSoKhach.thieuThongTinHopDong(khach));
    }

    /** Tổng hợp đồng còn lớn hơn tiền đã thu + đang chờ xác minh (03/11 — thu tiếp sau phát hành). */
    private static boolean conNo(List<OrderItem> items, List<Payment> payments) {
        BigDecimal tong = items.stream().map(OrderItem::getGrossAmount).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal thu = BigDecimal.ZERO;
        for (Payment p : payments) {
            if (p.getAmount() == null) continue;
            boolean tinh = "confirmed".equals(p.getStatus()) || "pending".equals(p.getStatus());
            if (!tinh) continue;
            if ("receipt".equals(p.getDirection())) thu = thu.add(p.getAmount());
            else if ("refund".equals(p.getDirection()) && "confirmed".equals(p.getStatus())) thu = thu.subtract(p.getAmount());
        }
        return tong.subtract(thu).compareTo(BigDecimal.ONE) >= 0;
    }

    /** 03/11 — lịch kỳ góp kèm tình trạng (tiền thu thuần trả dần từ kỳ 1), theo giờ CLB bán. */
    private List<HopDongViews.KyTraGop> lichTraGop(Contract c, Order o, List<Payment> payments) {
        java.time.ZoneId tz = muiGioCua(o);
        var lich = traGop.lich(c.getTenant().getId(), o.getId(), tz);
        if (lich.isEmpty()) return List.of();
        BigDecimal daThu = BigDecimal.ZERO;
        for (Payment p : payments) {
            if (!"confirmed".equals(p.getStatus()) || p.getAmount() == null) continue;
            if ("receipt".equals(p.getDirection())) daThu = daThu.add(p.getAmount());
            else if ("refund".equals(p.getDirection())) daThu = daThu.subtract(p.getAmount());
        }
        return TraGopHopDong.tinhTrang(lich, daThu, java.time.LocalDate.now(tz));
    }

    static java.time.ZoneId muiGioCua(Order o) {
        String tz = o != null && o.getBranch() != null ? o.getBranch().getTimezone() : null;
        try {
            return java.time.ZoneId.of(tz == null || tz.isBlank() ? "Asia/Ho_Chi_Minh" : tz);
        } catch (RuntimeException e) {
            return java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    /**
     * Hiệu lực của hợp đồng SINH RA lúc hoàn tất: trước đó không có ngày nào để hiện.
     *
     * <p>Từ = ngày bắt đầu sớm nhất của các gói đã quyết định — cũng là lúc hoàn tất, vì gói
     * kích hoạt cùng lúc hợp đồng đóng; gói hẹn ngày (P02 REQUESTED_DATE) thì là ngày hẹn. Không
     * gói nào có ngày thì lấy chính mốc hoàn tất.
     */
    private static OffsetDateTime hieuLucTu(Contract c,
                                            List<vn.vfl.crm.entity.membership.Membership> goi) {
        if (!daKichHoat(c)) return null;
        return goi.stream()
                .map(vn.vfl.crm.entity.membership.Membership::getValidFrom)
                .filter(java.util.Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(c.getCompletedAt());
    }

    /** Đến = ngày hết hạn muộn nhất của các gói; chỉ khi đã hoàn tất. */
    private static OffsetDateTime hieuLucDen(Contract c,
                                             List<vn.vfl.crm.entity.membership.Membership> goi) {
        if (!daKichHoat(c)) return null;
        return goi.stream()
                .map(vn.vfl.crm.entity.membership.Membership::getValidUntil)
                .filter(java.util.Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(null);
    }

    /** Đã kích hoạt — kể cả hợp đồng đã chấm dứt SAU khi kích hoạt (giữ completed_at). */
    private static boolean daKichHoat(Contract c) {
        return ContractWorkflow.COMPLETED.equals(c.getWorkflowStatus())
                || (ContractWorkflow.TERMINATED.equals(c.getWorkflowStatus()) && c.getCompletedAt() != null);
    }

    /**
     * Ngày bắt đầu dự kiến (6.12) = sớm nhất trong các gói chưa sống: ngày hiệu lực đã hẹn trên gói
     * ({@code scheduled}), hoặc ngày hẹn trên dòng đơn khi gói còn {@code pending} (vướng điều kiện).
     */
    private static OffsetDateTime ngayBatDauDuKien(List<vn.vfl.crm.entity.membership.Membership> goi) {
        return goi.stream()
                .filter(m -> "pending".equals(m.getStatus()) || "scheduled".equals(m.getStatus()))
                .map(m -> m.getValidFrom() != null ? m.getValidFrom()
                        : m.getScheduledActivationAt() != null ? m.getScheduledActivationAt()
                        : m.getOrderItem() == null ? null : m.getOrderItem().getRequestedStartAt())
                .filter(java.util.Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(null);
    }

    /** Từ vựng FE của tình trạng duyệt giảm tay: KHONG_CAN → {@code khong-can}… */
    private String duyetGiamTayFe(Long tenantId, Long orderId) {
        var tt = duyetGiamTay.tinhTrang(tenantId, orderId);
        return tt == null ? "khong-can" : tt.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static HopDongViews.NguonGiam nguonGiam(ContractDiscount d) {
        boolean km = "program".equals(d.getSource());
        return new HopDongViews.NguonGiam(
                d.getSource(),
                vnd(d.getSourceDiscount()),
                km ? d.getPromotionCodeSnapshot() : null,
                km ? d.getPromotionNameSnapshot() : null,
                km ? null : d.getManualReason());
    }

    private HopDongViews.DongHopDong dong(OrderItem i, List<vn.vfl.crm.entity.membership.Membership> goiCuaDong) {
        long niemYet = vnd(i.getUnitPriceGross());
        long thanhTien = vnd(i.getGrossAmount());
        int sl = i.getQuantity() == null ? 1 : i.getQuantity();
        /* QĐ1 (V39): dòng mới có đơn giá chưa VAT, thuế cộng thêm — đơn giá thực = net / sl. Dòng cũ
           (price_includes_tax) có đơn giá đã gồm VAT — đơn giá thực = gross / sl, thuế không cộng. */
        boolean gomThue = Boolean.TRUE.equals(i.getPriceIncludesTax());
        long thue = gomThue ? 0 : vnd(i.getTaxAmount());
        long sauGiam = thanhTien - thue;
        return new HopDongViews.DongHopDong(
                i.getProductVersion() == null || i.getProductVersion().getProduct() == null ? null
                        : String.valueOf(i.getProductVersion().getProduct().getId()),
                i.getProductVersion() == null ? null : String.valueOf(i.getProductVersion().getId()),
                i.getDescriptionSnapshot(),
                niemYet,
                i.getProductVersion() == null || i.getProductVersion().getFloorPriceGross() == null
                        ? 0 : vnd(i.getProductVersion().getFloorPriceGross()),
                // Đơn giá thực bán = tiền sau giảm / số lượng, tức đã trừ mọi khoản giảm phân bổ
                // về dòng. Lấy unitPriceGross sẽ hiện giá niêm yết và mâu thuẫn với thành tiền.
                sl == 0 ? sauGiam : sauGiam / sl,
                sl,
                i.getProductVersion() == null || i.getProductVersion().getMaxParticipants() == null
                        ? 1 : i.getProductVersion().getMaxParticipants(),
                orderItemParticipantRepository
                        .findByTenantIdAndOrderItemIdOrderBySeatNoAsc(
                                TenantContext.getCurrentTenantId(), i.getId())
                        .stream()
                        .map(p -> new HopDongViews.NguoiThamGia(
                                String.valueOf(p.getCustomer().getId()),
                                p.getCustomer().getFullName(),
                                p.getCustomer().getPhone(),
                                p.getRelationshipLabel()))
                        .toList(),
                i.getTaxRate() == null ? 0d : i.getTaxRate().doubleValue(),
                thue,
                thanhTien,
                gomThue,
                i.getRequestedStartAt() == null ? null
                        : i.getRequestedStartAt().atZoneSameInstant(GIO_VN).toLocalDate().toString(),
                thoiHan(i, true),
                thoiHan(i, false),
                ngayVn(goiCuaDong.stream()
                        .map(vn.vfl.crm.entity.membership.Membership::getValidFrom)
                        .filter(java.util.Objects::nonNull)
                        .min(OffsetDateTime::compareTo).orElse(null)),
                ngayVn(goiCuaDong.stream()
                        .map(vn.vfl.crm.entity.membership.Membership::getValidUntil)
                        .filter(java.util.Objects::nonNull)
                        .max(OffsetDateTime::compareTo).orElse(null)),
                duongHoacNull(i.getBonusMonths()),
                duongHoacNull(i.getBonusSessions()),
                i.getGiftDescription() == null || i.getGiftDescription().isBlank() ? null : i.getGiftDescription(),
                duongHoacNull(i.getBonusDays()),
                duongHoacNull(i.getManualBonusMonths()),
                duongHoacNull(i.getManualBonusDays()),
                duongHoacNull(i.getManualBonusSessions()),
                String.valueOf(i.getId()),
                i.getStartApprovalStatus(),
                i.getStartApprovalNote(),
                goiCuaDong.stream()
                        .filter(m -> "scheduled".equals(m.getStatus())
                                || ("pending".equals(m.getStatus()) && vn.vfl.crm.service.membership.eligibility
                                        .ConditionCode.START_DATE_APPROVAL.equals(m.getActivationBlockCode())))
                        .map(m -> String.valueOf(m.getId()))
                        .findFirst().orElse(null));
    }

    private static Integer duongHoacNull(Integer n) {
        return n == null || n <= 0 ? null : n;
    }

    private static String ngayVn(OffsetDateTime t) {
        return t == null ? null : t.atZoneSameInstant(GIO_VN).toLocalDate().toString();
    }

    private static final java.time.ZoneId GIO_VN = java.time.ZoneId.of("Asia/Ho_Chi_Minh");

    /**
     * Thời hạn của gói sinh từ dòng, đúng cách {@code MembershipActivationService.computeValidUntil}
     * tính hạn: phiên bản giá + phần tặng của dòng. Cả tháng lẫn ngày đều 0 = dòng không có thời hạn
     * (bán lẻ…) → null cho cả hai, để màn lập hợp đồng không hiện ngày kết thúc cho dòng đó.
     */
    private static Integer thoiHan(OrderItem i, boolean thang) {
        /* Gói PT: số ngày đã gồm buổi tặng × 4 (HanDungGoi). */
        var th = vn.vfl.crm.service.membership.HanDungGoi.cuaDong(i);
        if (!th.coThoiHan()) return null;
        return thang ? th.thang() : th.ngay();
    }

    /** Bản PDF đã lưu — chỉ siêu dữ liệu, không kéo nội dung tệp. */
    private List<HopDongViews.TaiLieuHopDong> taiLieu(Contract c) {
        return documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(c.getTenant().getId(), c.getId())
                .stream()
                .map(d -> new HopDongViews.TaiLieuHopDong(
                        ContractDocument.SIGNED.equals(d.getKind()) ? "da-ky" : "phat-hanh",
                        d.getFileName(),
                        d.getSizeBytes() == null ? 0 : d.getSizeBytes(),
                        d.getSha256(),
                        iso(d.getCreatedAt()),
                        Boolean.TRUE.equals(d.getReprinted())))
                .toList();
    }

    private HopDongViews.KhuyenMaiApDung khuyenMai(ContractDiscount d) {
        if (!"program".equals(d.getSource())) return null;
        return new HopDongViews.KhuyenMaiApDung(
                d.getPromotion() == null ? null : String.valueOf(d.getPromotion().getId()),
                d.getPromotionCodeSnapshot(),
                d.getPromotionNameSnapshot(),
                "percent".equals(d.getPromotionKindSnapshot()) ? "phan-tram"
                        : "gift".equals(d.getPromotionKindSnapshot()) ? "tang-kem" : "so-tien",
                d.getPromotionValueSnapshot() == null ? 0 : d.getPromotionValueSnapshot().doubleValue());
    }

    private HopDongViews.ThanhToanHopDong thanhToan(Payment p) {
        return new HopDongViews.ThanhToanHopDong(
                String.valueOf(p.getId()),
                vnd(p.getAmount()),
                PHUONG_THUC_RA.getOrDefault(p.getMethod(), p.getMethod()),
                iso(p.getPaidAt()),
                p.getReceivedBy() == null ? null : String.valueOf(p.getReceivedBy().getId()),
                null,
                p.getNotes(),
                // 'void' là cờ trên phiếu, không phải xoá dòng: sổ tiền là append-only.
                "void".equals(p.getStatus()),
                null,
                // Chỉ 'confirmed' mới là tiền đã về. 'pending' là phiếu đã ghi, chưa ai xác minh.
                "confirmed".equals(p.getStatus()));
    }

    private HopDongViews.ChuKyHopDong chuKy(Contract c) {
        if (c.getSignedAt() == null || c.getSignatureRef() == null) return null;
        return new HopDongViews.ChuKyHopDong(c.getSignatureRef(), iso(c.getSignedAt()), null);
    }

    // ════════════════════════════════════════════════════════════════════
    // Phạm vi và tiện ích
    // ════════════════════════════════════════════════════════════════════

    private static String rongThanhNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static vn.vfl.crm.exception.FieldValidationException loiTruong(String truong, String thongBao) {
        return new vn.vfl.crm.exception.FieldValidationException(truong, thongBao);
    }

    private static java.time.LocalDate ngay(String truong, String v) {
        String s = rongThanhNull(v);
        if (s == null) return null;
        try {
            return java.time.LocalDate.parse(s);
        } catch (java.time.format.DateTimeParseException e) {
            throw loiTruong(truong, "Ngày phải có dạng yyyy-MM-dd");
        }
    }

    /** "HH:mm" → số phút từ 0:00. */
    private static Integer phut(String truong, String v) {
        String s = rongThanhNull(v);
        if (s == null) return null;
        var m = java.util.regex.Pattern.compile("^([01]?\\d|2[0-3]):([0-5]\\d)$").matcher(s);
        if (!m.matches()) throw loiTruong(truong, "Giờ phải có dạng HH:mm (00:00 – 23:59)");
        return Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
    }

    private static long so(String truong, String v) {
        String s = rongThanhNull(v);
        if (s == null) return 0L;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw loiTruong(truong, "Mã không hợp lệ");
        }
    }

    private record PhamVi(boolean tenantWide, Set<Long> branchIds) {
        /** {@code IN ()} không phải SQL hợp lệ — rỗng phải thành một giá trị không khớp gì. */
        Collection<Long> branchIdsOrSentinel() {
            return branchIds.isEmpty() ? List.of(-1L) : branchIds;
        }
    }

    private PhamVi phamVi(TenantUserPrincipal principal) {
        List<EffectiveGrant> grants = permissionEvaluator.resolveEffectiveGrants(principal);
        boolean tenantWide = grants.stream()
                .anyMatch(g -> g.scopeLevel() == ScopeLevel.TENANT
                        && QUYEN_DOC.contains(g.permissionCode()));
        Set<Long> branchIds = new HashSet<>();
        for (EffectiveGrant g : grants) {
            if (g.scopeLevel() == ScopeLevel.BRANCH && g.branchId() != null
                    && QUYEN_DOC.contains(g.permissionCode())) {
                branchIds.add(g.branchId());
            }
        }
        return new PhamVi(tenantWide, branchIds);
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0 : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toString();
    }
}
