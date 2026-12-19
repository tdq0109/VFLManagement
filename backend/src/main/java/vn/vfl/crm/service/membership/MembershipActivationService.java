package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.ActivateRequest;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicy;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicyProvider;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.EligibilityContext;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;
import vn.vfl.crm.util.VersionCheck;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Activate a pending package (BE-06).
 *
 * <p>Eligibility is not re-derived here — it comes from
 * {@link MembershipEligibilityService}, the same evaluator check-in and booking use, and it
 * is <strong>rechecked inside this transaction</strong>. Whatever a read-only GET said a
 * moment ago is advisory; the decision that counts is the one taken next to the write.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipActivationService {

    /**
     * Contract code is {@code MEMBERSHIP_ACTIVATE}; unseeded pending P06. {@code MEMBER_MANAGE}
     * is the seeded stand-in, as in BE-03/BE-05. See the BE-06 handoff for the swap.
     */
    private static final String PERM_ACTIVATE = "MEMBER_MANAGE";

    /**
     * Quyền thử lại, tách khỏi quyền kích hoạt.
     *
     * <p>Mã này CÓ trong danh mục (V11) và KHÔNG được cấp cho vai trò nào — cấp là quyết định
     * của chủ dự án, chạy qua {@code tools/grant_activation_retry.sql}. Chưa cấp thì nút thử
     * lại trả 403, và đó là hành vi đúng: một nút chạy lại việc kích hoạt hàng loạt gói đã mắc
     * không nên tự mở cho mọi người bán.
     */
    private static final String PERM_RETRY = "MEMBERSHIP_ACTIVATION_RETRY";

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thamso.ThamSoGoi thamSoGoi;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.repository.ContractRepository contractRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;

    /** Bug log row 16: front desk / CS start a waiting package early when the member shows up. */
    static final String PERM_EARLY = "MEMBERSHIP_EARLY_ACTIVATE";

    private final MembershipRepository membershipRepository;
    private final MembershipEligibilityService eligibilityService;
    private final ActivationPolicyProvider activationPolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final MembershipDtoMapper mapper;
    private final AuditService auditService;
    /* Đóng hợp đồng sau một lượt thử lại thành công. Lớp này chỉ phụ thuộc repository nên
       không sinh vòng phụ thuộc bean với ContractPaymentConfirmationService. */
    private final vn.vfl.crm.service.sales.contract.ContractCompletionService contractCompletionService;

    // ═══════════════════════════════════════════════════════════════
    // Read-only eligibility
    // ═══════════════════════════════════════════════════════════════

    /**
     * Report whether this package can be activated, and what this caller may do with it.
     * Pure read: no state changes, no ledger rows, no validity extension.
     */
    @Transactional(readOnly = true)
    public EligibilityResponse checkEligibility(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = load(principal, membershipId);

        var result = eligibilityService.evaluate(
                principal, membership, EligibilityContext.ACTIVATION, null);

        return EligibilityResponse.builder()
                .eligible(result.eligible())
                .conditions(result.conditions())
                .allowedActions(allowedActions(principal, membership, result))
                .build();
    }

    /**
     * What the caller may do, from permissions AND state (membership-decisions.md § 11).
     * Every {@code allowed: false} carries a reason code. The backend rechecks on the command
     * regardless, so this is for hiding buttons, not for authorization.
     */
    private Map<String, EligibilityResponse.ActionAvailability> allowedActions(
            TenantUserPrincipal principal, Membership membership,
            MembershipEligibilityService.EligibilityResult result) {

        Long branchId = sellingBranchId(membership);
        boolean canManage = permissionEvaluator.hasPermission(principal, PERM_ACTIVATE, branchId);
        String status = membership.getStatus();
        /* Đợt C: bảo lưu / huỷ gói / mở lại kiểm đúng mã SRS mà service kiểm khi ghi
           (PACKAGE_CHANGE_REQUEST, PACKAGE_RESUME). Trước đây nút dựa vào MEMBER_MANAGE nên Quản
           lý CLB (chỉ có mã SRS) không thấy nút dù backend cho phép. */
        boolean canRequest = permissionEvaluator.hasPermission(principal,
                MaQuyenSrs.PACKAGE_CHANGE_REQUEST, branchId);
        boolean canResume = permissionEvaluator.hasPermission(principal,
                MaQuyenSrs.PACKAGE_RESUME, branchId);
        boolean quaHanGiaHan = GiaHanLuat.lyDoKhongGiaHan(membership,
                thamSoGoi == null ? vn.vfl.crm.service.thamso.ThamSoGoi.GiaHanHetHan.MAC_DINH
                        : thamSoGoi.giaHanHetHan(principal.getActiveTenantId()),
                java.time.OffsetDateTime.now()) != null;
        boolean huyDuoc = HuyGoiLuat.huyDuoc(status, HuyGoiLuat.laGoiPt(membership));

        Map<String, EligibilityResponse.ActionAvailability> ra = new java.util.LinkedHashMap<>();
        ra.put("resume", availability(canResume && "frozen".equals(status),
                !canResume ? "NO_PERMISSION" : "NOT_FROZEN"));
        ra.putAll(Map.of(
                "activate", availability(
                        canManage && result.eligible(),
                        !canManage ? "NO_PERMISSION"
                                : "active".equals(status) ? "ALREADY_ACTIVE"
                                : result.blockedByPolicy() ? "POLICY_NOT_CONFIGURED"
                                : "NOT_ELIGIBLE"),
                "freeze", availability(canRequest && "active".equals(status),
                        !canRequest ? "NO_PERMISSION" : "NOT_ACTIVE"),
                "requestExtension", availability(canManage && !"cancelled".equals(status) && !quaHanGiaHan,
                        !canManage ? "NO_PERMISSION" : quaHanGiaHan ? "EXTENSION_EXPIRED" : "CANCELLED"),
                "requestTransfer", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                "requestUpgrade", availability(canManage && !"cancelled".equals(status),
                        !canManage ? "NO_PERMISSION" : "CANCELLED"),
                // MEM-10/PTP-09: chỉ gói còn huỷ được (cùng luật với lúc lập và lúc áp dụng).
                "requestCancellation", availability(canRequest && huyDuoc,
                        !canRequest ? "NO_PERMISSION" : "CANCEL_NOT_ALLOWED"),
                "requestFreeActivation", availability(canManage && "pending".equals(status),
                        !canManage ? "NO_PERMISSION" : "NOT_PENDING"),
                "adjustUsage", availability(
                        permissionEvaluator.hasPermission(principal, "MEMBERSHIP_USAGE_ADJUST", branchId),
                        "NO_PERMISSION")));
        return ra;
    }

    private static EligibilityResponse.ActionAvailability availability(boolean allowed, String reason) {
        return EligibilityResponse.ActionAvailability.builder()
                .allowed(allowed)
                .reason(allowed ? null : reason)
                .build();
    }

    // ═══════════════════════════════════════════════════════════════
    // Activate
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipResponse activate(Long membershipId, ActivateRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        ActivateRequest command = req != null ? req : new ActivateRequest();

        Membership membership = load(principal, membershipId);
        permissionEvaluator.requirePermission(principal, PERM_ACTIVATE, sellingBranchId(membership));

        // Idempotent replay: already decided means the work is done. Returning early here is
        // what keeps a repeated call from adding the duration a second time.
        if (daChot(membership)) {
            log.debug("Activation replay for membership {}: already {}",
                    membershipId, membership.getStatus());
            /* Gói đã sống mà hợp đồng còn `signed` là trạng thái kẹt từ trước khi đường này biết
               đóng hợp đồng (HD-00027, 25/09). Bấm lại thì gỡ luôn — đóng chỉ xảy ra từ `signed`
               khi mọi gói đã quyết định, nên gọi thừa là vô hại. */
            dongHopDong(principal, membership);
            return mapper.toResponse(membership);
        }

        // The client's own last-read value; never now().
        VersionCheck.assertNotStale(membership.getUpdatedAt(), command.getExpectedVersion());

        String vuong = kichHoat(principal, membership, command);
        if (vuong != null) {
            /* Đường NGƯỜI DÙNG bấm: chưa đủ điều kiện thì ném lỗi, vì người bấm cần biết ngay
               vì sao. Đường tự động sau khi xác nhận tiền thì KHÔNG ném — xem kichHoatSauThanhToan. */
            throw new PolicyViolationException(
                    vuong.startsWith(POLICY_CHUA_CAU_HINH) ? "POLICY_NOT_CONFIGURED" : "NOT_READY",
                    vuong);
        }
        /* Gói sống ⇔ hợp đồng hoàn tất, CÙNG một thời điểm: hiệu lực của hợp đồng tính từ lúc
           hoàn tất, và gói cũng bắt đầu từ đó. Bản cũ chỉ đường "thử lại" đóng hợp đồng; kích
           hoạt tay ở màn Hội viên thì không, để lại gói `active` với hợp đồng `signed`. */
        dongHopDong(principal, membership);
        return mapper.toResponse(membership);
    }

    private void dongHopDong(TenantUserPrincipal principal, Membership membership) {
        contractCompletionService.dongNeuMoiGoiDaQuyetDinh(
                principal.getActiveTenantId(), membership.getOrderItem(), principal.getUserId());
    }

    static final String POLICY_CHUA_CAU_HINH = "Chưa kích hoạt được: chính sách P02";

    /**
     * Thử kích hoạt lại một gói đã mắc, sau khi ai đó đã sửa nguyên nhân.
     *
     * <h3>Khác {@link #activate} ở đâu</h3>
     *
     * Không khác ở điều kiện — KHÔNG bỏ qua phép kiểm nào. Khác ở hai chỗ:
     *
     * <ul>
     *   <li><strong>Quyền riêng.</strong> {@code MEMBERSHIP_ACTIVATION_RETRY} chứ không phải
     *       {@code MEMBER_MANAGE}. Người sửa được danh mục và chính sách là một nhóm hẹp hơn
     *       người bán hàng, và việc thử lại thường đi liền với việc sửa đó.</li>
     *   <li><strong>Trả lại lý do thay vì ném.</strong> Thử lại mà vẫn vướng là một câu trả lời
     *       hợp lệ, không phải một lỗi: người bấm muốn biết "vẫn còn vướng gì", và sau lượt này
     *       thì {@code activationBlockCode} trên gói đã là giá trị mới.</li>
     * </ul>
     *
     * <p>Gói đã {@code active} thì trả về luôn — bấm lại không cộng thêm thời hạn lần nữa.
     */
    @Transactional
    public MembershipResponse thuKichHoatLai(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = load(principal, membershipId);
        permissionEvaluator.requirePermission(principal, PERM_RETRY, sellingBranchId(membership));

        if (daChot(membership)) {
            dongHopDong(principal, membership);
            return mapper.toResponse(membership);
        }

        String vuong = kichHoat(principal, membership, new ActivateRequest());
        if (vuong != null) {
            log.info("Thử kích hoạt lại gói {} vẫn vướng: {}", membershipId, vuong);
        } else {
            /* Gói đã sống thì hợp đồng phải theo.
            
               Trước đây bước này không có: sau một lượt thử lại thành công, gói sang `active`
               nhưng hợp đồng đứng lại ở `signed` với `completed_at` rỗng, và nút "Hoàn tất hợp
               đồng" thì bị khoá — hợp đồng mắc ở đó vĩnh viễn, không đường nào gỡ từ giao diện
               (F-06, kiểm thử UI 25/09).
            
               Gọi qua `ContractCompletionService` chứ không tự ghi: định nghĩa "hoàn tất" phải
               nằm ở một nơi, nếu không hai đường sẽ trôi khỏi nhau — và lần trôi đầu tiên chính
               là lỗi này. */
            dongHopDong(principal, membership);
        }
        /* Trả về bản ghi đã cập nhật dù thành công hay không: màn đọc `activationBlockCode`,
           `activationBlockDetail` và `lastActivationAttemptAt` từ chính đối tượng này, nên nó
           vẽ lại được ngay mà không cần một lượt GET nữa. */
        return mapper.toResponse(membership);
    }

    /**
     * Kích hoạt gói ngay sau khi hợp đồng đã thu đủ — KHÔNG kiểm quyền của người thao tác.
     *
     * <h3>Vì sao không kiểm quyền ở đây</h3>
     *
     * Từ quyết định nghiệp vụ 24/09, kích hoạt là HỆ QUẢ của việc xác nhận đã thu đủ tiền, không
     * phải một quyết định riêng của con người. Người xác nhận tiền có {@code PAYMENT_CONFIRM};
     * đòi thêm {@code MEMBER_MANAGE} sẽ biến "bấm một nút" thành "bấm một nút rồi đi tìm người
     * khác bấm nút thứ hai" — đúng cái đang phải sửa.
     *
     * <p>Thẩm quyền của lệnh này là {@code PAYMENT_CONFIRM} đã được kiểm ở
     * {@code ContractPaymentConfirmationService}. Điều kiện P02 vẫn được kiểm đầy đủ; chỉ phần
     * "ai được bấm" là do lệnh gọi quyết định.
     *
     * @return {@code null} khi đã kích hoạt xong; ngược lại là lý do chưa kích hoạt được
     */
    @Transactional
    public String kichHoatSauThanhToan(TenantUserPrincipal principal, Membership membership) {
        if (daChot(membership)) return null;
        return kichHoat(principal, membership, new ActivateRequest());
    }

    /**
     * Re-run activation after a director decided on the start date (bug log row 16). No
     * permission check here: the caller checked {@code CONTRACT_START_APPROVE}.
     *
     * @return {@code null} when the package is now decided; otherwise why it still waits
     */
    @Transactional
    public String retryAfterStartDecision(TenantUserPrincipal principal, Membership membership) {
        if (daChot(membership)) return null;
        String vuong = kichHoat(principal, membership, new ActivateRequest());
        if (vuong == null) dongHopDong(principal, membership);
        return vuong;
    }

    /**
     * Start a waiting package today because the member came in (bug log row 16).
     *
     * <p>Two waiting states qualify: {@code scheduled} (start date in the future) and
     * {@code pending} only because the far start date waits for a director — starting today is
     * inside the limit, so that approval is no longer needed. A renewal chained onto a package
     * that is still running is refused: starting it now would overlap the two.
     */
    @Transactional
    public MembershipResponse activateEarly(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = load(principal, membershipId);
        if (!permissionEvaluator.hasPermission(principal, PERM_EARLY, sellingBranchId(membership))) {
            throw new ProblemException(403, "Bạn không có quyền kích hoạt sớm gói của hội viên.");
        }
        OffsetDateTime luc = OffsetDateTime.now();
        String status = membership.getStatus();
        boolean waitsForDirector = "pending".equals(status)
                && ConditionCode.START_DATE_APPROVAL.equals(membership.getActivationBlockCode());
        if (!"scheduled".equals(status) && !waitsForDirector) {
            throw ProblemException.conflict("Chỉ kích hoạt sớm được gói đang chờ tới ngày bắt đầu.");
        }
        OffsetDateTime chainEnd = liveSourceEnd(membership, luc);
        if (chainEnd != null) {
            throw ProblemException.conflict("Gói trước của khách còn hiệu lực tới "
                    + StartApproval.ngay(chainEnd) + "; gói này tự nối tiếp từ ngày đó.");
        }
        OrderItem oi = membership.getOrderItem();

        if (waitsForDirector) {
            oi.setRequestedStartAt(luc);
            oi.setStartApprovalStatus(null);
            ActivateRequest today = new ActivateRequest();
            today.setRequestedStartAt(luc);
            String vuong = kichHoat(principal, membership, today);
            if (vuong != null) throw ProblemException.conflict(vuong);
            dongHopDong(principal, membership);
        } else {
            membership.setStatus("active");
            membership.setScheduledActivationAt(null);
            membership.setValidFrom(luc);
            membership.setValidUntil(computeValidUntil(membership, luc));
            if (oi != null) oi.setRequestedStartAt(luc);
            membershipRepository.save(membership);
            // Same hook as the scheduled job: contract "awaiting activation" -> "activated".
            vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien, new vn.vfl.crm.service.tien.GoiDaKichHoat(
                    principal.getActiveTenantId(), membership.getId(), oi == null ? null : oi.getId()));
        }
        auditService.log("Membership", membership.getId(), "ACTIVATE_EARLY", status,
                Map.of("status", membership.getStatus(),
                        "validFrom", String.valueOf(membership.getValidFrom()),
                        "validUntil", String.valueOf(membership.getValidUntil())),
                sellingBranchId(membership));
        return mapper.toResponse(membership);
    }

    /**
     * Việc kích hoạt đã xong với gói này chưa.
     *
     * <p>{@code scheduled} tính là XONG, không phải "đang chờ": quyết định đã đầy đủ, thứ duy
     * nhất còn thiếu là thời gian trôi qua, và {@code MembershipScheduleService} lo phần đó.
     * Nếu chỉ so với {@code active} thì mỗi lần bấm lại nút xác nhận sẽ chạy lại toàn bộ phép
     * kiểm trên một gói đã hẹn — và cộng thời hạn lần nữa.
     */
    private static boolean daChot(Membership membership) {
        return "active".equals(membership.getStatus())
                || "scheduled".equals(membership.getStatus());
    }

    /**
     * Phần lõi dùng chung: kiểm điều kiện rồi ghi. Trả lý do thay vì ném, để bên gọi tự chọn
     * cách phản ứng — người bấm nút thì cần lỗi, còn luồng tự động thì cần giữ tiền đã ghi
     * nhận và báo lại vì sao gói chưa sống.
     */
    private String kichHoat(TenantUserPrincipal principal, Membership membership,
                            ActivateRequest command) {
        /* Mọi lối ra của phương thức này đều phải để lại dấu vết trên chính gói.

           Trước thay đổi này, lý do chỉ đi về trong kết quả của lời gọi và biến mất cùng cái
           toast. Người mở lại màn Hội viên hôm sau thấy "Chờ kích hoạt" và không có cách nào
           biết vướng gì, đã thử chưa, hay thử lúc nào — ba câu hỏi đầu tiên của người vận
           hành. Ghi ngay ở đây, không phải ở bên gọi, vì bên gọi có hai (lệnh xác nhận tiền và
           nút thử lại) và chúng sẽ trôi khỏi nhau. */
        membership.setLastActivationAttemptAt(OffsetDateTime.now());

        // Recheck next to the write, not from whatever the GET reported earlier.
        var result = eligibilityService.evaluate(
                principal, membership, EligibilityContext.ACTIVATION, null);

        if (!result.eligible()) {
            List<String> failed = result.failedCodes();
            if (result.blockedByPolicy()) {
                return ghiVuongMac(membership, ConditionCode.POLICY_NOT_CONFIGURED,
                        POLICY_CHUA_CAU_HINH + " chưa được duyệt/cấu hình. "
                                + "Điều kiện chưa xác định: " + String.join(", ", failed));
            }
            /* Mã ghi lại là điều kiện hỏng ĐẦU TIÊN, còn chi tiết liệt kê tất cả. FE cần một
               giá trị để rẽ nhánh, người vận hành cần trọn danh sách để sửa một lượt. */
            String ma = failed.isEmpty() ? "NOT_READY" : failed.get(0);
            return ghiVuongMac(membership, ma,
                    "Chưa đủ điều kiện kích hoạt: " + String.join(", ", failed));
        }

        var policyOpt = activationPolicyProvider.forTenant(principal.getActiveTenantId());
        if (policyOpt.isEmpty()) {
            return ghiVuongMac(membership, ConditionCode.POLICY_NOT_CONFIGURED,
                    POLICY_CHUA_CAU_HINH + " chưa được cấu hình.");
        }
        ActivationPolicy policy = policyOpt.get();

        OffsetDateTime luc = OffsetDateTime.now();

        /* Ngày hẹn có hai nguồn, và thứ tự ưu tiên không tuỳ ý.
        
           `command` là ý của NGƯỜI ĐANG BẤM (đường activate thủ công). Snapshot trên dòng đơn
           là ý của NGƯỜI BÁN, đã hẹn với khách từ lúc ký — nó là thứ đường tự động sau khi thu
           tiền phải tôn trọng, vì đường ấy không có ai để hỏi.
        
           Trước V16 không có nguồn thứ hai: `kichHoatSauThanhToan` truyền một
           `ActivateRequest` rỗng, nên ô "Ngày bắt đầu hiệu lực" trên form không tới được đây và
           mọi gói đều sống ngay (F-04, kiểm thử UI 25/09). */
        OffsetDateTime ngayHenTrenDon = ngayHenCuaDon(membership);
        OffsetDateTime ngayHen = command.getRequestedStartAt() != null
                ? command.getRequestedStartAt()
                : ngayHenTrenDon;

        /* Bug log row 16/17: start date rule counted from the signing date (or, for a renewal
           chained onto a live package, from the day that package ends). */
        boolean autoStart = false;
        if (policy.autoStartDays() != null && command.getRequestedStartAt() == null) {
            OffsetDateTime chainEnd = liveSourceEnd(membership, luc);
            OffsetDateTime base = chainEnd != null ? chainEnd : signedAt(principal, membership, luc);
            OffsetDateTime limit = base.plusDays(policy.autoStartDays());
            if (ngayHenTrenDon == null) {
                // A renewal with no date already starts when the source ends (below).
                if (chainEnd == null) {
                    ngayHen = limit;
                    autoStart = true;
                }
            } else if (ngayHenTrenDon.isAfter(limit)) {
                OrderItem oi = membership.getOrderItem();
                if (!StartApproval.APPROVED.equals(oi.getStartApprovalStatus())) {
                    if (oi.getStartApprovalStatus() == null) oi.setStartApprovalStatus(StartApproval.PENDING);
                    return ghiVuongMac(membership, ConditionCode.START_DATE_APPROVAL,
                            "Ngày bắt đầu " + StartApproval.ngay(ngayHenTrenDon) + " xa quá "
                                    + policy.autoStartDays() + " ngày kể từ "
                                    + (chainEnd != null ? "ngày gói trước hết hạn" : "ngày ký hợp đồng")
                                    + ": đang chờ Giám đốc duyệt.");
                }
            } else if (StartApproval.PENDING.equals(membership.getOrderItem().getStartApprovalStatus())) {
                // Marked at sale against today; counted from the real base it is within the limit.
                membership.getOrderItem().setStartApprovalStatus(null);
            }
        }

        /* Bán một hợp đồng hẹn ngày dưới chính sách không cho hẹn ngày là một sự lệch giữa lúc
           bán và lúc kích hoạt. KHÔNG ném ngoại lệ ở đây: đường tự động phải giữ tiền đã ghi
           nhận. Trả lý do để gói dừng ở `pending` với mã đọc được, và người vận hành hoặc sửa
           chính sách hoặc kích hoạt tay. */
        /* Chỉ ngày hẹn Ở TƯƠNG LAI mới là sự lệch. Hẹn "từ hôm nay" (FE gửi 00:00 giờ địa phương,
           tức đã qua) hay một ngày đã qua thì kích hoạt ngay chính là giữ lời hẹn — chặn nó chỉ
           làm gói của khách vừa trả đủ tiền kẹt ở `pending` vì một ô ngày điền đúng. */
        if (!autoStart
                && !policy.acceptsRequestedDate()
                && command.getRequestedStartAt() == null
                && ngayHenTrenDon != null
                && ngayHenTrenDon.isAfter(luc)) {
            return ghiVuongMac(membership, ConditionCode.START_DATE,
                    "Hợp đồng hẹn hiệu lực từ " + ngayHenTrenDon + " nhưng chính sách P02 hiện "
                            + "tính hiệu lực từ thời điểm kích hoạt. Sửa chính sách "
                            + "(startDateRule = REQUESTED_DATE) hoặc kích hoạt tay.");
        }

        /* The automatic date is the rule itself, so it does not need startDateRule = REQUESTED_DATE. */
        OffsetDateTime validFrom = autoStart
                ? (ngayHen.isAfter(luc) ? ngayHen : luc)
                : resolveStart(policy, command, ngayHen, luc);
        /* REN-07 / AC-069 (QĐ11): gói của đơn TÁI TỤC nối tiếp gói nguồn — gói nguồn còn hạn thì gói
           mới bắt đầu đúng lúc gói nguồn hết (mốc loại trừ), ở Chờ kích hoạt tới ngày đó; job kích hoạt
           gói hẹn (JOB-01) tự chuyển Đang hiệu lực. Không cộng ngày vào gói cũ, không lùi về quá khứ. */
        Membership nguon = membership.getPreviousMembership();
        if (nguon != null && nguon.getValidUntil() != null
                && java.util.Set.of("active", "frozen", "pending").contains(nguon.getStatus())
                && nguon.getValidUntil().isAfter(validFrom)) {
            validFrom = nguon.getValidUntil();
        }
        OffsetDateTime validUntil = computeValidUntil(membership, validFrom);

        /* ════════════════════════════════════════════════════════════════
           Hiệu lực tương lai → `scheduled`, KHÔNG phải `active`
           ════════════════════════════════════════════════════════════════

           Bản cũ đặt thẳng `active` với `valid_from` ở tương lai. Mọi truy vấn hỏi "gói này
           sống chưa" bằng `status = 'active'` liền trả lời sai: màn Hội viên báo "Đang hiệu
           lực" cho một gói khách chưa dùng được, và báo cáo đếm gói đang chạy bị thổi lên.
           Check-in và booking thì đúng, nhưng đúng vì chúng kèm `valid_from <= now` — và việc
           đó che mất cái sai của những chỗ còn lại.

           Ngưỡng là `isAfter(luc)`: bắt đầu ĐÚNG lúc này thì sống ngay, khớp quy ước nửa mở
           [validFrom, validUntil) dùng khắp nơi. */
        boolean henTruoc = validFrom.isAfter(luc);
        membership.setStatus(henTruoc ? "scheduled" : "active");
        membership.setScheduledActivationAt(henTruoc ? validFrom : null);
        /* `activated_at` vẫn ghi cho cả hai: nó là "lúc quyết định đã xong", không phải "lúc
           khách bắt đầu dùng được" — và `ck_membership_active_dates` đòi nó cho `scheduled`. */
        membership.setActivatedAt(luc);
        membership.setValidFrom(validFrom);
        membership.setValidUntil(validUntil);
        // Kích hoạt được rồi thì xoá vướng mắc cũ: để lại sẽ thành một lời tố cáo sai về một
        // gói đang sống bình thường.
        membership.setActivationBlockCode(null);
        membership.setActivationBlockDetail(null);
        membershipRepository.save(membership);

        auditService.log("Membership", membership.getId(),
                henTruoc ? "SCHEDULE" : "ACTIVATE", "pending",
                Map.of("status", membership.getStatus(),
                        "validFrom", String.valueOf(validFrom),
                        "validUntil", String.valueOf(validUntil),
                        "idempotencyKey", String.valueOf(command.getIdempotencyKey())),
                sellingBranchId(membership));
        return null;
    }

    /**
     * Ghi vướng mắc lên gói và trả lại chính câu đó cho bên gọi.
     *
     * <p>Lưu ngay chứ không chờ transaction flush: đường tự động sau khi thu tiền KHÔNG ném
     * ngoại lệ (tiền phải giữ), nên nếu không lưu ở đây thì trạng thái vướng mắc phụ thuộc vào
     * việc entity có còn được quản lý hay không — thứ thay đổi theo bên gọi.
     */
    private String ghiVuongMac(Membership membership, String ma, String chiTiet) {
        membership.setActivationBlockCode(ma);
        membership.setActivationBlockDetail(chiTiet);
        membershipRepository.save(membership);
        return chiTiet;
    }

    /**
     * Where the validity window opens. A future start is allowed only when policy says so —
     * otherwise a supplied date is a field error rather than being quietly dropped.
     */
    private OffsetDateTime resolveStart(ActivationPolicy policy, ActivateRequest command,
                                        OffsetDateTime ngayHen, OffsetDateTime luc) {
        /* `luc` được TRUYỀN VÀO, không gọi now() lần nữa ở đây.
        
           Bên gọi so `validFrom.isAfter(luc)` để quyết định `scheduled` hay `active`. Hai lời
           gọi `now()` riêng biệt lệch nhau vài nano giây là đủ để phép so ấy luôn đúng, và
           MỌI lần kích hoạt tức thì sẽ ra `scheduled` — gói không bao giờ sống. Lỗi này đã
           xuất hiện dưới dạng một bài test chập chờn (windowIsHalfOpenAndIncludesBonus) chứ
           không phải một bài test đỏ hẳn, vì đôi khi hai lời gọi rơi vào cùng một khoảnh khắc.
        
           Một phép đọc đồng hồ cho cả quyết định. */
        if (policy.acceptsRequestedDate()) {
            return ngayHen != null ? ngayHen : luc;
        }
        /* Người bấm gửi kèm ngày trong khi chính sách không nhận: đây là lỗi của LỆNH, nên ném
           để người bấm biết ngay. Khác hẳn trường hợp ngày tới từ snapshot dòng đơn — bên gọi
           đã xử lý trước khi vào đây, bằng một vướng mắc chứ không phải một ngoại lệ. */
        if (command.getRequestedStartAt() != null && command.getRequestedStartAt().isAfter(luc)) {
            throw new FieldValidationException("requestedStartAt",
                    "Chính sách hiện tại tính hiệu lực từ thời điểm kích hoạt, không nhận ngày chỉ định");
        }
        return luc;
    }

    /**
     * End of the live package this one renews, when it is still running at {@code luc};
     * {@code null} otherwise. Same test as the chaining step in {@link #kichHoat}.
     */
    static OffsetDateTime liveSourceEnd(Membership membership, OffsetDateTime luc) {
        Membership nguon = membership.getPreviousMembership();
        if (nguon != null && nguon.getValidUntil() != null
                && java.util.Set.of("active", "frozen", "pending").contains(nguon.getStatus())
                && nguon.getValidUntil().isAfter(luc)) {
            return nguon.getValidUntil();
        }
        return null;
    }

    /** Earliest signing time of the package's contract; {@code luc} when unsigned or unknown. */
    private OffsetDateTime signedAt(TenantUserPrincipal principal, Membership membership, OffsetDateTime luc) {
        OrderItem oi = membership.getOrderItem();
        if (contractRepository == null || oi == null || oi.getOrder() == null) return luc;
        return contractRepository.findByTenantIdAndOrderId(principal.getActiveTenantId(), oi.getOrder().getId())
                .stream()
                .map(vn.vfl.crm.entity.sales.Contract::getSignedAt)
                .filter(java.util.Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(luc);
    }

    /** Ngày hẹn đã chụp trên dòng đơn lúc bán; {@code null} = không hẹn. */
    private static OffsetDateTime ngayHenCuaDon(Membership membership) {
        OrderItem oi = membership.getOrderItem();
        return oi == null ? null : oi.getRequestedStartAt();
    }

    /**
     * End of the validity window, exclusive: the package is usable up to but not including
     * {@code validUntil} ({@code [validFrom, validUntil)}).
     *
     * <p>Duration comes from the product version as sold, plus the bonus months/days on the
     * order line; a PT package runs 4 days per session, bonus sessions included ({@link HanDungGoi}).
     * A plan with no duration at all is refused rather than producing a window of zero length,
     * which would be a package that expires the moment it opens.
     */
    private OffsetDateTime computeValidUntil(Membership membership, OffsetDateTime validFrom) {
        OrderItem orderItem = membership.getOrderItem();
        if (orderItem == null || orderItem.getProductVersion() == null) {
            throw new StateConflictException("PRODUCT_VERSION_MISSING",
                    "Gói không đọc được phiên bản sản phẩm nên không tính được hạn dùng");
        }
        /* Gói PT: số buổi × 4 ngày (kể cả buổi tặng) — xem HanDungGoi. */
        HanDungGoi.ThoiHan thoiHan = HanDungGoi.cuaDong(orderItem);
        if (!thoiHan.coThoiHan()) {
            throw new FieldValidationException("durationMonths",
                    "Thời hạn gói không xác định (0 tháng, 0 ngày) nên không tính được hạn dùng");
        }
        return thoiHan.ketThuc(validFrom);
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private Membership load(TenantUserPrincipal principal, Long membershipId) {
        return membershipRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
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
}
