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
    private final vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService pdfService;
    private final vn.vfl.crm.service.customer.CustomerService customerService;
    private final vn.vfl.crm.service.crm.lead.LeadCommandService leadCommandService;

    /** Payload chuyển bước, khớp {@code ChuyenTrangThaiInput} của frontend. */
    public record ChuyenTrangThai(String den, String ghiChu, String chuKy) {
    }

    /** Payload ghi phiếu thu, khớp {@code ThanhToanInput} của frontend. */
    public record ThuTien(Long soTien, String phuongThuc, String ghiChu) {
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

        if (req.getNewCustomer() != null) {
            taoKhachVaLeadMoi(req);
        }
        taoNguoiThamGiaMoi(req);

        var orderRes = orderService.createOrder(req);

        Order o = orderRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), orderRes.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderRes.getId()));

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
        orderService.thayDong(orderId, req);

        // thayDong dọn persistence context: nạp lại chứ không dùng bản đã tách khỏi phiên.
        c = nap(contractId, principal);
        c.setContractType(loai);
        c.setUpdatedBy(principal.getUserId());
        contractRepository.save(c);

        auditService.log("Contract", contractId, "UPDATE", hienTai, hienTai);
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

        // Quyền theo từng lệnh, tại CLB bán.
        QuyenHopDong.doiHoi(permissionEvaluator, principal, quyenCho(lenh), branchId);

        String hienTai = c.getWorkflowStatus();
        String ke = ContractWorkflow.next(hienTai, lenh);
        OffsetDateTime luc = OffsetDateTime.now();

        switch (lenh) {
            case CONFIRM_SALE -> {
                /* Chốt bán khoá nội dung: từ đây không sửa dòng gói nữa. Đơn chuyển sang
                   confirmed vì cấp gói chỉ đi từ đơn đã xác nhận. */
                o.setStatus("confirmed");
                if (o.getSoldAt() == null) o.setSoldAt(luc);
                orderRepository.save(o);
                c.setConfirmedAt(luc);
            }
            case ISSUE -> {
                /* D02: phát hành cần đủ ngưỡng tiền. Chưa có cấu hình ngưỡng riêng cho phát
                   hành, nên dùng điều kiện chặt và rõ: đã thu đủ. Nới nó là một quyết định
                   chính sách, không phải một hằng số sửa ngầm. */
                BigDecimal tong = tongHopDong(o.getId());
                BigDecimal daThu = daThu(o.getId());
                if (daThu.compareTo(tong) < 0) {
                    throw new StateConflictException("PAYMENT_INSUFFICIENT",
                            "Chưa thu đủ để phát hành: đã thu " + daThu.toPlainString()
                                    + "/" + tong.toPlainString() + ".");
                }
                c.setIssuedAt(luc);
                /* In bản phát hành ngay trong lệnh: content_hash = SHA-256 của tệp PDF, nên
                   "chữ ký gắn đúng content hash" (FN08) trỏ về một tệp tải về được. In lỗi thì
                   cả lệnh lùi lại — không có hợp đồng đã phát hành mà thiếu chứng từ. */
                pdfService.phatHanh(c, principal.getUserId());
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
            }
            case COMPLETE -> {
                /* Hoàn tất = cấp gói + Won + đóng hợp đồng, nguyên tử. Dùng lại đúng service
                   của nút "Xác nhận đã thanh toán" thay vì viết đường cấp gói thứ hai. */
                confirmationService.xacNhanDaThanhToan(contractId, idempotencyKey);
                auditService.log("Contract", contractId, "COMPLETE", hienTai, ke);
                return queryService.detail(contractId);
            }
            case VOID_CONTRACT -> {
                if (in.ghiChu() == null || in.ghiChu().isBlank()) {
                    throw new FieldValidationException("ghiChu", "Huỷ hợp đồng phải có lý do.");
                }
                /* Chỉ huỷ khi chưa có đồng nào đã xác minh. Huỷ một hợp đồng đã thu tiền cần
                   bút toán đảo, không phải một nút đổi trạng thái. */
                if (daThu(o.getId()).signum() > 0) {
                    throw new StateConflictException("BLOCK_WHILE_OPEN",
                            "Hợp đồng đã có khoản thu được xác minh; huỷ cần bút toán hoàn.");
                }
                o.setStatus("cancelled");
                orderRepository.save(o);
                c.setCancelledAt(luc);
                c.setCancellationReason(in.ghiChu());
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
        boolean daQuaPhatHanh = ContractWorkflow.ISSUED.equals(wf) || ContractWorkflow.SIGNED.equals(wf)
                || ContractWorkflow.COMPLETED.equals(wf);
        if (!daQuaPhatHanh) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Chỉ tạo PDF cho hợp đồng đã phát hành, đã ký hoặc đang hiệu lực (hiện: " + wf + ").");
        }
        int soBan = pdfService.taoConThieu(c, principal.getUserId());
        if (soBan > 0) {
            c.setUpdatedBy(principal.getUserId());
            contractRepository.save(c);
        }
        return queryService.detail(contractId);
    }

    /**
     * Ghi một phiếu thu cho hợp đồng.
     *
     * <p>Phiếu ra đời ở {@code pending}. Việc xác minh là quyền riêng
     * ({@code PAYMENT_CONFIRM}) và đi qua nút "Xác nhận đã thanh toán" — người ghi phiếu
     * không mặc nhiên khẳng định được tiền đã về.
     */
    @Transactional
    public HopDongViews.HopDong thuTien(Long contractId, ThuTien in, String idempotencyKey) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Contract c = nap(contractId, principal);
        Order o = c.getOrder();
        Long branchId = o.getBranch().getId();

        permissionEvaluator.requirePermission(principal, "PAYMENT_COLLECT", branchId);

        if (in == null || in.soTien() == null || in.soTien() <= 0) {
            throw new FieldValidationException("soTien", "Nhập số tiền lớn hơn 0.");
        }
        String phuongThuc = PHUONG_THUC_VAO.get(in.phuongThuc());
        if (phuongThuc == null) {
            throw new FieldValidationException("phuongThuc",
                    "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        if (ContractWorkflow.COMPLETED.equals(c.getWorkflowStatus())
                || ContractWorkflow.VOID.equals(c.getWorkflowStatus())) {
            throw new StateConflictException("INVALID_TRANSITION",
                    "Hợp đồng đã đóng, không ghi thêm phiếu thu.");
        }

        BigDecimal tong = tongHopDong(o.getId());
        BigDecimal daThu = daThu(o.getId()).add(choXacMinh(o.getId()));
        BigDecimal con = tong.subtract(daThu).max(BigDecimal.ZERO);
        BigDecimal soTien = BigDecimal.valueOf(in.soTien()).setScale(2, RoundingMode.UNNECESSARY);
        if (soTien.compareTo(con) > 0) {
            /* Thu dư chưa có quy tắc xử lý (TK07: "Tạm chặn thu dư khi chưa có quy tắc"), nên
               chặn ở cửa thay vì tạo một khoản treo không ai biết hoàn thế nào. */
            throw new FieldValidationException("soTien",
                    "Thu vượt số còn phải thu. Còn lại " + con.toPlainString() + ".");
        }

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
            return queryService.detail(contractId);
        }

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
                .notes(in.ghiChu())
                .build());

        /* Chia phiếu xuống các dòng đơn. Thiếu bước này thì tiền đã về vẫn không đẩy được gói
           qua ngưỡng kích hoạt — phần kích hoạt đọc `payment_allocations`, không đọc
           `payments`. Xem PhanBoThanhToan. */
        phanBoThanhToan.phanBo(phieu, o);

        auditService.log("Payment", o.getId(), "RECORD", null, soTien.toPlainString());
        return queryService.detail(contractId);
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
                String.valueOf(req.getBranchId()), null, false, null)).lead();
        Long customerId = Long.valueOf(lead.khachHang().id());

        customerService.completeNewCustomer(customerId, req.getBranchId(), moi.getEmail(),
                moi.getDateOfBirth(), moi.getGender(), moi.getAddress(), moi.getNotes());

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
     * gắn khách vào CLB và giao người lập phụ trách. Không tạo lead: họ là người sử dụng gói,
     * không phải người mua. SĐT trùng chỉ là cảnh báo (trẻ em hay dùng số của bố mẹ).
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
                var kh = customerService.create(new vn.vfl.crm.dto.customer.CreateCustomerRequest(
                        moi.getFullName().trim(),
                        moi.getPhone() == null || moi.getPhone().isBlank() ? null : moi.getPhone().trim(),
                        null, moi.getDateOfBirth(),
                        moi.getGender() == null || moi.getGender().isBlank() ? null : moi.getGender(),
                        null, null, null, null, null, null,
                        "Người sử dụng gói Family" + (p.getRelationshipLabel() == null ? ""
                                : " (" + p.getRelationshipLabel() + ")"),
                        req.getBranchId()));
                p.setCustomerId(kh.getId());
                p.setNewCustomer(null);
            }
        }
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
            case VOID_CONTRACT -> QuyenHopDong.CHOT;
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
                  .append(it.getSaleType()).append(';');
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
          .append('|').append(req.getPromotionId())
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
}
