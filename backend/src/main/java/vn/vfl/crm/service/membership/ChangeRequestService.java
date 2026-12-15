package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.apply.ChangeRequestApplyHandler;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Membership change requests (BE-09): submit, queue, decide.
 *
 * <p><strong>Approving records a decision. It does not change the package.</strong> Applying
 * is a separate step owned by HV10 — so nothing in this service ever
 * sets {@code applied}, writes {@code applied_change_id} or touches a membership.
 * {@code ck_..._5} makes {@code applied} inseparable from a real change row, which is what
 * stops an "applied" status from being faked.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChangeRequestService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    /* GĐ 1 (SRS v1.0, 13/10/2026): mã SRS PACKAGE_CHANGE_REQUEST / _APPROVE / _APPLY. Vai trò giữ
       mã cũ (MEMBER_MANAGE, MEMBERSHIP_CHANGE_APPROVE, MEMBERSHIP_CHANGE_APPLY) vẫn được tính —
       xem MaQuyenSrs — nên ai đang làm được việc nào vẫn làm được việc đó. */

    /** Submit a request. */
    static final String PERM_REQUEST = "PACKAGE_CHANGE_REQUEST";

    /**
     * Decide a request. The contract code is {@code MEMBERSHIP_CHANGE_APPROVE}, deliberately
     * <strong>not</strong> seeded and deliberately <strong>not</strong> aliased to a seeded
     * one: P06 has not decided who may approve, and self-granting production approval rights
     * would be exactly the decision this ticket must not take. Until P06 seeds it, approve and
     * reject are refused for everyone. See the BE-09 handoff.
     */
    public static final String PERM_APPROVE = "PACKAGE_CHANGE_APPROVE";

    /** Apply an approved request — HV10. Referenced only for allowedActions. */
    public static final String PERM_APPLY = "PACKAGE_CHANGE_APPLY";
    public static final String PERM_SELF_APPROVE = "PACKAGE_CHANGE_SELF_APPROVE";

    private static final Set<String> TYPES = Set.of(
            "extension", "transfer", "upgrade", "cancellation", "free_activation");

    /**
     * Một yêu cầu "đang mở" mỗi gói (MEM-12: "không có yêu cầu khác đang Chờ duyệt/Đã duyệt").
     * Đợt C: thêm {@code approved} — chỉ mục {@code uq_open_membership_request} của DB vốn tính cả
     * hai; kiểm thiếu {@code approved} ở đây làm người dùng nhận 409 DATA_CONFLICT vô nghĩa thay vì
     * {@code REQUEST_ALREADY_OPEN}.
     */
    private static final List<String> OPEN_STATUSES = List.of("requested", "approved");

    /** Múi giờ CLB — "hôm nay" của MEM-10 (ngày hiệu lực ≥ hôm nay) là ngày theo giờ CLB. */
    private static final java.time.ZoneId GIO_CLB = java.time.ZoneId.of("Asia/Ho_Chi_Minh");

    /** ORD-06: đơn phí của yêu cầu có phí. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.sales.PhiYeuCauService phiYeuCau;

    /** MEM-08. Trường, không qua constructor (test đơn vị dựng service không có nó). */
    @org.springframework.beans.factory.annotation.Autowired
    private NangCapGoiService nangCap;

    /** Free transfer / upgrade uses per package (15/12/2026). Field: unit tests build the service without it. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private FreeServiceUses freeUses;

    /** RV-T27: hạn mức gia hạn miễn phí Quản lý CLB tự duyệt. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.thamso.ThamSoGoi thamSoGoi;
    private final MembershipChangeRequestRepository changeRequestRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipParticipantRepository participantRepository;
    private final CustomerRepository customerRepository;
    private final ProductVersionRepository productVersionRepository;
    private final UserRepository userRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final MembershipDtoMapper mapper;
    private final ObjectMapper objectMapper;
    private final vn.vfl.crm.service.membership.transfer.TransferPolicyProvider transferPolicyProvider;
    private final vn.vfl.crm.service.membership.transfer.NguoiNhanChuyenNhuong nguoiNhan;
    private final vn.vfl.crm.service.customer.CustomerService customerService;
    private final vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService addendumService;
    private final List<ChangeRequestApplyHandler> applyHandlers;

    // ═══════════════════════════════════════════════════════════════
    // Submit
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public ChangeRequestResponse submit(ChangeRequestSubmitCommand cmd) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        if (!TYPES.contains(cmd.getRequestType())) {
            throw new FieldValidationException("requestType",
                    "Loại yêu cầu không hợp lệ. Hợp lệ: " + String.join(", ", TYPES));
        }
        /* Lý do bắt buộc với MỌI loại yêu cầu (MEM-10/MEM-12, cột reason NOT NULL). Kiểm ở đây thay
           cho @NotBlank để trả đúng mã SRS REASON_REQUIRED kèm lỗi theo field. */
        if (cmd.getReason() == null || cmd.getReason().isBlank()) {
            throw new ProblemException(400, "Nhập lý do.", Map.of("reason", List.of("Nhập lý do.")),
                    "REASON_REQUIRED");
        }

        Membership membership = membershipRepository
                .findByTenantIdAndId(tenantId, cmd.getMembershipId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", cmd.getMembershipId()));
        Long branchId = sellingBranchId(membership);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST, branchId);

        // Replay before any validation: a retry must return the earlier result, not re-argue.
        Optional<MembershipChangeRequest> replay = changeRequestRepository
                .findByTenantIdAndIdempotencyKey(tenantId, cmd.getIdempotencyKey());
        if (replay.isPresent()) {
            MembershipChangeRequest existing = replay.get();
            if (!existing.getMembership().getId().equals(cmd.getMembershipId())
                    || !existing.getRequestType().equals(cmd.getRequestType())) {
                throw new IdempotencyConflictException(
                        "idempotencyKey đã dùng cho một yêu cầu khác");
            }
            return toResponse(principal, existing);
        }

        if ("extension".equals(cmd.getRequestType())) chuanBiGiaHan(tenantId, membership, cmd);

        TypedPayload payload = validateTyped(tenantId, cmd, branchId);

        if ("upgrade".equals(cmd.getRequestType()) && nangCap != null) {
            payload = payload.voiProposal(themBaoGia(payload.proposalJson(),
                    nangCap.baoGia(membership, cmd.getTargetProductVersionId())));
        }

        changeRequestRepository.lockMembershipRequests(0x43485247, cmd.getMembershipId());

        if (changeRequestRepository.countByTenantIdAndMembershipIdAndStatusIn(
                tenantId, cmd.getMembershipId(), OPEN_STATUSES) > 0) {
            // Mã SRS (MEM-12) thay cho CHANGE_REQUEST_ALREADY_OPEN cũ.
            throw new StateConflictException("REQUEST_ALREADY_OPEN",
                    "Gói đã có một yêu cầu đang chờ duyệt hoặc đã duyệt chưa áp dụng");
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User requestedBy = userRepository.getReferenceById(principal.getUserId());
        OffsetDateTime now = OffsetDateTime.now();

        MembershipChangeRequest request = MembershipChangeRequest.builder()
                .tenant(tenant)
                .membership(membership)
                .requestType(cmd.getRequestType())
                .status("requested")
                .requestedBy(requestedBy)
                .requestedAt(now)
                .effectiveAt(cmd.getEffectiveAt() != null ? cmd.getEffectiveAt() : now)
                // The version of the package the requester actually looked at. HV10 compares
                // it at apply time to see whether the package moved underneath the request.
                .expectedMembershipUpdatedAt(cmd.getExpectedVersion())
                .reason(cmd.getReason())
                .newCustomer(payload.newCustomer())
                .oldParticipant(payload.oldParticipant())
                .proposedValidUntil(cmd.getProposedValidUntil())
                .targetProductVersionId("upgrade".equals(cmd.getRequestType())
                        ? cmd.getTargetProductVersionId() : null)
                .proposal(payload.proposalJson())
                .transferFeeAmount(payload.transferFeeAmount())
                .transferFeeReason(payload.transferFeeReason())
                // Chỉ có ở huỷ gói (ck_mcr_cancel_initiator); các loại khác null.
                .cancelInitiator(payload.cancelInitiator())
                .extensionReason(payload.extensionReason())
                .idempotencyKey(cmd.getIdempotencyKey())
                .build();

        request = changeRequestRepository.save(request);
        // Gia hạn / chuyển nhượng gói bán qua hợp đồng: lập phụ lục cùng lúc (requested).
        addendumService.taoTuYeuCau(request, principal.getUserId());

        auditService.log("MembershipChangeRequest", request.getId(), "SUBMIT", null,
                Map.of("membershipId", String.valueOf(cmd.getMembershipId()),
                        "requestType", cmd.getRequestType(),
                        "idempotencyKey", cmd.getIdempotencyKey()),
                branchId);

        return toResponse(principal, request);
    }

    /** Gói hết hạn chỉ gia hạn được trong khoảng cho phép; số ngày → ngày hết hạn mới. */
    private void chuanBiGiaHan(Long tenantId, Membership membership, ChangeRequestSubmitCommand cmd) {
        /* Bug log #39: only PT packages can be extended; requests already created are left alone. */
        if (!GiaHanLuat.laGoiPt(membership)) {
            throw new ProblemException(409, "Chỉ gói PT mới tạo được yêu cầu gia hạn.",
                    Map.of("requestType", List.of("Chỉ gói PT mới tạo được yêu cầu gia hạn.")),
                    "EXTENSION_PT_ONLY");
        }
        OffsetDateTime luc = OffsetDateTime.now();
        var thamSo = thamSoGoi == null ? vn.vfl.crm.service.thamso.ThamSoGoi.GiaHanHetHan.MAC_DINH
                : thamSoGoi.giaHanHetHan(tenantId);
        if (thamSo == null) thamSo = vn.vfl.crm.service.thamso.ThamSoGoi.GiaHanHetHan.MAC_DINH;
        String lyDo = GiaHanLuat.lyDoKhongGiaHan(membership, thamSo, luc);
        if (lyDo != null) {
            throw new ProblemException(409, lyDo, null, "EXTENSION_EXPIRED");
        }
        boolean hetHan = GiaHanLuat.daHetHan(membership, luc);
        if (cmd.getExtensionDays() != null) {
            if (cmd.getExtensionDays() < 1 || cmd.getExtensionDays() > 3650) {
                throw new FieldValidationException("extensionDays", "Số ngày từ 1 đến 3650.");
            }
            if (membership.getValidUntil() == null) {
                throw new FieldValidationException("extensionDays", "Gói chưa có ngày hết hạn để gia hạn.");
            }
            cmd.setProposedValidUntil((hetHan ? luc : membership.getValidUntil()).plusDays(cmd.getExtensionDays()));
        }
        if (hetHan && cmd.getProposedValidUntil() != null && !cmd.getProposedValidUntil().isAfter(luc)) {
            throw new FieldValidationException("proposedValidUntil", "Ngày hết hạn mới phải sau hôm nay.");
        }
    }

    /** What validation produced: the resolved FK plus the JSONB to store. */
    private record TypedPayload(Customer newCustomer, MembershipParticipant oldParticipant,
                                String proposalJson,
                                java.math.BigDecimal transferFeeAmount,
                                String transferFeeReason,
                                String cancelInitiator,
                                String extensionReason) {
        TypedPayload voiProposal(String json) {
            return new TypedPayload(newCustomer, oldParticipant, json, transferFeeAmount, transferFeeReason,
                    cancelInitiator, extensionReason);
        }
    }

    private String themBaoGia(String json, NangCapGoiService.BaoGia gia) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = objectMapper.readValue(json, LinkedHashMap.class);
            return objectMapper.writeValueAsString(NangCapGoiService.ghiBaoGia(m, gia));
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Không ghi được báo giá nâng cấp", e);
        }
    }

    /**
     * Per-type validation, done here rather than left to the database.
     *
     * <p>{@code ck_..._7} and {@code ck_..._8} would catch a missing destination or date, but
     * only as a constraint violation at insert — a 409 with no field attached. Checking here
     * gives the caller a named field to fix.
     *
     * <p>{@code oldParticipantId} is stored both as a typed FK and in {@code proposal} for
     * compatibility with the apply handler. {@code targetProductVersionId} remains in the
     * proposal payload.
     */
    private TypedPayload validateTyped(Long tenantId, ChangeRequestSubmitCommand cmd, Long branchId) {
        Map<String, Object> proposal = new LinkedHashMap<>();
        if (cmd.getProposal() != null) {
            proposal.putAll(cmd.getProposal());
        }
        Customer newCustomer = null;
        MembershipParticipant oldParticipant = null;
        java.math.BigDecimal transferFee = null;
        String transferFeeReason = null;
        String cancelInitiator = null;
        String extensionReason = null;

        switch (cmd.getRequestType()) {
            case "extension" -> {
                if (cmd.getProposedValidUntil() == null) {
                    throw new FieldValidationException("proposedValidUntil",
                            "Gia hạn cần ngày hết hạn mới");
                }
                /* MEM-09 / AC-105: không có lý do thì không lưu được (REASON_REQUIRED). */
                extensionReason = GiaHanLuat.lyDoVao(cmd.getExtensionReason());
                if (extensionReason == null) {
                    throw new ProblemException(400, "Chọn lý do gia hạn.",
                            Map.of("extensionReason", List.of("Chọn: đền bù, chăm sóc khách / tặng, khách mua thêm ngày hoặc khác.")),
                            "REASON_REQUIRED");
                }
            }
            case "transfer" -> {
                /* P05 phải được cấu hình trước khi nhận yêu cầu: không có nó thì không biết có
                   thu phí không, và yêu cầu chỉ để bị từ chối ở bước áp dụng. */
                var chinhSach = transferPolicyProvider.forTenant(tenantId)
                        .orElseThrow(() -> new PolicyViolationException("POLICY_NOT_CONFIGURED",
                                "Chưa cấu hình chính sách chuyển nhượng (P05) cho tenant."));
                if (cmd.getNewCustomerId() != null && cmd.getNewRecipient() != null) {
                    throw new FieldValidationException("newRecipient",
                            "Chọn khách có sẵn HOẶC nhập người nhận mới, không gửi cả hai.");
                }
                if (cmd.getNewCustomerId() == null && cmd.getNewRecipient() == null) {
                    throw new FieldValidationException("newCustomerId",
                            "Chuyển nhượng cần khách hàng nhận");
                }
                /* 15/12/2026: the package's free transfers come first — no fee, whatever was typed. */
                boolean free = freeUses != null
                        && freeUses.isFree(tenantId, cmd.getMembershipId(), FreeServiceUses.TRANSFER, null);
                if (free) proposal.put(FREE_SERVICE_USE, true);
                /* 15/12/2026: no fee typed and Cài đặt gói charges transfers → the fee is the price of the
                   transfer service-fee product. */
                if (!free && chinhSach.feeApplies() && cmd.getTransferFeeAmount() == null) {
                    var sp = phiYeuCau == null ? java.util.Optional.<vn.vfl.crm.entity.product.ProductVersion>empty()
                            : phiYeuCau.sanPhamPhi(tenantId,
                                    vn.vfl.crm.service.sales.PhiYeuCauService.LOAI_CHUYEN_NHUONG, branchId);
                    if (sp.isEmpty() || sp.get().getListPriceGross() == null) {
                        throw new FieldValidationException("transferFeeAmount",
                                "Chuyển nhượng có thu phí nhưng công ty chưa khai sản phẩm phí chuyển nhượng"
                                        + " (Sản phẩm › Phí dịch vụ).");
                    }
                    cmd.setTransferFeeAmount(sp.get().getListPriceGross());
                    cmd.setTransferFeeReason("Phí dịch vụ chuyển nhượng");
                }
                if (cmd.getNewRecipient() != null) {
                    /* Người nhận mới: tạo hồ sơ khách ở CLB bán gói, cùng transaction với yêu
                       cầu. Yêu cầu bị từ chối sau đó thì hồ sơ vẫn giữ — đó là một người thật. */
                    var moi = cmd.getNewRecipient();
                    var kh = customerService.create(new vn.vfl.crm.dto.customer.CreateCustomerRequest(
                            moi.getFullName().trim(),
                            moi.getPhone() == null || moi.getPhone().isBlank() ? null : moi.getPhone().trim(),
                            null, moi.getDateOfBirth(),
                            moi.getGender() == null || moi.getGender().isBlank() ? null : moi.getGender(),
                            null, null, null, null, null, null,
                            "Người nhận chuyển nhượng gói", branchId,
                            /* SYS-01: chọn "người nhận mới" = xác nhận người khác nếu SĐT trùng. */
                            Boolean.TRUE, "Nhập người nhận mới khi chuyển nhượng (không chọn hồ sơ có sẵn)"));
                    cmd.setNewCustomerId(kh.getId());
                }
                if (cmd.getOldParticipantId() == null) {
                    throw new FieldValidationException("oldParticipantId",
                            "Chuyển nhượng cần người dùng hiện tại được thay thế");
                }
                newCustomer = customerRepository
                        .findByTenantIdAndId(tenantId, cmd.getNewCustomerId())
                        .orElseThrow(() -> new FieldValidationException("newCustomerId",
                                "Khách hàng nhận không tồn tại trong tenant"));
                nguoiNhan.kiemDuDieuKien(tenantId, newCustomer.getId(), OffsetDateTime.now());
                oldParticipant = participantRepository
                        .findByTenantIdAndMembershipId(tenantId, cmd.getMembershipId()).stream()
                        .filter(p -> p.getId().equals(cmd.getOldParticipantId()))
                        .findFirst()
                        .orElseThrow(() -> new FieldValidationException("oldParticipantId",
                                "Người dùng này không thuộc gói"));
                proposal.put("oldParticipantId", String.valueOf(oldParticipant.getId()));

                /* Phí chuyển nhượng: số tiền NHẬP TAY (P05 đã được chốt là nhập, không tính
                   bằng công thức). Kiểm ở đây để lỗi chỉ đúng field, thay vì để ràng buộc DB
                   ck_mcr_transfer_fee ném ra một thông điệp không ai đọc được. */
                transferFee = free ? java.math.BigDecimal.ZERO : cmd.getTransferFeeAmount();
                if (transferFee != null) {
                    if (transferFee.signum() < 0) {
                        throw new FieldValidationException("transferFeeAmount",
                                "Phí chuyển nhượng không được âm");
                    }
                    transferFee = transferFee.setScale(2, java.math.RoundingMode.HALF_UP);
                    if (transferFee.signum() > 0
                            && (cmd.getTransferFeeReason() == null
                                || cmd.getTransferFeeReason().isBlank())) {
                        throw new FieldValidationException("transferFeeReason",
                                "Có thu phí chuyển nhượng thì phải nhập lý do");
                    }
                    transferFeeReason = transferFee.signum() > 0
                            ? cmd.getTransferFeeReason().trim() : null;
                }
            }
            case "upgrade" -> {
                if (cmd.getTargetProductVersionId() == null) {
                    throw new FieldValidationException("targetProductVersionId",
                            "Nâng cấp cần phiên bản sản phẩm đích");
                }
                var target = productVersionRepository.findById(cmd.getTargetProductVersionId())
                        .filter(pv -> pv.getTenant().getId().equals(tenantId))
                        .orElseThrow(() -> new FieldValidationException("targetProductVersionId",
                                "Phiên bản sản phẩm đích không tồn tại trong tenant"));
                proposal.put("targetProductVersionId", String.valueOf(target.getId()));
            }
            case "cancellation" -> cancelInitiator = kiemHuyGoi(tenantId, cmd);
            // free_activation needs only the reason, already validated.
            default -> { }
        }

        try {
            return new TypedPayload(newCustomer, oldParticipant,
                    objectMapper.writeValueAsString(proposal),
                    transferFee, transferFeeReason, cancelInitiator, extensionReason);
        } catch (Exception e) {
            throw new FieldValidationException("proposal", "Không đọc được dữ liệu đề xuất");
        }
    }

    /**
     * Huỷ gói (MEM-10, PTP-09): gói phải còn huỷ được, ngày hiệu lực không lùi về trước hôm nay
     * (theo giờ CLB), bên khởi xướng bắt buộc.
     *
     * <p>Ngày hiệu lực tương lai là hợp lệ: yêu cầu được duyệt trước, và dispatcher chỉ cho áp dụng
     * khi đã tới ngày ({@code NOT_YET_EFFECTIVE}) — đúng "gói chuyển Đã hủy từ ngày hiệu lực".
     *
     * @return {@code cancel_initiator} dạng DB
     */
    private String kiemHuyGoi(Long tenantId, ChangeRequestSubmitCommand cmd) {
        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, cmd.getMembershipId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", cmd.getMembershipId()));
        boolean laPt = HuyGoiLuat.laGoiPt(membership);
        if (!HuyGoiLuat.huyDuoc(membership.getStatus(), laPt)) {
            throw new ProblemException(409,
                    "Không huỷ được gói ở trạng thái " + membership.getStatus()
                            + (laPt ? ". Gói PT huỷ được khi Chờ kích hoạt, Đang hiệu lực, Tạm khoá hoặc Hết buổi."
                                    : ". Gói huỷ được khi Chờ kích hoạt, Đang hiệu lực hoặc Tạm khoá."),
                    null, "CANCEL_NOT_ALLOWED");
        }
        String ben = HuyGoiLuat.benKhoiXuongDb(cmd.getCancelInitiator());
        if (ben == null) {
            throw new FieldValidationException("cancelInitiator",
                    "Chọn bên khởi xướng huỷ: khách hoặc CLB");
        }
        if (cmd.getEffectiveAt() != null
                && cmd.getEffectiveAt().atZoneSameInstant(GIO_CLB).toLocalDate()
                        .isBefore(java.time.LocalDate.now(GIO_CLB))) {
            throw new FieldValidationException("effectiveAt",
                    "Ngày hiệu lực huỷ không được trước hôm nay");
        }
        return ben;
    }

    // ═══════════════════════════════════════════════════════════════
    // Queue
    // ═══════════════════════════════════════════════════════════════

    /**
     * The approval queue.
     *
     * <p>Restricted to the branches the caller may act at, so neither the rows nor the total
     * can reveal a request at another club. A caller with no grant anywhere is denied rather
     * than shown an empty queue.
     */
    @Transactional(readOnly = true)
    public Page<ChangeRequestResponse> list(String status, Long membershipId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Optional<Set<Long>> branchFilter = grantedBranches(principal, PERM_REQUEST);
        if (branchFilter.isPresent() && branchFilter.get().isEmpty()) {
            throw new InsufficientScopeException(PERM_REQUEST, null);
        }

        return changeRequestRepository
                .findQueue(tenantId, status, membershipId, branchFilter.orElse(null), pageable)
                .map(cr -> toResponse(principal, cr));
    }

    @Transactional(readOnly = true)
    public ChangeRequestResponse getById(Long requestId) {
        TenantUserPrincipal principal = requirePrincipal();
        return toResponse(principal, loadInScope(principal, requestId));
    }

    // ═══════════════════════════════════════════════════════════════
    // Decisions
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public ChangeRequestResponse approve(Long requestId, ChangeRequestDecisionCommand cmd) {
        ChangeRequestResponse kq = decide(requestId, cmd, "approved");
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("yeu_cau_goi", requestId);
        return kq;
    }

    @Transactional
    public ChangeRequestResponse reject(Long requestId, ChangeRequestDecisionCommand cmd) {
        ChangeRequestResponse kq = decide(requestId, cmd, "rejected");
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("yeu_cau_goi", requestId);
        return kq;
    }

    private ChangeRequestResponse decide(Long requestId, ChangeRequestDecisionCommand req,
                                         String target) {
        TenantUserPrincipal principal = requirePrincipal();
        ChangeRequestDecisionCommand cmd = req != null ? req : new ChangeRequestDecisionCommand();

        MembershipChangeRequest request = loadInScope(principal, requestId);
        Long branchId = sellingBranchId(request.getMembership());

        // Approving is its own grant, at the branch of the package. Unseeded today, so this
        // refuses for everyone until P06 — which is the intended fail-closed default.
        permissionEvaluator.requirePermission(principal, PERM_APPROVE, branchId);

        // Requester ≠ approver. The contract names this as P06's default, and it is the one
        // control that is meaningful even before the rest of P06 lands.
        /* V67: người giữ PACKAGE_CHANGE_SELF_APPROVE được tự duyệt. Còn lại giữ BR-29:
           không tự duyệt — kể cả Quản lý CLB với huỷ gói / chuyển nhượng. Đợt C: trả 403
           mã SRS SELF_APPROVAL_NOT_ALLOWED (trước là 422 SELF_APPROVAL_FORBIDDEN) để mọi luồng
           duyệt (giảm tay, hoàn tiền, yêu cầu gói) báo cùng một mã. */
        /* MEM-09 / RV-T27 / BR-29 (QĐ11): gia hạn MIỄN PHÍ tới hạn mức (mặc định 7 ngày) Quản lý CLB
           được tự duyệt; vượt hạn mức thì cần Ban điều hành (PACKAGE_EXTEND_APPROVE) và không tự duyệt
           (AC-045). */
        boolean giaHanMienPhi = GiaHanLuat.mienPhi(request);
        boolean trongHanMuc = GiaHanLuat.tuDuyetDuoc(request, GiaHanLuat.hanMucTuDuyet(thamSoGoi(), principal.getActiveTenantId()));
        boolean tuDuyet = permissionEvaluator.hasPermission(principal, PERM_SELF_APPROVE, branchId);
        boolean banDieuHanh = permissionEvaluator.hasPermission(principal, GiaHanLuat.PERM_BAN_DIEU_HANH, branchId);
        if ("approved".equals(target) && giaHanMienPhi && !trongHanMuc && !banDieuHanh) {
            throw new ProblemException(403, "Gia hạn " + GiaHanLuat.soNgay(request) + " ngày vượt hạn mức Quản lý CLB tự duyệt ("
                    + GiaHanLuat.hanMucTuDuyet(thamSoGoi(), principal.getActiveTenantId()) + " ngày) — cần Ban điều hành duyệt.",
                    null, "EXTENSION_LIMIT_EXCEEDED");
        }
        if (request.getRequestedBy() != null
                && Objects.equals(request.getRequestedBy().getId(), principal.getUserId())
                && !trongHanMuc && !tuDuyet) {
            throw new ProblemException(403, "Người gửi yêu cầu không được tự duyệt yêu cầu của mình",
                    null, "SELF_APPROVAL_NOT_ALLOWED");
        }

        if (target.equals(request.getStatus())) {
            return toResponse(principal, request); // idempotent repeat
        }
        if (!"requested".equals(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_NOT_PENDING",
                    "Chỉ quyết định yêu cầu ở trạng thái requested. Hiện tại: " + request.getStatus());
        }
        VersionCheckHelper.assertNotStale(request.getUpdatedAt(), cmd.getExpectedVersion());

        if ("rejected".equals(target) && (cmd.getReason() == null || cmd.getReason().isBlank())) {
            // ck_..._4 makes decision_reason NOT NULL for a rejected row.
            throw new FieldValidationException("reason", "Lý do là bắt buộc khi từ chối");
        }

        request.setStatus(target);
        request.setDecidedBy(userRepository.getReferenceById(principal.getUserId()));
        request.setDecidedAt(OffsetDateTime.now());
        request.setDecisionReason(cmd.getReason());
        changeRequestRepository.save(request);
        addendumService.theoYeuCau(request);
        /* ORD-06 (đợt E): yêu cầu có phí được duyệt thì lập đơn phí ngay — chuyển nhượng theo phí đã
           nhập (P05), gia hạn có phí theo đơn giá ngày × số ngày (MEM-09). Áp dụng chờ thu đủ. */
        if ("approved".equals(target)) lapDonPhiNeuCo(principal.getActiveTenantId(), request);

        // Nothing else. Approving records a decision; the package is untouched until HV10
        // applies it, and 'applied' cannot be set without a real membership_changes row.
        auditService.log("MembershipChangeRequest", request.getId(),
                "approved".equals(target) ? "APPROVE" : "REJECT", "requested",
                Map.of("status", target, "reason", String.valueOf(cmd.getReason())), branchId);

        return toResponse(principal, request);
    }

    @Transactional
    private vn.vfl.crm.service.thamso.ThamSoGoi thamSoGoi() {
        return thamSoGoi;
    }

    private void lapDonPhiNeuCo(Long tenantId, MembershipChangeRequest request) {
        if ("upgrade".equals(request.getRequestType()) && nangCap != null) {
            if (phiYeuCau.donPhiCuaYeuCau(tenantId, request.getId()).isEmpty()) nangCap.lapDon(request);
            /* V86: the upgrade fee is a second order, unless this is one of the package's free upgrades (then
               the audit log records FREE_SERVICE_USE — the proposal itself is immutable once submitted). */
            phiYeuCau.lapPhiNangCap(tenantId, request);
        }
        if ("extension".equals(request.getRequestType()) && GiaHanLuat.CO_PHI.equals(request.getExtensionReason())) {
            /* MEM-09 (c) / AC-104: gia hạn có phí — đơn phí theo bảng phí gia hạn (đơn giá ngày × số
               ngày); ngày hết hạn chỉ cộng sau khi đơn phí thu đủ. */
            phiYeuCau.lapChoYeuCau(tenantId, request, vn.vfl.crm.service.sales.PhiYeuCauService.LOAI_GIA_HAN,
                    GiaHanLuat.soNgay(request), null);
        }
        if ("transfer".equals(request.getRequestType()) && request.getTransferFeeAmount() != null
                && request.getTransferFeeAmount().signum() > 0) {
            phiYeuCau.lapChoYeuCau(tenantId, request, vn.vfl.crm.service.sales.PhiYeuCauService.LOAI_CHUYEN_NHUONG,
                    1, request.getTransferFeeAmount());
        }
    }

    public ChangeRequestResponse cancel(Long requestId, ChangeRequestDecisionCommand req) {
        TenantUserPrincipal principal = requirePrincipal();
        ChangeRequestDecisionCommand cmd = req != null ? req : new ChangeRequestDecisionCommand();

        MembershipChangeRequest request = loadInScope(principal, requestId);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST,
                sellingBranchId(request.getMembership()));

        if ("cancelled".equals(request.getStatus())) {
            return toResponse(principal, request);
        }
        if ("applied".equals(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_APPLIED",
                    "Yêu cầu đã được áp dụng, không huỷ được. Cần một yêu cầu đảo có phê duyệt.");
        }
        if (!List.of("requested", "approved").contains(request.getStatus())) {
            throw new StateConflictException("CHANGE_REQUEST_NOT_CANCELLABLE",
                    "Không huỷ được yêu cầu ở trạng thái " + request.getStatus());
        }
        VersionCheckHelper.assertNotStale(request.getUpdatedAt(), cmd.getExpectedVersion());

        String previous = request.getStatus();
        request.setStatus("cancelled");
        changeRequestRepository.save(request);
        addendumService.theoYeuCau(request);

        auditService.log("MembershipChangeRequest", request.getId(), "CANCEL", previous,
                Map.of("status", "cancelled", "reason", String.valueOf(cmd.getReason())),
                sellingBranchId(request.getMembership()));

        return toResponse(principal, request);
    }

    // ═══════════════════════════════════════════════════════════════
    // Mapping
    // ═══════════════════════════════════════════════════════════════

    /**
     * Proposal flag: this transfer was one of the package's free uses (no fee). An upgrade is decided at
     * approval, when the proposal can no longer change, so it is read from the audit log instead.
     */
    static final String FREE_SERVICE_USE = "freeServiceUse";

    private boolean isFreeUse(MembershipChangeRequest request) {
        try {
            if (request.getProposal() != null && !request.getProposal().isBlank()
                    && objectMapper.readTree(request.getProposal()).path(FREE_SERVICE_USE).asBoolean(false)) {
                return true;
            }
        } catch (java.io.IOException e) {
            return false;
        }
        return "upgrade".equals(request.getRequestType()) && phiYeuCau.freeUseRecorded(
                request.getTenant().getId(), "MembershipChangeRequest", request.getId());
    }

    private ChangeRequestResponse toResponse(TenantUserPrincipal principal,
                                             MembershipChangeRequest request) {
        ChangeRequestResponse response = mapper.toResponse(request);
        enrichFromProposal(response, request);
        // orderId / locationId / cancelInitiator đã có từ mapper (dùng chung cho đường áp dụng).
        response.setExtensionReason(GiaHanLuat.lyDoRa(request.getExtensionReason()));
        if ("extension".equals(request.getRequestType())) response.setExtensionDays(GiaHanLuat.soNgay(request));
        phiYeuCau.donPhiCuaYeuCau(principal.getActiveTenantId(), request.getId()).ifPresent(o -> {
            response.setFeeOrderId(String.valueOf(o.getId()));
            response.setFeeOrderNo(o.getOrderNo());
            response.setFeeTotal(phiYeuCau.tongPhaiThu(o.getId()));
            response.setFeeOutstanding(phiYeuCau.tongPhaiThu(o.getId()).subtract(phiYeuCau.daThu(o.getId())).max(java.math.BigDecimal.ZERO));
        });
        phiYeuCau.phiNangCapCuaYeuCau(principal.getActiveTenantId(), request.getId()).ifPresent(o -> {
            response.setUpgradeFeeOrderId(String.valueOf(o.getId()));
            response.setUpgradeFeeOrderNo(o.getOrderNo());
            response.setUpgradeFeeTotal(phiYeuCau.tongPhaiThu(o.getId()));
            response.setUpgradeFeeOutstanding(phiYeuCau.tongPhaiThu(o.getId()).subtract(phiYeuCau.daThu(o.getId()))
                    .max(java.math.BigDecimal.ZERO));
        });
        response.setFreeServiceUse(isFreeUse(request));
        response.setAllowedActions(allowedActions(principal, request));
        response.setPreview(preview(principal, request));
        return response;
    }

    /** Reads back the fields that live inside {@code proposal} because they have no column. */
    private void enrichFromProposal(ChangeRequestResponse response,
                                    MembershipChangeRequest request) {
        if (request.getProposal() == null || request.getProposal().isBlank()) {
            return;
        }
        try {
            var node = objectMapper.readTree(request.getProposal());
            if (node.hasNonNull("oldParticipantId")) {
                response.setOldParticipantId(node.get("oldParticipantId").asText());
            }
            if (node.hasNonNull("targetProductVersionId")) {
                response.setTargetProductVersionId(node.get("targetProductVersionId").asText());
            }
        } catch (Exception e) {
            log.warn("Change request {} has an unreadable proposal payload", request.getId());
        }
    }

    private Map<String, EligibilityResponse.ActionAvailability> allowedActions(
            TenantUserPrincipal principal, MembershipChangeRequest request) {
        Long branchId = sellingBranchId(request.getMembership());
        boolean pending = "requested".equals(request.getStatus());
        boolean approved = "approved".equals(request.getStatus());
        boolean isRequester = request.getRequestedBy() != null
                && Objects.equals(request.getRequestedBy().getId(), principal.getUserId())
                /* RV-T27: gia hạn miễn phí trong hạn mức — Quản lý CLB tự duyệt được. */
                && !GiaHanLuat.tuDuyetDuoc(request, GiaHanLuat.hanMucTuDuyet(thamSoGoi, principal.getActiveTenantId()))
                && !permissionEvaluator.hasPermission(principal, PERM_SELF_APPROVE, branchId);

        boolean canApprove = permissionEvaluator.hasPermission(principal, PERM_APPROVE, branchId);
        boolean canApply = permissionEvaluator.hasPermission(principal, PERM_APPLY, branchId);
        boolean canRequest = permissionEvaluator.hasPermission(principal, PERM_REQUEST, branchId);
        boolean supported = applyHandlers.stream()
                .anyMatch(handler -> handler.requestType().equals(request.getRequestType()));

        return Map.of(
                "approve", availability(pending && canApprove && !isRequester,
                        !canApprove ? "NO_PERMISSION" : isRequester ? "SELF_APPROVAL_FORBIDDEN"
                                : "NOT_PENDING"),
                "reject", availability(pending && canApprove && !isRequester,
                        !canApprove ? "NO_PERMISSION" : isRequester ? "SELF_APPROVAL_FORBIDDEN"
                                : "NOT_PENDING"),
                "cancel", availability(canRequest && (pending || approved),
                        !canRequest ? "NO_PERMISSION" : "NOT_CANCELLABLE"),
                // Dispatcher vẫn kiểm lại quyền/trạng thái/handler khi ghi. Đây chỉ là nguồn
                // hiển thị nút, nhưng phải dùng cùng danh sách handler để không tạo ngõ cụt UI.
                "apply", availability(canApply && approved && supported,
                        !canApply ? "NO_PERMISSION" : !approved ? "NOT_APPROVED" : "NOT_IMPLEMENTED"));
    }

    private static EligibilityResponse.ActionAvailability availability(boolean allowed, String reason) {
        return EligibilityResponse.ActionAvailability.builder()
                .allowed(allowed).reason(allowed ? null : reason).build();
    }

    /**
     * Bảng "Trước / sau" theo SRS v2.1:
     * <ul>
     *   <li>Nâng cấp (MEM-08): gói đích, giá trị còn lại của gói cũ, giá gói mới, số phải trả.</li>
     *   <li>Gia hạn (MEM-09): hạn cũ → hạn mới; phí (khách mua thêm ngày) hiện ở dòng đơn phí.</li>
     *   <li>Chuyển nhượng (MEM-07): người dùng cũ → mới; báo thiếu cấu hình khi CLB chưa khai phí.</li>
     *   <li>Huỷ gói (MEM-10): hệ thống không tự tính tiền hoàn — yêu cầu hoàn lập riêng (PAY-09).</li>
     *   <li>Huỷ / chuyển nhượng gói PT: chỉ hiện "giá trị còn lại" để tham khảo (đã trả × buổi còn ÷ tổng buổi,
     *       gồm buổi tặng); số tiền hoàn và phí vẫn do người lập nhập.</li>
     * </ul>
     */
    private ChangeRequestResponse.Preview preview(TenantUserPrincipal principal,
                                                  MembershipChangeRequest request) {
        Membership membership = request.getMembership();
        boolean canReadFinance = permissionEvaluator.hasPermission(
                principal, MembershipEligibilityService.PERM_FINANCE_READ,
                sellingBranchId(membership));
        boolean transferPolicyBlocked = "transfer".equals(request.getRequestType())
                && transferPolicyProvider.forTenant(principal.getActiveTenantId()).isEmpty();

        var builder = ChangeRequestResponse.Preview.builder()
                .currentValidUntil(membership.getValidUntil())
                .proposedValidUntil(request.getProposedValidUntil())
                .currentProductName(Optional.ofNullable(membership.getOrderItem())
                        .map(OrderItem::getDescriptionSnapshot).orElse(null))
                .impactPolicyBlocked(transferPolicyBlocked);

        if ("upgrade".equals(request.getRequestType())) {
            var target = goiDich(request);
            if (target != null) {
                builder.proposedProductName(target.getProduct() == null ? null : target.getProduct().getName());
                if (canReadFinance) {
                    builder.remainingValue(soTrongProposal(request, "giaTriConLai"))
                            .newPackagePrice(soTrongProposal(request, "giaGoiMoi"))
                            .priceDifference(soTrongProposal(request, "tienBu"));
                }
            }
        }
        if (canReadFinance && nangCap != null
                && ("cancellation".equals(request.getRequestType()) || "transfer".equals(request.getRequestType()))) {
            builder.remainingValue(nangCap.giaTriConLaiGoiPt(membership));
        }
        if (!canReadFinance) {
            builder.financeMasked(Boolean.TRUE);
        }
        return builder.build();
    }

    private vn.vfl.crm.entity.product.ProductVersion goiDich(MembershipChangeRequest request) {
        if (request.getProposal() == null || request.getProposal().isBlank()) return null;
        try {
            var node = objectMapper.readTree(request.getProposal());
            if (!node.hasNonNull("targetProductVersionId")) return null;
            return productVersionRepository.findById(Long.parseLong(node.get("targetProductVersionId").asText()))
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private java.math.BigDecimal soTrongProposal(MembershipChangeRequest request, String khoa) {
        try {
            var node = objectMapper.readTree(request.getProposal());
            return node.hasNonNull(khoa) ? new java.math.BigDecimal(node.get(khoa).asText()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private MembershipChangeRequest loadInScope(TenantUserPrincipal principal, Long requestId) {
        MembershipChangeRequest request = changeRequestRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));
        Long branchId = sellingBranchId(request.getMembership());
        if (!permissionEvaluator.hasPermission(principal, PERM_REQUEST, branchId)
                && !permissionEvaluator.hasPermission(principal, PERM_APPROVE, branchId)) {
            // Out of scope reads as not found, so the queue cannot be probed by id.
            throw new ResourceNotFoundException("ChangeRequest", requestId);
        }
        return request;
    }

    Optional<Set<Long>> grantedBranches(TenantUserPrincipal principal, String permission) {
        var grants = permissionEvaluator.resolveEffectiveGrants(principal);
        boolean tenantWide = grants.stream().anyMatch(g -> g.permissionCode().equals(permission)
                && g.scopeLevel() == vn.vfl.crm.security.authorization.ScopeLevel.TENANT);
        if (tenantWide) {
            return Optional.empty();
        }
        Set<Long> branches = new LinkedHashSet<>();
        grants.stream()
                .filter(g -> g.permissionCode().equals(permission)
                        && g.scopeLevel() == vn.vfl.crm.security.authorization.ScopeLevel.BRANCH
                        && g.branchId() != null)
                .forEach(g -> branches.add(g.branchId()));
        return Optional.of(branches);
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership)
                .map(Membership::getOrderItem)
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElse(null);
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }

    /** Thin indirection so the static import stays readable in this class. */
    private static final class VersionCheckHelper {
        static void assertNotStale(OffsetDateTime actual, OffsetDateTime expected) {
            vn.vfl.crm.util.VersionCheck.assertNotStale(actual, expected);
        }
    }
}
