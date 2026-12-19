package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.OrderRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.contract.ContractWorkflow.Command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Các lệnh của màn Hợp đồng: chuyển bước và ghi phiếu thu.
 *
 * <h2>Quyền theo TỪNG lệnh, không phải một quyền cho cả màn</h2>
 *
 * Chốt bán, phát hành, ký và hoàn tất là bốn việc khác nhau với bốn hậu quả khác nhau, nên
 * chúng kiểm bốn quyền khác nhau — tất cả <strong>tại CLB bán</strong>.
 *
 * <h2>Điều kiện tiền nằm ở backend</h2>
 *
 * Frontend đã có {@code viSaoKhongChuyenDuoc()} để chặn sớm và giải thích cho người dùng. Nó
 * là trải nghiệm, không phải cơ chế: mọi điều kiện ở đó được kiểm lại tại đây, vì một request
 * gửi thẳng không đi qua màn hình nào.
 */
@Service
@RequiredArgsConstructor
public class HopDongCommandService {

    private static final Map<String, String> PHUONG_THUC_VAO = Map.of(
            "tien-mat", "cash",
            "chuyen-khoan", "bank_transfer",
            "the", "card");

    private final ContractRepository contractRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final PaymentRepository paymentRepository;
    private final HopDongQueryService queryService;
    private final ContractPaymentConfirmationService confirmationService;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final vn.vfl.crm.service.sales.OrderService orderService;
    private final vn.vfl.crm.repository.OperationRequestRepository operationRequestRepository;
    private final vn.vfl.crm.service.finance.PhanBoThanhToan phanBoThanhToan;
    /** PAY-15: phiếu thu tiền mặt vào ca thu ngân đang mở của CLB. */
    private final vn.vfl.crm.service.pos.GanCaThuNgan ganCa;
    private final vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService pdfService;
    private final vn.vfl.crm.service.customer.CustomerService customerService;
    private final vn.vfl.crm.service.crm.lead.LeadCommandService leadCommandService;
    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;
    private final vn.vfl.crm.repository.CustomerRepository customerRepository;
    /* ── ĐIỂM MÓC ĐỢT C ──
       ORD-01 duyệt giảm tay (c_donhang), PAY-10 trả lượt voucher (c_donhang). */
    private final vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;
    private final vn.vfl.crm.service.catalog.voucher.TraLuotVoucherService traLuotVoucher;
    /** Tích hợp đợt C: "còn thu được" lấy từ v_cong_no_don (PAY-12) — một nguồn với màn công nợ. */
    private final vn.vfl.crm.service.tien.CongNoService congNoService;
    /** CRM-12: chấm dứt hợp đồng khi mọi gói đã huỷ (đường đối soát {@link #kiemChamDut}). */
    private final HopDongChamDutService chamDutService;
    /** PAY-22 (SRS v2.2): mỗi lần khách trả = một phiếu thu BN- theo mẫu biên nhận. */
    private final vn.vfl.crm.service.tien.PhieuThuGhi phieuThuGhi;
    private final vn.vfl.crm.service.tien.AnhBillPhieuThu anhBill;
    /** 30/10: sale bán của hợp đồng (tối đa 2). */
    private final SaleBanHopDong saleBan;
    private final TraGopHopDong traGop;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /** Payload chuyển bước, khớp {@code ChuyenTrangThaiInput} của frontend. */
    public record ChuyenTrangThai(String den, String ghiChu, String chuKy) {
    }

    /**
     * Payload ghi phiếu thu, khớp {@code ThanhToanInput} của frontend.
     *
     * @param soBienNhan số biên nhận người thu ghi (theo cuống giấy) — trống thì hệ thống cấp số kế tiếp
     * @param anhBill    ảnh bill chuyển khoản / quẹt thẻ, data URL — tuỳ chọn
     */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record ThuTien(Long soTien, String phuongThuc, String ghiChu, String soBienNhan, String anhBill) {

        public ThuTien(Long soTien, String phuongThuc, String ghiChu) {
            this(soTien, phuongThuc, ghiChu, null, null);
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Tạo hợp đồng
    // ════════════════════════════════════════════════════════════════════

    /**
     * Tạo hợp đồng: một đơn hàng, các dòng, nguồn giảm, và bản ghi chứng từ.
     *
     * <h3>Vì sao phải có bước tạo {@code contracts} riêng</h3>
     *
     * {@code OrderService.createOrder} chỉ dựng {@code orders} và {@code order_items}. Không
     * có dòng nào trong {@code contracts}, nên hợp đồng vừa "tạo xong" sẽ KHÔNG xuất hiện ở
     * {@code GET /contracts} và không có tiến trình nào để chạy — đơn hàng và hợp đồng là hai
     * thực thể, và màn này quản lý cái thứ hai.
     *
     * <p>Cùng transaction: một đơn hàng không có chứng từ đi kèm là dữ liệu mồ côi.
     *
     * <h3>Chống lặp</h3>
     *
     * Bản cũ không nhận {@code Idempotency-Key} trong khi {@code /transition} và
     * {@code /thanh-toan} đều có. Gửi hai lần cùng một khoá tạo ra HAI hợp đồng (kiểm thử
     * 23/09: HD-00005 và HD-00006) — và đây là lệnh dễ bị bấm lại nhất: mạng chậm, người dùng
     * bấm "Lưu" lần nữa.
     *
     * <p>Cùng khoá + cùng nội dung → trả lại hợp đồng cũ. Cùng khoá + KHÁC nội dung →
     * {@code IDEMPOTENCY_CONFLICT}, vì im lặng trả về hợp đồng của yêu cầu trước là giấu đi
     * một lỗi phía client.
     */
    @Transactional
    public HopDongViews.HopDong tao(vn.vfl.crm.dto.sales.CreateOrderRequest req,
                                    String idempotencyKey) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();

        String khoaLenh = null;
        String vanTay = null;
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            khoaLenh = idempotencyKey.trim();
            if (khoaLenh.length() > 150) khoaLenh = khoaLenh.substring(0, 150);
            vanTay = vanTayYeuCau(req);

            var daCo = operationRequestRepository
                    .findByTenantIdAndIdempotencyKey(tenantId, khoaLenh).orElse(null);
            if (daCo != null) {
                if (!vanTay.equals(daCo.getPayloadHash())) {
                    throw new vn.vfl.crm.exception.StateConflictException("IDEMPOTENCY_CONFLICT",
                            "Khoá chống lặp đã dùng cho một hợp đồng khác nội dung.");
                }
                return queryService.detail(daCo.getResourceId());
            }
        }

        /* Quyền lập hợp đồng TẠI CLB bán (cùng phạm vi với sửa báo giá). Trước đợt C lệnh này chỉ
           dựa @PreAuthorize cấp tenant của OrderService.createOrder — có quyền ở CLB A là lập hộ
           được ở CLB B. */
        if (req.getBranchId() != null) {
            QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.TAO, req.getBranchId());
        }
        if (req.getNewCustomer() != null) {
            taoKhachVaLeadMoi(req);
        }
        /* A contract needs party B's name and phone; other details may come later (Business 14/12). */
        hoSoKhach.kiemDuThongTinHopDong(req.getCustomerId() == null ? null
                : customerRepository.findByTenantIdAndId(tenantId, req.getCustomerId()).orElse(null));
        taoNguoiThamGiaMoi(req);
        /* Khách đang có lead chưa đóng mà lập hợp đồng ở màn Hợp đồng (không đi từ màn Lead): gắn
           đơn vào lead đó — màn đã cảnh báo trước. Phiếu thu dương đầu tiên được xác nhận thì lead
           thành công (ContractPaymentConfirmationService / PaymentService → LeadService.markWon), và
           doanh thu của lead là phiếu thu của đơn gắn nó (LeadHieuSuatService). Đặt SAU vân tay
           chống lặp để bấm lại cùng khoá vẫn khớp. */
        boolean fromLead = req.getLeadId() != null;
        if (req.getLeadId() == null && req.getNewCustomer() == null) {
            var mo = queryService.timLeadDangMo(tenantId, req.getCustomerId(), req.getBranchId());
            if (mo != null) req.setLeadId(mo.getId());
        }

        var orderRes = orderService.createOrder(req);

        Order o = orderRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), orderRes.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRes.getId()));

        /* 30/10: sale bán (tối đa 2, chia đều). Kiểm sau khi đơn đã gắn lead — lead có thể vừa được tạo
           (khách mới) hoặc tự gắn (lead đang mở). Sai thì cả lệnh lùi. */
        List<Long> nguoiBan = saleBan.chuanHoa(tenantId, o, req.getSaleBanIds(), true);
        saleBan.ghi(tenantId, o.getId(), nguoiBan);
        logSellerOverride(tenantId, o, fromLead, nguoiBan);

        Contract c = contractRepository.save(Contract.builder()
                .tenant(o.getTenant())
                .contractNo(soHopDong(principal.getActiveTenantId()))
                .order(o)
                .contractType(loaiHopDong(req.getContractType()))
                .status("draft")
                .workflowStatus(ContractWorkflow.DRAFT)
                .createdBy(principal.getUserId())
                .build());

        if (khoaLenh != null) {
            operationRequestRepository.save(vn.vfl.crm.entity.sales.OperationRequest.builder()
                    .tenant(o.getTenant())
                    .idempotencyKey(khoaLenh)
                    .operation("contract.create")
                    .resourceType("Contract")
                    .resourceId(c.getId())
                    .payloadHash(vanTay)
                    .createdBy(principal.getUserId())
                    .build());
        }

        auditService.log("Contract", c.getId(), "CREATE", null, c.getContractNo());
        /* 18/12/2026: under 18 is no longer refused — the Sale of the lead gets a task to add the guardian. */
        var benB = customerRepository.findByTenantIdAndId(tenantId, req.getCustomerId()).orElse(null);
        if (vn.vfl.crm.service.customer.HoSoKhachService.needsGuardian(benB)) {
            hoSoKhach.remindGuardian(o.getLead(), nguoiBan.isEmpty() ? null : nguoiBan.get(0), principal.getUserId());
        }
        // ĐIỂM MÓC ĐỢT C — ORD-01: giảm tay vượt hạn mức thì lập yêu cầu duyệt (c_donhang).
        duyetGiamTay.sauKhiLuuBaoGia(o, c.getId(), principal.getUserId());
        return queryService.detail(c.getId());
    }

    // ════════════════════════════════════════════════════════════════════
    // Sửa báo giá
    // ════════════════════════════════════════════════════════════════════

    /**
     * Sửa hợp đồng NHÁP (báo giá): thay toàn bộ dòng, người tham gia và nguồn giảm.
     *
     * <p>Chỉ ở {@code draft} — FL07 cấm sửa nội dung sau chốt bán, và luật đó sống trong
     * {@link ContractWorkflow} ({@code UPDATE}), không phải một câu {@code if} ở đây. Quyền
     * {@link QuyenHopDong#TAO} kiểm tại CLB bán hiện tại VÀ CLB mới nếu đổi CLB: chuyển hợp
     * đồng sang một CLB mình không được lập là lập hộ ở đó.
     *
     * <p>Tiền tính lại từ đầu qua đúng đường của lệnh tạo ({@code OrderService.thayDong}), kể
     * cả so {@code quoteDigest}. Người đi kèm mới được tạo hồ sơ như lúc tạo; khách mua mới
     * ({@code newCustomer} cấp đơn) thì không — hợp đồng nháp đã gắn vào một khách.
     *
     * <p>Chặn khi đã có phiếu thu, kể cả phiếu chờ xác minh: phiếu đã được chia xuống từng dòng
     * ({@code payment_allocations}), và thay dòng là cắt tiền khỏi thứ nó đã trả cho.
     */
    @Transactional
    public HopDongViews.HopDong capNhat(Long contractId, vn.vfl.crm.dto.sales.CreateOrderRequest req) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        Long branchCu = o.getBranch().getId();

        QuyenHopDong.doiHoi(permissionEvaluator, principal, quyenCho(Command.UPDATE), branchCu);
        String hienTai = c.getWorkflowStatus();
        ContractWorkflow.next(hienTai, Command.UPDATE);

        if (req.getBranchId() == null) {
            throw new FieldValidationException("branchId", "Chọn CLB bán.");
        }
        if (!req.getBranchId().equals(branchCu)) {
            QuyenHopDong.doiHoi(permissionEvaluator, principal, quyenCho(Command.UPDATE), req.getBranchId());
        }
        if (req.getNewCustomer() != null) {
            throw new FieldValidationException("newCustomer",
                    "Sửa hợp đồng không tạo khách mua mới. Chọn khách có sẵn.");
        }
        if (!paymentRepository.findByOrderId(o.getId()).isEmpty()) {
            throw new StateConflictException("BLOCK_WHILE_OPEN",
                    "Hợp đồng đã có phiếu thu; không sửa được dòng gói.");
        }

        String loai = loaiHopDong(req.getContractType());
        taoNguoiThamGiaMoi(req);

        Long orderId = o.getId();
        /* 30/10: kiểm sale bán theo lead của đơn TRƯỚC khi thay dòng, rồi xoá bản cũ (khoá ngoại tới
           order_items) và ghi lại cho dòng mới. */
        List<Long> saleBanMoi = saleBan.chuanHoa(principal.getActiveTenantId(), o, req.getSaleBanIds(), true);
        saleBan.xoa(principal.getActiveTenantId(), orderId);
        orderService.thayDong(orderId, req);
        saleBan.ghi(principal.getActiveTenantId(), orderId, saleBanMoi);

        // thayDong dọn persistence context: nạp lại chứ không dùng bản đã tách khỏi phiên.
        c = nap(contractId, principal);
        c.setContractType(loai);
        c.setUpdatedBy(principal.getUserId());
        contractRepository.save(c);

        auditService.log("Contract", contractId, "UPDATE", hienTai, hienTai);
        // ĐIỂM MÓC ĐỢT C — ORD-01: báo giá đổi thì yêu cầu duyệt cũ hết giá trị (c_donhang).
        duyetGiamTay.sauKhiLuuBaoGia(c.getOrder(), contractId, principal.getUserId());
        return queryService.detail(contractId);
    }

    // ════════════════════════════════════════════════════════════════════
    // Chuyển bước
    // ════════════════════════════════════════════════════════════════════

    @Transactional
    public HopDongViews.HopDong chuyenTrangThai(Long contractId, ChuyenTrangThai in,
                                                String idempotencyKey) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        Long branchId = o.getBranch().getId();

        Command lenh = TrangThaiHopDong.lenhCho(in == null ? null : in.den());

        /* `cho-xac-minh` không đẩy tiến trình: nó chỉ phản ánh "đã có phiếu thu chờ xác minh",
           một trạng thái SUY RA. Không có gì để ghi; trả lại bản hiện tại để màn vẽ lại. */
        if (lenh == null) {
            boolean coPhieu = paymentRepository.findByOrderId(o.getId()).stream()
                    .anyMatch(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()));
            if (!coPhieu) {
                throw new StateConflictException("INVALID_TRANSITION",
                        "Chưa có phiếu thu nào đang chờ xác minh.");
            }
            return queryService.detail(contractId);
        }

        String hienTai = c.getWorkflowStatus();

        /* Quyền theo từng lệnh, tại CLB bán. Huỷ (ORD-03) đòi mã khác nhau theo bước: nháp →
           ORDER_CANCEL_DRAFT (giữ mã chốt cũ), đã chốt chưa thu → ORDER_CANCEL_CONFIRMED (Quản lý
           CLB). Kiểm quyền TRƯỚC lý do và tiền: người không có quyền không được biết thêm gì về
           hợp đồng qua thông báo lỗi. */
        QuyenHopDong.doiHoi(permissionEvaluator, principal,
                lenh == Command.VOID_CONTRACT ? QuyenHopDong.huyTheoTrangThai(hienTai) : quyenCho(lenh),
                branchId);

        String ke = ContractWorkflow.next(hienTai, lenh);
        OffsetDateTime luc = OffsetDateTime.now();

        switch (lenh) {
            case CONFIRM_SALE -> {
                // ĐIỂM MÓC ĐỢT C — ORD-02: yêu cầu duyệt giảm tay phải xong trước Chờ thu tiền.
                duyetGiamTay.kiemTruocChotBan(o);
                /* Chốt bán khoá nội dung: từ đây không sửa dòng gói nữa. Đơn chuyển sang
                   confirmed vì cấp gói chỉ đi từ đơn đã xác nhận. */
                o.setStatus("confirmed");
                if (o.getSoldAt() == null) o.setSoldAt(luc);
                orderRepository.save(o);
                c.setConfirmedAt(luc);
            }
            case ISSUE -> {
                /* D02: phát hành cần đủ ngưỡng tiền. 03/11 (đặt cọc / trả góp): ngưỡng = Σ dòng × "% thu
                   tối thiểu" của gói (màn Sản phẩm, mặc định 100% = thu đủ như trước). */
                BigDecimal nguong = traGop.nguongPhatHanh(principal.getActiveTenantId(), o.getId());
                BigDecimal daThu = daThu(o.getId());
                if (daThu.compareTo(nguong) < 0) {
                    throw new StateConflictException("PAYMENT_INSUFFICIENT",
                            "Chưa thu đủ mức tối thiểu để phát hành: đã thu " + daThu.toBigInteger()
                                    + "đ, cần ít nhất " + nguong.toBigInteger() + "đ.");
                }
                c.setIssuedAt(luc);
                /* In bản phát hành ngay trong lệnh: content_hash = SHA-256 của tệp PDF, nên
                   "chữ ký gắn đúng content hash" (FN08) trỏ về một tệp tải về được. In lỗi thì
                   cả lệnh lùi lại — không có hợp đồng đã phát hành mà thiếu chứng từ. */
                pdfService.phatHanh(c, principal.getUserId());
                /* AC-023 / MEM-01 (QĐ10): gói sinh khi hợp đồng Đã phát hành — ở trạng thái chờ,
                   CHƯA kích hoạt (MEM-02 đòi đã ký). Idempotent (AC-024). */
                confirmationService.capGoiKhiPhatHanh(c, idempotencyKey);
            }
            case SIGN -> {
                c.setSignedAt(luc);
                String anh = in.chuKy();
                if (anh != null && !anh.isBlank()) {
                    c.setSignatureMode("on_screen");
                    c.setSignatureRef(anh);
                } else {
                    // Ký giấy: ghi loại ký và ngày, KHÔNG mô phỏng một chữ ký điện tử.
                    c.setSignatureMode("paper");
                }
                /* Bản đã ký in lại từ snapshot bản phát hành cộng khối chữ ký; nó cũng đặt
                   content_hash nếu hợp đồng phát hành trước khi có PDF. */
                pdfService.kyXong(c, principal.getUserId());

                /* 6.12: ký xong thì hệ thống kiểm ngày bắt đầu của gói — Đã ký → Chờ kích hoạt, và
                   gói bắt đầu hôm nay thì sang Đã kích hoạt NGAY trong cùng thao tác. Lưu `signed`
                   và flush TRƯỚC: điều kiện CONTRACT_SIGNED của P02 đọc chính dòng hợp đồng. */
                c.setWorkflowStatus(ke);
                c.setStatus(ContractWorkflow.documentStatusFor(ke));
                c.setUpdatedBy(principal.getUserId());
                contractRepository.save(c);
                contractRepository.flush();
                String sauKy = confirmationService.chotSauKy(c, principal);
                auditService.log("Contract", contractId, lenh.wire(), hienTai, sauKy);
                return queryService.detail(contractId);
            }
            case COMPLETE -> {
                /* Hoàn tất = cấp gói + Won + đóng hợp đồng, nguyên tử. Dùng lại đúng service
                   của nút "Xác nhận đã thanh toán" thay vì viết đường cấp gói thứ hai. */
                var kq = confirmationService.xacNhanDaThanhToan(contractId, idempotencyKey);
                /* Ghi trạng thái THẬT sau lệnh: gói còn hẹn ngày thì hợp đồng ở lại
                   `awaiting_activation`, không phải `completed` như tên lệnh gợi ý. */
                auditService.log("Contract", contractId, "COMPLETE", hienTai, kq.workflowStatus());
                return queryService.detail(contractId);
            }
            case VOID_CONTRACT -> {
                if (in.ghiChu() == null || in.ghiChu().isBlank()) {
                    // ORD-03: REASON_REQUIRED — mã riêng để FE gắn đúng ô lý do.
                    throw new vn.vfl.crm.exception.ProblemException(400, "Huỷ hợp đồng phải có lý do.",
                            Map.of("ghiChu", List.of("Nhập lý do huỷ.")), "REASON_REQUIRED");
                }
                /* ORD-03 / AC-025: đơn đã có khoản thu được xác nhận thì không huỷ trực tiếp — phải
                   đi qua huỷ gói + hoàn tiền. Xét "có phiếu thu confirmed" chứ không xét số dư
                   (thu − hoàn): đơn đã thu rồi hoàn hết vẫn là đơn đã có tiền đi qua sổ.

                   G14: phiếu đang CHỜ XÁC MINH cũng chặn — huỷ đơn khi tiền có thể đã về là để lại
                   một phiếu treo trên đơn đã huỷ. Huỷ / làm thất bại phiếu trước. */
                boolean coThuXacNhan = false;
                boolean coPhieuCho = false;
                for (Payment p : paymentRepository.findByOrderId(o.getId())) {
                    if (!"receipt".equals(p.getDirection())) continue;
                    if ("confirmed".equals(p.getStatus())) coThuXacNhan = true;
                    if ("pending".equals(p.getStatus())) coPhieuCho = true;
                }
                if (coThuXacNhan) {
                    throw new StateConflictException("ORDER_HAS_PAYMENT",
                            "Hợp đồng đã có khoản thu được xác nhận; không huỷ trực tiếp — dùng huỷ gói + hoàn tiền.");
                }
                if (coPhieuCho) {
                    throw new StateConflictException("ORDER_HAS_PAYMENT",
                            "Hợp đồng còn phiếu thu đang chờ xác minh; huỷ hoặc làm thất bại phiếu trước khi huỷ đơn.");
                }
                o.setStatus("cancelled");
                orderRepository.save(o);
                c.setCancelledAt(luc);
                c.setCancellationReason(in.ghiChu());
                // ĐIỂM MÓC ĐỢT C — PAY-10/ORD-03: đơn huỷ khi chưa thu thì trả lượt voucher (c_donhang).
                traLuotVoucher.traLuotChoDon(principal.getActiveTenantId(), o.getId(), in.ghiChu(),
                        principal.getUserId());
            }
            default -> throw new StateConflictException("INVALID_TRANSITION",
                    "Lệnh không được hỗ trợ: " + lenh.wire());
        }

        c.setWorkflowStatus(ke);
        c.setStatus(ContractWorkflow.documentStatusFor(ke));
        c.setUpdatedBy(principal.getUserId());
        contractRepository.save(c);

        auditService.log("Contract", contractId, lenh.wire(), hienTai, ke);
        return queryService.detail(contractId);
    }

    // ════════════════════════════════════════════════════════════════════
    // Chấm dứt (CRM-12) — đường đối soát
    // ════════════════════════════════════════════════════════════════════

    /**
     * Kiểm lại: mọi gói đã huỷ thì hợp đồng "Đã chấm dứt". Dùng chung thân của
     * {@link HopDongChamDutService} (móc mà luồng huỷ gói gọi) — một định nghĩa "chấm dứt".
     * Quyền {@code PACKAGE_CHANGE_APPLY} tại CLB bán.
     */
    @Transactional
    public HopDongViews.HopDong kiemChamDut(Long contractId, String lyDo) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        permissionEvaluator.requirePermission(principal,
                vn.vfl.crm.security.authorization.MaQuyenSrs.PACKAGE_CHANGE_APPLY,
                c.getOrder().getBranch().getId());
        chamDutService.chamDutNeuMoiGoiDaHuy(principal.getActiveTenantId(), c.getOrder().getId(),
                principal.getUserId(), lyDo);
        return queryService.detail(contractId);
    }

    // ════════════════════════════════════════════════════════════════════
    // Ghi phiếu thu
    // ════════════════════════════════════════════════════════════════════

    /**
     * Tạo PDF còn thiếu khi người dùng bấm "Xem hợp đồng" — xem
     * {@code HopDongPdfService.taoConThieu}. Bản đã có giữ nguyên.
     *
     * <p>Chỉ từ {@code issued} trở đi (kể cả hợp đồng ký một bước, đang ở {@code signed} /
     * {@code completed}): trước đó chưa có nội dung nào được khoá, và màn đã có "Xem trước". Hợp đồng huỷ không in: tệp mang tên "hợp đồng" cho một chứng từ đã huỷ là
     * mời người ta dùng nhầm. Quyền: như chốt/ký, tại CLB bán.
     */
    @Transactional
    public HopDongViews.HopDong taoTaiLieu(Long contractId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.CHOT, c.getOrder().getBranch().getId());

        String wf = c.getWorkflowStatus();
        boolean daQuaPhatHanh = ContractWorkflow.ISSUED.equals(wf) || ContractWorkflow.daQuaKy(wf);
        if (!daQuaPhatHanh) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Chỉ tạo PDF cho hợp đồng đã phát hành, đã ký, chờ kích hoạt, đã kích hoạt hoặc "
                            + "đã chấm dứt (hiện: " + wf + ").");
        }
        int soBan = pdfService.taoConThieu(c, principal.getUserId());
        if (soBan > 0) {
            c.setUpdatedBy(principal.getUserId());
            contractRepository.save(c);
        }
        return queryService.detail(contractId);
    }

    /**
     * Admin "Phát hành lại hợp đồng" (hotfix 03/12): overwrite the stored PDFs with the customer's
     * current details. Company-level admin only; contract must be past issue.
     */
    @Transactional
    public HopDongViews.HopDong phatHanhLai(Long contractId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null || !vn.vfl.crm.service.admin.QuyenVaiTroService.laQuanTriCongTy(principal)) {
            throw new vn.vfl.crm.exception.ProblemException(403,
                    "Chỉ quản trị cấp công ty được phát hành lại hợp đồng.");
        }
        Contract c = nap(contractId, principal);
        String wf = c.getWorkflowStatus();
        if (!ContractWorkflow.ISSUED.equals(wf) && !ContractWorkflow.daQuaKy(wf)) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Chỉ phát hành lại hợp đồng đã phát hành trở đi (hiện: " + wf + ").");
        }
        pdfService.phatHanhLai(c, principal.getUserId());
        c.setUpdatedBy(principal.getUserId());
        contractRepository.save(c);
        return queryService.detail(contractId);
    }

    /**
     * Ghi một lần thu tiền cho hợp đồng (PAY-03/04, PAY-22).
     *
     * <p>Sau demo 24/10 (SRS v2.2): mỗi lần khách trả sinh MỘT phiếu thu {@code BN-} theo mẫu biên nhận,
     * và người thu (Sale / Lễ tân / Thu ngân giữ {@code PAYMENT_CONFIRM} tại CLB bán) xác nhận NGAY — mọi
     * phương thức, không chờ kế toán; cuối tháng kế toán đối soát (PAY-23). Người thu không giữ mã xác
     * nhận thì khoản thu vẫn ở {@code pending} như trước và đi qua nút "Xác nhận đã thanh toán".
     */
    @Transactional
    public HopDongViews.HopDong thuTien(Long contractId, ThuTien in, String idempotencyKey) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        String phuongThuc = in == null ? null : PHUONG_THUC_VAO.get(in.phuongThuc());
        /* Đọc ảnh trước khi ghi gì: ảnh hỏng thì báo ngay, không mở két / phân bổ rồi mới lùi. */
        var anh = vn.vfl.crm.service.tien.AnhBillPhieuThu.doc(in == null ? null : in.anhBill());
        KhoanThuMoi k = ghiKhoanThu(principal, contractId, in == null ? null : in.soTien(), phuongThuc,
                in == null ? null : in.ghiChu(), idempotencyKey);
        if (k.moi()) {
            Order o = k.payment().getOrder();
            var kh = o.getCustomer();
            long ph = phieuThuGhi.tao(new vn.vfl.crm.service.tien.PhieuThuGhi.DauPhieu(
                    principal.getActiveTenantId(), o.getBranch().getId(),
                    kh == null ? null : kh.getId(), kh == null ? "Khách lẻ" : kh.getFullName(),
                    kh == null ? null : kh.getPhone(), phuongThuc, null, k.payment().getAmount(),
                    k.loaiThanhToan(), in.ghiChu(), principal.getUserId(), "ph:" + k.payment().getIdempotencyKey(),
                    in.soBienNhan()));
            phieuThuGhi.gan(principal.getActiveTenantId(), ph, List.of(k.payment().getId()));
            if (anh != null) anhBill.luu(principal.getActiveTenantId(), ph, anh, principal.getUserId());
            xacNhanNgayNeuDuoc(principal, contractId, o.getBranch().getId(), k.payment().getIdempotencyKey());
        }
        return queryService.detail(contractId);
    }

    /**
     * 03/11 — lưu lịch kỳ góp của hợp đồng (thay toàn bộ; rỗng = bỏ lịch). Quyền chốt bán tại CLB bán
     * ({@link QuyenHopDong#CHOT}). Tổng các kỳ phải bằng tổng hợp đồng; hạn trả tăng dần.
     */
    @Transactional
    public HopDongViews.HopDong luuLichTraGop(Long contractId, HopDongViews.LuuLichTraGop in) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.CHOT, o.getBranch().getId());
        if (ContractWorkflow.laDiemDung(c.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng " + c.getContractNo() + " đã đóng, không sửa lịch trả góp.");
        }
        java.time.ZoneId tz = HopDongQueryService.muiGioCua(o);
        List<TraGopHopDong.KyMoi> ky = new java.util.ArrayList<>();
        java.time.LocalDate truoc = null;
        BigDecimal cong = BigDecimal.ZERO;
        List<HopDongViews.KyNhap> vao = in == null || in.ky() == null ? List.of() : in.ky();
        for (int i = 0; i < vao.size(); i++) {
            HopDongViews.KyNhap k = vao.get(i);
            java.time.LocalDate han;
            try {
                han = java.time.LocalDate.parse(k.hanTra() == null ? "" : k.hanTra().trim());
            } catch (java.time.format.DateTimeParseException e) {
                throw new FieldValidationException("ky[" + i + "].hanTra", "Kỳ " + (i + 1) + ": chọn hạn trả.");
            }
            if (k.soTien() == null || k.soTien() <= 0) {
                throw new FieldValidationException("ky[" + i + "].soTien", "Kỳ " + (i + 1) + ": số tiền phải lớn hơn 0.");
            }
            if (truoc != null && !han.isAfter(truoc)) {
                throw new FieldValidationException("ky[" + i + "].hanTra",
                        "Kỳ " + (i + 1) + ": hạn trả phải sau kỳ trước.");
            }
            truoc = han;
            BigDecimal tien = BigDecimal.valueOf(k.soTien());
            cong = cong.add(tien);
            String ghiChu = k.ghiChu() == null || k.ghiChu().isBlank() ? null : k.ghiChu().trim();
            ky.add(new TraGopHopDong.KyMoi(han, tien, ghiChu));
        }
        BigDecimal tong = tongHopDong(o.getId()).setScale(0, RoundingMode.HALF_UP);
        if (!ky.isEmpty() && cong.compareTo(tong) != 0) {
            throw new FieldValidationException("ky", "Tổng các kỳ " + cong.toBigInteger()
                    + "đ phải bằng tổng hợp đồng " + tong.toBigInteger() + "đ.");
        }
        traGop.ghiLich(principal.getActiveTenantId(), o.getId(), ky, tong, tz);
        auditService.log("Contract", contractId, "INSTALLMENT_SCHEDULE", null,
                ky.stream().map(x -> x.hanTra() + ":" + x.soTien().toBigInteger()).toList());
        c.setUpdatedBy(principal.getUserId());
        contractRepository.save(c);
        return queryService.detail(contractId);
    }

    /** One payment of an imported contract: amount (VND), DB method (cash | bank_transfer | card), date, note. */
    public record KhoanNhap(long soTien, String phuongThuc, OffsetDateTime ngayThu, String ghiChu, String khoa) {}

    /**
     * Contract import (sheet "DOANH SỐ", chủ repo 14/12): finishes a freshly created quote as the sale that
     * already happened — sheet contract number, discount approved by the import (audited), sale confirmed and signed on
     * paper on the sale date (no PDF; "Phát hành lại" prints one later), one receipt per sheet payment,
     * confirmed by the import. Confirming grants and activates the packages from their start dates; a
     * deposit-only contract stays partly paid. Needs PAYMENT_COLLECT at the club like any receipt.
     */
    @Transactional
    public void hoanTatTuLenhNhap(Long contractId, String soHopDong, OffsetDateTime ngayBan, List<KhoanNhap> khoan,
                                  String ghiChuNhap) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        String truoc = c.getWorkflowStatus();
        if (!ContractWorkflow.DRAFT.equals(truoc)) {
            throw new StateConflictException("INVALID_TRANSITION", "Hợp đồng nhập phải còn là báo giá.");
        }
        if (soHopDong != null && !soHopDong.isBlank()) c.setContractNo(soHopDong.trim());
        duyetGiamTay.approveFromImport(principal.getActiveTenantId(), o.getId(), principal.getUserId(), ghiChuNhap);

        o.setStatus("confirmed");
        o.setSoldAt(ngayBan);
        orderRepository.save(o);
        c.setConfirmedAt(ngayBan);
        c.setIssuedAt(ngayBan);
        c.setSignedAt(ngayBan);
        c.setSignatureMode("paper");
        c.setWorkflowStatus(ContractWorkflow.AWAITING_PAYMENT);
        c.setStatus(ContractWorkflow.documentStatusFor(ContractWorkflow.AWAITING_PAYMENT));
        c.setUpdatedBy(principal.getUserId());
        contractRepository.saveAndFlush(c);

        for (KhoanNhap k : khoan) {
            KhoanThuMoi m = ghiKhoanThu(principal, contractId, k.soTien(), k.phuongThuc(), k.ghiChu(), k.khoa(), false);
            if (!m.moi()) continue;
            m.payment().setPaidAt(k.ngayThu());
            paymentRepository.save(m.payment());
            // The order holds only an id stub of the customer (OrderService), so read the name from the record.
            var kh = o.getCustomer() == null ? null : customerRepository.findById(o.getCustomer().getId()).orElse(null);
            long ph = phieuThuGhi.tao(new vn.vfl.crm.service.tien.PhieuThuGhi.DauPhieu(
                    principal.getActiveTenantId(), o.getBranch().getId(),
                    kh == null ? null : kh.getId(), kh == null ? "Khách lẻ" : kh.getFullName(),
                    kh == null ? null : kh.getPhone(), k.phuongThuc(), null, m.payment().getAmount(),
                    m.loaiThanhToan(), k.ghiChu(), principal.getUserId(), "ph:" + m.payment().getIdempotencyKey(),
                    null));
            phieuThuGhi.gan(principal.getActiveTenantId(), ph, List.of(m.payment().getId()));
        }
        confirmationService.xacNhanTuLenhNhap(contractId, "nhap:" + contractId);
        auditService.log("Contract", contractId, "IMPORT_FROM_SHEET", truoc, ghiChuNhap);
    }

    /**
     * 18/12/2026: an imported contract left "awaiting payment" by an earlier import (deposit only, below the
     * activation threshold) gets its packages granted and activated now; the balance stays to collect.
     * Returns false when the contract is not such a contract.
     */
    @Transactional
    public boolean kichHoatHopDongNhap(Long contractId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        if (!ContractWorkflow.AWAITING_PAYMENT.equals(c.getWorkflowStatus()) || c.getSignedAt() == null) return false;
        boolean imported = ((Number) em.createNativeQuery("""
                        select count(*) from audit_logs where tenant_id = :t and entity_type = 'Contract'
                           and entity_id = :id and action = 'IMPORT_FROM_SHEET'""")
                .setParameter("t", principal.getActiveTenantId()).setParameter("id", contractId)
                .getSingleResult()).longValue() > 0;
        if (!imported) return false;
        confirmationService.xacNhanTuLenhNhap(contractId, "nhap:" + contractId);
        return true;
    }

    /**
     * Người thu có {@code PAYMENT_CONFIRM} tại CLB bán → xác nhận ngay trong cùng giao dịch (SRS v2.2:
     * "sale / thu ngân xác nhận, cuối tháng kế toán đối soát — không chờ kế toán").
     */
    public void xacNhanNgayNeuDuoc(TenantUserPrincipal principal, Long contractId, Long branchId, String khoaThu) {
        if (!permissionEvaluator.hasPermission(principal, "PAYMENT_CONFIRM", branchId)) return;
        confirmationService.xacNhanDaThanhToan(contractId, "xn:" + khoaThu);
    }

    /** Hợp đồng đủ điều kiện nhận thanh toán online: CLB bán, mã hợp đồng, khách, người thao tác. */
    public record OnlineCollection(long tenantId, long branchId, String contractNo, String customerName, long userId) {}

    /**
     * Kiểm trước khi mời khách trả online (VNPAY / MoMo): quyền thu tiền tại CLB bán, hợp đồng chưa đóng và
     * số tiền không vượt phần còn phải thu — cùng luật với {@link #ghiKhoanThu}, để tiền không về rồi mới bị
     * từ chối ghi phiếu. {@code amount} null = chỉ kiểm quyền (xem trạng thái).
     */
    @Transactional(readOnly = true)
    public OnlineCollection prepareOnlineCollection(Long contractId, Long amount) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        Long branchId = o.getBranch().getId();
        permissionEvaluator.requirePermission(principal, "PAYMENT_COLLECT", branchId);
        if (amount != null) {
            if (amount <= 0) throw new FieldValidationException("amount", "Nhập số tiền lớn hơn 0.");
            if (ContractWorkflow.laDiemDung(c.getWorkflowStatus())) {
                throw new StateConflictException("INVALID_TRANSITION",
                        "Hợp đồng " + c.getContractNo() + " đã đóng, không nhận thêm thanh toán.");
            }
            BigDecimal con;
            if ("confirmed".equals(o.getStatus())) {
                orderRepository.flush();
                con = congNoService.conThuDuoc(principal.getActiveTenantId(), o.getId());
            } else {
                con = tongHopDong(o.getId()).subtract(daThu(o.getId()).add(choXacMinh(o.getId())))
                        .max(BigDecimal.ZERO);
            }
            if (BigDecimal.valueOf(amount).compareTo(con) > 0) {
                throw new FieldValidationException("amount", "Hợp đồng " + c.getContractNo()
                        + " chỉ còn phải thu " + con.toBigInteger() + "đ.");
            }
        }
        var kh = o.getCustomer();
        return new OnlineCollection(principal.getActiveTenantId(), branchId, c.getContractNo(),
                kh == null ? "Khách lẻ" : kh.getFullName(), principal.getUserId());
    }

    /** Kết quả ghi một khoản thu: khoản thu, có phải vừa tạo không, và loại thanh toán của dòng (mẫu biên nhận). */
    public record KhoanThuMoi(Payment payment, boolean moi, String loaiThanhToan) {}

    /**
     * Ghi MỘT khoản thu {@code pending} cho hợp đồng — lõi dùng chung của thu tiền một hợp đồng và phiếu thu
     * nhiều hợp đồng (PAY-22). Không tạo phiếu, không xác nhận: bên gọi làm hai việc đó.
     *
     * @param phuongThuc     mã DB (cash | bank_transfer | card) — null = không hợp lệ
     */
    @Transactional
    public KhoanThuMoi ghiKhoanThu(TenantUserPrincipal principal, Long contractId, Long soTienVao, String phuongThuc,
                                   String ghiChu, String idempotencyKey) {
        return ghiKhoanThu(principal, contractId, soTienVao, phuongThuc, ghiChu, idempotencyKey, true);
    }

    /**
     * @param intoCashSession false only for the contract import: a past receipt was already counted in that
     *                        day's cash drawer, so it must not land in today's cash session (nor be refused
     *                        outside cash hours).
     */
    private KhoanThuMoi ghiKhoanThu(TenantUserPrincipal principal, Long contractId, Long soTienVao, String phuongThuc,
                                    String ghiChu, String idempotencyKey, boolean intoCashSession) {
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        Long branchId = o.getBranch().getId();

        permissionEvaluator.requirePermission(principal, "PAYMENT_COLLECT", branchId);

        if (soTienVao == null || soTienVao <= 0) {
            throw new FieldValidationException("soTien", "Nhập số tiền lớn hơn 0.");
        }
        if (phuongThuc == null) {
            throw new FieldValidationException("phuongThuc",
                    "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        /* 03/11 — đặt cọc / trả góp: hợp đồng đã phát hành / ký / kích hoạt vẫn thu tiếp phần còn lại (giới hạn
           bởi "còn thu được" bên dưới). Chỉ hợp đồng đã huỷ / chấm dứt là đóng sổ. */
        if (ContractWorkflow.laDiemDung(c.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng " + c.getContractNo() + " đã đóng, không ghi thêm phiếu thu.");
        }

        BigDecimal soTien = BigDecimal.valueOf(soTienVao).setScale(2, RoundingMode.UNNECESSARY);

        /* Chống lặp TRƯỚC khi so với số còn phải thu: lần gửi lại sau khi phiếu đầu đã lưu thấy
           "còn phải thu" đã giảm, và nếu so trước thì một lần retry hợp lệ bị báo là thu vượt.
           thức và đúng số đã gửi lên. */
        String key = khoa(idempotencyKey, o.getId());
        Payment daCo = paymentRepository.findByTenantIdAndIdempotencyKey(
                principal.getActiveTenantId(), key).orElse(null);
        if (daCo != null) {
            boolean khop = daCo.getAmount().compareTo(soTien) == 0
                    && phuongThuc.equals(daCo.getMethod());
            if (!khop) {
                throw new StateConflictException("IDEMPOTENCY_CONFLICT",
                        "Khoá chống lặp đã dùng cho một phiếu thu khác nội dung.");
            }
            return new KhoanThuMoi(daCo, false, null);
        }

        // ĐIỂM MÓC ĐỢT C — ORD-01: vượt hạn mức chưa duyệt thì không thu tiền được (c_donhang).
        duyetGiamTay.kiemTruocChotBan(o);

        /* Tích hợp đợt C: đơn đã chốt → "còn thu được" theo PAY-12 (v_cong_no_don: hoàn do huỷ gói
           KHÔNG làm tăng nợ, trừ phiếu chờ xác minh) — cùng con số màn công nợ / ThuTienForm hiển thị.
           Đơn chưa chốt (view không tính nợ) giữ cách tính cũ. */
        BigDecimal con;
        if ("confirmed".equals(o.getStatus())) {
            orderRepository.flush();
            con = congNoService.conThuDuoc(principal.getActiveTenantId(), o.getId());
        } else {
            BigDecimal tong = tongHopDong(o.getId());
            BigDecimal daThu = daThu(o.getId()).add(choXacMinh(o.getId()));
            con = tong.subtract(daThu).max(BigDecimal.ZERO);
        }
        if (soTien.compareTo(con) > 0) {
            throw new FieldValidationException("soTien", "Hợp đồng " + c.getContractNo()
                    + " chỉ còn phải thu " + con.toBigInteger() + "đ (AMOUNT_EXCEEDS_OUTSTANDING).");
        }
        String loai = vn.vfl.crm.service.tien.PhieuThuGhi.loaiDong(
                phieuThuGhi.daThuCuaDon(principal.getActiveTenantId(), o.getId(), null), con, soTien);

        User actor = new User();
        actor.setId(principal.getUserId());
        OffsetDateTime luc = OffsetDateTime.now();

        Payment phieu = paymentRepository.save(Payment.builder()
                .tenant(c.getTenant())
                .receiptNo(soPhieuThu(principal.getActiveTenantId()))
                .order(o)
                .direction("receipt")
                .method(phuongThuc)
                .status("pending")
                .amount(soTien)
                .posFee(BigDecimal.ZERO)
                .paidAt(luc)
                .receivedBy(actor)
                .idempotencyKey(key)
                .notes(ghiChu)
                .build());
        /* PAY-15: tiền mặt phải vào két — CLB chưa mở ca thì không thu tiền mặt. */
        if (intoCashSession) {
            ganCa.ganPhieuMoi(principal.getActiveTenantId(), o.getBranch().getId(), phieu.getId(), phuongThuc,
                    "receipt");
        }

        /* Chia phiếu xuống các dòng đơn. Thiếu bước này thì tiền đã về vẫn không đẩy được gói
           qua ngưỡng kích hoạt — phần kích hoạt đọc `payment_allocations`, không đọc
           `payments`. Xem PhanBoThanhToan. */
        phanBoThanhToan.phanBo(phieu, o);
        auditService.log("Payment", o.getId(), "RECORD", null, soTien.toPlainString());
        return new KhoanThuMoi(phieu, true, loai);
    }

    // ════════════════════════════════════════════════════════════════════
    // Trợ giúp
    // ════════════════════════════════════════════════════════════════════

    /**
     * Khách mới (FN03 / FL02): tạo khách + lead nguồn bán trực tiếp, rồi điền
     * {@code customerId}/{@code leadId} vào {@code req} cho bước tạo đơn phía sau.
     *
     * <p>Chạy TRONG transaction của {@link #tao}: đơn hay hợp đồng hỏng thì khách và lead vừa
     * tạo lùi theo — thiết kế cấm để FE tự ghép ba request rồi gọi đó là một lần lưu.
     *
     * <p>Tạo qua {@code LeadCommandService.create} chứ không tự viết lại: nó đã chuẩn hoá SĐT,
     * CHẶN SĐT đã thuộc khách khác (409, trả mã khách để người bán chọn lại khách cũ thay vì
     * sinh bản trùng), gắn khách vào CLB và ghi lịch sử stage. Quyền: {@code CUSTOMER_CREATE}
     * tại CLB bán, cộng {@code LEAD_CREATE} của chính lệnh tạo lead.
     */
    private void taoKhachVaLeadMoi(vn.vfl.crm.dto.sales.CreateOrderRequest req) {
        var moi = req.getNewCustomer();
        if (req.getCustomerId() != null || req.getLeadId() != null) {
            throw new FieldValidationException("newCustomer",
                    "Chọn khách có sẵn HOẶC nhập khách mới, không gửi cả hai.");
        }
        if (req.getBranchId() == null) {
            throw new FieldValidationException("branchId", "Chọn CLB bán.");
        }
        if (moi.getSourceId() == null || moi.getSourceId().isBlank()) {
            throw new FieldValidationException("newCustomer.sourceId", "Chọn nguồn khách.");
        }
        customerService.requireCreateAt(req.getBranchId());

        var lead = leadCommandService.create(new vn.vfl.crm.dto.lead.LeadCommands.TaoLead(
                moi.getFullName(), moi.getPhone(), null, null,
                moi.getSourceId(), moi.getSourceDetailId(),
                "Lập hợp đồng trực tiếp", null,
                String.valueOf(req.getBranchId()), null, false, null,
                /* SYS-01: form hợp đồng không có lựa chọn "người khác" — SĐT trùng vẫn trả 409
                   DUPLICATE_PHONE_WARNING để người bán chọn lại khách có sẵn. Riêng lệnh nhập từ sheet
                   (lyDoNguoiKhac do máy chủ đặt) xác nhận người khác dùng chung SĐT. */
                moi.getLyDoNguoiKhac() == null ? null : Boolean.TRUE, moi.getLyDoNguoiKhac())).lead();
        Long customerId = Long.valueOf(lead.khachHang().id());

        customerService.completeNewCustomer(customerId, req.getBranchId(), moi.getEmail(),
                moi.getDateOfBirth(), moi.getGender(), moi.getAddress(), moi.getCccd(),
                moi.getNgayCapCccd(), moi.getNotes());
        if (moi.getGuardianName() != null && !moi.getGuardianName().isBlank()) {
            var kh = em.find(vn.vfl.crm.entity.customer.Customer.class, customerId);
            hoSoKhach.setGuardianDetails(kh, moi.getGuardianName(), moi.getGuardianPhone(), moi.getGuardianIdNumber(),
                    moi.getGuardianRelation(), "newCustomer.guardianName", "newCustomer.guardianPhone",
                    "newCustomer.guardianIdNumber", "newCustomer.guardianRelation");
        }

        req.setCustomerId(customerId);
        req.setLeadId(Long.valueOf(lead.id()));

        /* Gói Family: người mua luôn là chỗ ngồi đầu tiên, nhưng lúc gửi form khách mới chưa có
           id — FE gửi danh sách participants CHỈ gồm người đi kèm (có thể rỗng) cho dòng nhiều
           người. Thêm người mua vào đầu ở đây. Dòng không gửi participants (gói một người) giữ
           nguyên. */
        if (req.getItems() != null) {
            for (var item : req.getItems()) {
                var ds = item.getParticipants();
                if (ds == null) continue;
                boolean coNguoiMua = ds.stream().anyMatch(p -> customerId.equals(p.getCustomerId()));
                if (!coNguoiMua) {
                    var moiDs = new java.util.ArrayList<vn.vfl.crm.dto.sales.OrderItemParticipantRequest>();
                    moiDs.add(new vn.vfl.crm.dto.sales.OrderItemParticipantRequest(customerId, null));
                    moiDs.addAll(ds);
                    item.setParticipants(moiDs);
                }
            }
        }
    }

    /**
     * Người đi kèm CHƯA có hồ sơ trong gói Family: tạo hồ sơ khách cho từng người rồi điền
     * {@code customerId}, trong cùng transaction với hợp đồng — lỗi ở đâu thì lùi hết, không để
     * lại hồ sơ mồ côi.
     *
     * <p>Qua {@code CustomerService.create} tại CLB bán: kiểm {@code CUSTOMER_CREATE} ở CLB đó,
     * gắn khách vào CLB và giao người lập phụ trách. Không tạo lead (tắt trigger customers_auto_lead cho lần
     * tạo này): họ là người sử dụng gói, không phải người mua. SĐT trùng chỉ là cảnh báo (trẻ em hay dùng số của bố mẹ).
     */
    private void taoNguoiThamGiaMoi(vn.vfl.crm.dto.sales.CreateOrderRequest req) {
        if (req.getItems() == null) return;
        for (int i = 0; i < req.getItems().size(); i++) {
            var ds = req.getItems().get(i).getParticipants();
            if (ds == null) continue;
            for (int j = 0; j < ds.size(); j++) {
                var p = ds.get(j);
                var moi = p.getNewCustomer();
                if (moi == null) continue;
                if (p.getCustomerId() != null) {
                    throw new FieldValidationException("items[" + i + "].participants[" + j + "]",
                            "Chọn khách có sẵn HOẶC nhập người mới, không gửi cả hai.");
                }
                if (moi.getFullName() == null || moi.getFullName().isBlank()) {
                    throw new FieldValidationException(
                            "items[" + i + "].participants[" + j + "].newCustomer.fullName",
                            "Nhập họ tên người sử dụng gói.");
                }
                /* 03/11: trigger customers_auto_lead tạo lead "Mới" cho MỌI khách mới — người dùng gói không phải
                   khách tiềm năng (lead Vinh CUS-0003 "Chưa gắn CLB" trên bản test). Tắt cho đúng lần tạo này;
                   hồ sơ hội viên của họ sinh ra lúc cấp gói (MembershipGrantService.ensureMemberForCustomer). */
                em.createNativeQuery("select set_config('app.skip_auto_lead', 'on', true)").getSingleResult();
                var kh = customerService.create(new vn.vfl.crm.dto.customer.CreateCustomerRequest(
                        moi.getFullName().trim(),
                        moi.getPhone() == null || moi.getPhone().isBlank() ? null : moi.getPhone().trim(),
                        null, moi.getDateOfBirth(),
                        moi.getGender() == null || moi.getGender().isBlank() ? null : moi.getGender(),
                        null, null, null, null, null, null,
                        "Người sử dụng gói Family" + (p.getRelationshipLabel() == null ? ""
                                : " (" + p.getRelationshipLabel() + ")"),
                        req.getBranchId(),
                        /* SYS-01: người lập đã chọn "nhập người mới" thay vì chọn hồ sơ có sẵn —
                           đó chính là xác nhận "người khác" nếu SĐT trùng. */
                        Boolean.TRUE, "Nhập người mới khi lập hợp đồng (không chọn hồ sơ có sẵn)"));
                em.flush();
                em.createNativeQuery("select set_config('app.skip_auto_lead', '', true)").getSingleResult();
                p.setCustomerId(kh.getId());
                p.setNewCustomer(null);
                // SYS-08: người đi kèm mới dưới 18 tuổi nhận người mua làm người giám hộ.
                hoSoKhach.ganNguoiMuaLamGiamHo(kh.getId(), req.getCustomerId());
            }
        }
    }

    /** Thân lệnh gán người bán: id nhân viên (Sale hoặc PT), tối đa {@value SaleBanHopDong#TOI_DA}. */
    public record GanNguoiBan(List<String> saleBanIds) {}

    /*
     * 15/12/2026: the suggested seller (the lead's owner for a contract from a lead, else the customer's take-care
     * Sale / latest seller) is only pre-filled. Leaving them out is allowed and written to the audit log.
     */
    private void logSellerOverride(Long tenantId, Order o, boolean fromLead, List<Long> chosen) {
        String defaultId;
        String source;
        if (fromLead) {
            var owner = o.getLead() == null ? null : o.getLead().getAssignedSale();
            defaultId = owner == null ? null : String.valueOf(owner.getId());
            source = "lead";
        } else {
            var s = saleBan.suggest(tenantId, o.getCustomer() == null ? null : o.getCustomer().getId());
            defaultId = s.employeeId();
            source = s.source();
        }
        if (defaultId == null || chosen.contains(Long.valueOf(defaultId))) return;
        auditService.log("Order", o.getId(), "SALE_DEFAULT_OVERRIDE",
                java.util.Map.of("defaultEmployeeId", defaultId, "source", source),
                java.util.Map.of("saleBanIds", chosen.stream().map(String::valueOf).toList()),
                o.getBranch() == null ? null : o.getBranch().getId());
    }

    /**
     * Gán / đổi người bán (nhân viên tư vấn) của một hợp đồng ở MỌI bước còn hiệu lực — 31/10: hợp đồng
     * do admin hoặc lễ tân lập hộ cần gán đúng người bán để doanh số tính cho họ.
     *
     * <p>Cùng luật với lúc lập: tối đa 2, chia đều, người phụ trách lead bắt buộc có mặt, phải có ít
     * nhất một người. Quyền như lập hợp đồng tại CLB bán. Ghi nhật ký trước / sau vì việc này dời
     * doanh số và hoa hồng giữa các nhân viên. Hợp đồng đã huỷ / chấm dứt thì không đổi.
     */
    @Transactional
    public HopDongViews.HopDong ganNguoiBan(Long contractId, GanNguoiBan in) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        QuyenHopDong.doiHoi(permissionEvaluator, principal, QuyenHopDong.TAO, o.getBranch().getId());
        String wf = c.getWorkflowStatus();
        if (ContractWorkflow.VOID.equals(wf) || ContractWorkflow.TERMINATED.equals(wf)) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng đã huỷ / chấm dứt, không đổi người bán được.");
        }
        List<Long> moi = saleBan.chuanHoa(tenantId, o, in == null ? null : in.saleBanIds());
        List<String> truoc = saleBan.doc(tenantId, o.getId()).stream()
                .map(HopDongViews.SaleBan::id).toList();
        saleBan.xoa(tenantId, o.getId());
        saleBan.ghi(tenantId, o.getId(), moi);
        auditService.log("Contract", contractId, "ASSIGN_SELLERS",
                Map.of("saleBanIds", truoc), Map.of("saleBanIds", moi.stream().map(String::valueOf).toList()),
                o.getBranch().getId());
        return queryService.detail(contractId);
    }

    private Contract nap(Long contractId, TenantUserPrincipal principal) {
        Contract c = contractRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), contractId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract", contractId));
        if (c.getOrder() == null || c.getOrder().getBranch() == null) {
            throw new StateConflictException("ORDER_INCOMPLETE",
                    "Hợp đồng chưa gắn đơn hàng hoặc CLB bán.");
        }
        return c;
    }

    /** Bốn loại {@code ck_contracts_1} nhận. */
    private static final java.util.Set<String> LOAI_HOP_DONG =
            java.util.Set.of("new", "renew", "upgrade", "extension");

    /**
     * Loại hợp đồng, mặc định {@code new}.
     *
     * <p>Giá trị lạ bị TỪ CHỐI, không lặng lẽ thành {@code new}: gõ sai "renewal" mà được lưu
     * thành hợp đồng bán mới là một hợp đồng sai loại không ai biết, và phạm vi chương trình
     * theo loại hợp đồng (D10) sẽ áp sai từ đó trở đi.
     */
    private static String loaiHopDong(String raw) {
        if (raw == null || raw.isBlank()) return "new";
        String v = raw.trim().toLowerCase();
        if (!LOAI_HOP_DONG.contains(v)) {
            throw new FieldValidationException("contractType",
                    "Loại hợp đồng không hợp lệ: " + raw + ". Chỉ nhận "
                            + String.join(", ", new java.util.TreeSet<>(LOAI_HOP_DONG)) + ".");
        }
        return v;
    }

    /**
     * Mỗi lệnh một quyền: năm việc khác nhau với năm hậu quả khác nhau.
     *
     * <p>Trả về DANH SÁCH mã chứ không một mã: từ V14 mỗi việc có mã riêng của hợp đồng, và
     * mã cũ vẫn được chấp nhận cho tới khi người dùng được cấp mã mới. Xem {@link QuyenHopDong}.
     *
     * <p>{@code ISSUE} và {@code COMPLETE} giữ nguyên một mã: chúng không mượn mã của việc
     * khác mà vốn đã là mã đúng của chính việc đó — phát hành gắn với việc tiền đã về
     * ({@code PAYMENT_CONFIRM}), hoàn tất gắn với việc cấp gói ({@code MEMBER_MANAGE}).
     */
    private static java.util.List<String> quyenCho(Command lenh) {
        return switch (lenh) {
            case CONFIRM_SALE -> QuyenHopDong.CHOT;
            case UPDATE -> QuyenHopDong.TAO;
            case ISSUE -> java.util.List.of("PAYMENT_CONFIRM");
            case SIGN -> QuyenHopDong.CHOT;
            case COMPLETE -> java.util.List.of("MEMBER_MANAGE");
            // Huỷ đòi mã theo bước — xem QuyenHopDong.huyTheoTrangThai (bên gọi chọn).
            case VOID_CONTRACT -> QuyenHopDong.HUY_DA_CHOT;
        };
    }

    private BigDecimal tongHopDong(Long orderId) {
        return orderItemRepository.findByOrderId(orderId).stream()
                .map(OrderItem::getGrossAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** Đã thu = phiếu thu ĐÃ XÁC MINH trừ hoàn tiền đã xác minh. */
    private BigDecimal daThu(Long orderId) {
        BigDecimal tong = BigDecimal.ZERO;
        for (Payment p : paymentRepository.findByOrderId(orderId)) {
            if (!"confirmed".equals(p.getStatus()) || p.getAmount() == null) continue;
            if ("receipt".equals(p.getDirection())) tong = tong.add(p.getAmount());
            else if ("refund".equals(p.getDirection())) tong = tong.subtract(p.getAmount());
        }
        return tong.setScale(2, RoundingMode.HALF_UP);
    }

    /** Phiếu đang chờ xác minh — chưa phải tiền, nhưng đã chiếm chỗ của số còn phải thu. */
    private BigDecimal choXacMinh(Long orderId) {
        return paymentRepository.findByOrderId(orderId).stream()
                .filter(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()))
                .map(Payment::getAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static String khoa(String idempotencyKey, Long orderId) {
        String base = idempotencyKey == null || idempotencyKey.isBlank()
                ? "hd-thu:" + orderId + ":" + OffsetDateTime.now().toEpochSecond()
                : idempotencyKey.trim();
        String key = "hd-thu:" + orderId + ":" + base;
        return key.length() > 150 ? key.substring(0, 150) : key;
    }

    /**
     * Số phiếu thu kế tiếp.
     *
     * <p>Khoá theo tenant trước khi đọc số lớn nhất — cùng lý do với
     * {@code LeadHopDongService.soMoi()}: MAX+1 trần thì hai người thu cùng lúc nhận cùng số,
     * và người thứ hai ăn 409 giữa lúc đang đứng với khách.
     */
    /** Số hợp đồng kế tiếp; cùng cách khoá với số phiếu thu. */
    /**
     * Vân tay nội dung yêu cầu tạo hợp đồng.
     *
     * <p>Chỉ gồm những thứ quyết định hợp đồng ra sao: khách, CLB, từng dòng hàng, và nguồn
     * giảm. KHÔNG gồm {@code notes} hay {@code quoteDigest} — sửa ghi chú rồi bấm lại với
     * cùng khoá vẫn là cùng một hợp đồng, còn digest thì được đối chiếu riêng ở bộ tính.
     */
    private static boolean coTangTay(vn.vfl.crm.dto.sales.OrderItemRequest it) {
        return (it.getBonusMonths() != null && it.getBonusMonths() > 0)
                || (it.getBonusDays() != null && it.getBonusDays() > 0)
                || (it.getBonusSessions() != null && it.getBonusSessions() > 0);
    }

    private static String vanTayYeuCau(vn.vfl.crm.dto.sales.CreateOrderRequest req) {
        StringBuilder sb = new StringBuilder();
        sb.append(req.getBranchId()).append('|').append(req.getCustomerId())
          .append('|').append(req.getLeadId()).append('|');
        if (req.getItems() != null) {
            for (var it : req.getItems()) {
                sb.append(it.getProductVersionId()).append(':')
                  .append(it.getQuantity()).append(':')
                  .append(it.getDiscountRate()).append(':')
                  .append(it.getDiscountAmount()).append(':')
                  .append(it.getSaleType());
                /* Hand-typed gifts change the contract; only appended when set so older hashes stay the same. */
                if (coTangTay(it)) {
                    sb.append(":tang:").append(it.getBonusMonths()).append(':').append(it.getBonusDays())
                      .append(':').append(it.getBonusSessions());
                }
                sb.append(';');
            }
        }
        /* Khách mới đi vào dấu vân tay: gửi lại cùng khoá với một khách khác thì phải là
           IDEMPOTENCY_CONFLICT, không phải trả về hợp đồng của người trước. */
        var moi = req.getNewCustomer();
        if (moi != null) {
            sb.append("|moi:").append(moi.getFullName()).append(':').append(moi.getPhone())
              .append(':').append(moi.getEmail()).append(':').append(moi.getDateOfBirth())
              .append(':').append(moi.getSourceId());
        }
        sb.append('|').append(req.getDiscountSource())
          /* Nhiều KM (31/10): nối mọi id; một KM giữ đúng chuỗi cũ. */
          .append('|').append(kmVanTay(req.getPromotionId(), req.getPromotionIds()))
          .append('|').append(req.getManualAmount());
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : h) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }

    private String soHopDong(Long tenantId) {
        paymentRepository.lockReceiptNo(tenantId);
        return soKeTiep(contractRepository.findContractNosByTenant(tenantId), "HD-%05d");
    }

    /**
     * Số chứng từ kế tiếp từ danh sách số đã có.
     *
     * <p>Gọi SAU khi đã lấy advisory lock — bản thân hàm này không khoá gì, nó chỉ đếm.
     */
    private static String soKeTiep(List<String> daCo, String mau) {
        long max = 0;
        var re = java.util.regex.Pattern.compile("(\\d+)$");
        for (String s : daCo) {
            if (s == null) continue;
            var m = re.matcher(s);
            if (m.find()) {
                try {
                    max = Math.max(max, Long.parseLong(m.group(1)));
                } catch (NumberFormatException ignored) {
                    // số không theo mẫu: bỏ qua
                }
            }
        }
        return String.format(mau, max + 1);
    }

    private String soPhieuThu(Long tenantId) {
        paymentRepository.lockReceiptNo(tenantId);
        return soKeTiep(paymentRepository.findReceiptNosByTenant(tenantId), "PT-%05d");
    }

    private static String kmVanTay(String motId, List<String> nhieuId) {
        List<String> ids = vn.vfl.crm.service.sales.pricing.PromotionEligibilityService.gopId(motId, nhieuId);
        return ids.size() > 1 ? String.join(",", ids) : motId;
    }
}
