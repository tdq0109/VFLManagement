package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.FreezeDecisionRequest;
import vn.vfl.crm.dto.membership.FreezeRequest;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.freeze.BaoLuuSql;
import vn.vfl.crm.service.membership.freeze.FreezePolicy;
import vn.vfl.crm.service.membership.freeze.FreezePolicyProvider;
import vn.vfl.crm.service.membership.freeze.LuatBaoLuu;
import vn.vfl.crm.util.VersionCheck;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Bảo lưu (tạm khoá) gói và mở lại — MEM-05, MEM-06, PTP-10 (sửa đợt C, việc 19).
 *
 * <h2>Vòng đời</h2>
 * <ol>
 *   <li><b>Lập</b> ({@code PACKAGE_CHANGE_REQUEST}): chỉ tạo dòng {@code requested}; gói không đổi.</li>
 *   <li><b>Duyệt</b> ({@code PACKAGE_CHANGE_APPROVE}; Quản lý CLB được tự duyệt bảo lưu — ngoại lệ
 *       BR-29): kiểm lại luật, chặn khi còn lịch trong khoảng khoá ({@code FUTURE_BOOKINGS_EXIST},
 *       AC-041). Duyệt <b>KHÔNG</b> cộng ngày hết hạn.</li>
 *   <li><b>Bắt đầu khoá</b>: tới ngày bắt đầu (ngay lúc duyệt nếu bắt đầu hôm nay, còn lại do
 *       {@link MembershipFreezeJob}) gói {@code active → frozen}; gói PT cùng người khoá theo.</li>
 *   <li><b>Mở lại</b>: khách về sớm ({@code PACKAGE_RESUME}, Lễ tân) hoặc tới ngày kết thúc (job):
 *       gói {@code frozen → active}, ngày hết hạn cộng đúng số ngày THỰC khoá, ghi
 *       {@code membership_changes freeze_extension} (duy nhất theo {@code freeze_id} ⇒ không bao
 *       giờ cộng hai lần). Gói PT khoá theo được mở cùng lúc, cộng cùng số ngày.</li>
 * </ol>
 *
 * <h2>Vì sao cộng lúc mở lại chứ không cộng lúc duyệt</h2>
 * Bản trước cộng TRỌN số ngày dự kiến ngay lúc duyệt; khách về sớm thì gói giữ ngày không được
 * hưởng (sai AC-044) và không có đường trừ lại. Cộng lúc mở lại chỉ cần MỘT phép tính trên số ngày
 * đã khoá thật — không bao giờ phải đảo. Đổi lại, trong lúc khoá {@code valid_until} chưa được cộng;
 * vì vậy gói phải ở trạng thái {@code frozen} (job hết hạn chỉ quét {@code active}) — không còn
 * "khoá suy từ cửa sổ thời gian" như trước.
 *
 * <h2>Phí tạm khoá (ORD-06, AC-043, đợt E)</h2>
 * Duyệt xong thì lập đơn phí tạm khoá (sản phẩm Phí dịch vụ loại "tạm khoá"). Gói chỉ bắt đầu khoá
 * khi đơn phí đã thu đủ ({@code FEE_NOT_PAID}): tới ngày mà phí chưa thu thì gói vẫn Đang hiệu lực;
 * thu đủ sau ngày bắt đầu thì khoá ngay lúc thu (ngày mở lại giữ nguyên). Công ty chưa khai sản
 * phẩm phí tạm khoá thì không thu phí.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipFreezeService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    static final String PERM_REQUEST = MaQuyenSrs.PACKAGE_CHANGE_REQUEST;
    static final String PERM_APPROVE = MaQuyenSrs.PACKAGE_CHANGE_APPROVE;
    static final String PERM_RESUME = MaQuyenSrs.PACKAGE_RESUME;

    /** Statuses that still occupy the window; a rejected or cancelled freeze does not. */
    private static final List<String> LIVE_STATUSES = List.of("requested", "approved");

    private final MembershipFreezeRepository freezeRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final UserRepository userRepository;
    private final FreezePolicyProvider freezePolicyProvider;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final MembershipDtoMapper mapper;
    private final BaoLuuSql sql;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;
    /** ORD-06 / AC-043: đơn phí tạm khoá; chưa thu đủ thì chưa khoá. */
    private final vn.vfl.crm.service.sales.PhiYeuCauService phi;

    // ═══════════════════════════════════════════════════════════════
    // Lập yêu cầu
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipFreezeResponse requestFreeze(Long membershipId, FreezeRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Membership membership = load(tenantId, membershipId);
        Long branchId = sellingBranchId(membership);
        permissionEvaluator.requirePermission(principal, PERM_REQUEST, branchId);

        // Replay: the same key returns the request it already created.
        if (req.getIdempotencyKey() != null && !req.getIdempotencyKey().isBlank()) {
            Optional<MembershipFreeze> existing = freezeRepository
                    .findByTenantIdAndMembershipIdAndIdempotencyReason(
                            tenantId, membershipId, idempotencyMarker(req.getIdempotencyKey()));
            if (existing.isPresent()) {
                return toResponse(principal, existing.get());
            }
        }

        if (!req.getFreezeTo().isAfter(req.getFreezeFrom())) {
            // ck_membership_freezes_1: ends_at > starts_at.
            throw new FieldValidationException("freezeTo", "Ngày kết thúc phải sau ngày bắt đầu");
        }

        // Serialize submissions for this package so two concurrent requests cannot both pass
        // the overlap / count checks.
        freezeRepository.lockMembershipFreezes(0x46525A45, membershipId);

        kiemLuat(tenantId, membership, req.getFreezeFrom(), req.getFreezeTo(), null, OffsetDateTime.now());

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User requestedBy = userRepository.getReferenceById(principal.getUserId());

        MembershipFreeze freeze = freezeRepository.save(MembershipFreeze.builder()
                .tenant(tenant)
                .membership(membership)
                .startsAt(req.getFreezeFrom())
                .endsAt(req.getFreezeTo())
                .requestedBy(requestedBy)
                .status("requested")
                .reason(withIdempotencyMarker(req.getReason(), req.getIdempotencyKey()))
                .build());

        // Lập yêu cầu KHÔNG đổi gì trên gói.
        auditService.log("MembershipFreeze", freeze.getId(), "REQUEST_FREEZE", null,
                Map.of("membershipId", String.valueOf(membershipId),
                        "startsAt", String.valueOf(req.getFreezeFrom()),
                        "endsAt", String.valueOf(req.getFreezeTo()),
                        "soNgay", String.valueOf(LuatBaoLuu.soNgay(req.getFreezeFrom(), req.getFreezeTo()))),
                branchId);

        return toResponse(principal, freeze);
    }

    /**
     * Luật MEM-05 / RV-T14 / RV-T15, dùng chung lúc lập và lúc duyệt (MEM-12: "lúc áp dụng kiểm tra
     * lại điều kiện").
     *
     * @param boQua bảo lưu đang được duyệt — không tự đếm chính nó hai lần
     */
    private void kiemLuat(Long tenantId, Membership membership, OffsetDateTime tu, OffsetDateTime den,
                          Long boQua, OffsetDateTime bayGio) {
        if (!"active".equals(membership.getStatus())) {
            throw new ProblemException(409,
                    "Chỉ tạm khoá gói Đang hiệu lực. Trạng thái hiện tại: " + membership.getStatus(),
                    null, "FREEZE_NOT_ALLOWED");
        }
        if (!LuatBaoLuu.khongLui(tu, bayGio)) {
            throw new ProblemException(400, "Không khoá lùi ngày: ngày bắt đầu khoá sớm nhất là hôm nay.",
                    Map.of("freezeFrom", List.of("Ngày bắt đầu khoá sớm nhất là hôm nay.")),
                    "FREEZE_NOT_ALLOWED");
        }
        long soNgay = LuatBaoLuu.soNgay(tu, den);
        if (soNgay < LuatBaoLuu.NGAY_TOI_THIEU_MOI_LAN || soNgay > LuatBaoLuu.NGAY_TOI_DA_MOI_LAN) {
            String msg = "Mỗi lần tạm khoá từ " + LuatBaoLuu.NGAY_TOI_THIEU_MOI_LAN + " đến "
                    + LuatBaoLuu.NGAY_TOI_DA_MOI_LAN + " ngày (yêu cầu: " + soNgay + " ngày).";
            throw new ProblemException(400, msg, Map.of("freezeTo", List.of(msg)), "FREEZE_NOT_ALLOWED");
        }
        Long orderId = membership.getOrderItem() != null && membership.getOrderItem().getOrder() != null
                ? membership.getOrderItem().getOrder().getId() : null;
        if (orderId != null && sql.coNoQuaHan(tenantId, orderId, bayGio)) {
            throw new ProblemException(409, "Khách đang có khoản nợ quá hạn — không tạm khoá được.",
                    null, "PAYMENT_OVERDUE");
        }

        List<MembershipFreeze> cacLan = freezeRepository.findByTenantIdAndMembershipId(
                tenantId, membership.getId()).stream()
                .filter(f -> LIVE_STATUSES.contains(f.getStatus()))
                .filter(f -> boQua == null || !boQua.equals(f.getId()))
                .toList();
        for (MembershipFreeze f : cacLan) {
            if (f.getStartsAt().isBefore(den) && f.getEndsAt().isAfter(tu)) {
                throw new StateConflictException("FREEZE_OVERLAP",
                        "Đã có yêu cầu tạm khoá khác trùng khoảng thời gian này");
            }
        }
        Optional<FreezePolicy> p04 = freezePolicyProvider.forTenant(tenantId);
        int soLanToiDa = LuatBaoLuu.soLanToiDa(membership, p04);
        int tongToiDa = LuatBaoLuu.tongNgayToiDa(membership, p04);
        /* Lần khoá đã dùng vẫn tính một lần dù mở sớm (MEM-06); số ngày tính vào tổng là số ngày
           thực (ends_at đã được kéo về lúc mở). Bảo lưu "theo" của gói PT không tính vào hạn mức
           riêng của gói PT: khách không tự xin nó. */
        List<MembershipFreeze> tinh = cacLan.stream().filter(f -> !laBaoLuuTheo(f)).toList();
        if (tinh.size() + 1 > soLanToiDa) {
            throw new ProblemException(409, "Gói đã dùng hết " + soLanToiDa + " lần tạm khoá.",
                    null, "FREEZE_LIMIT_EXCEEDED");
        }
        long daDung = tinh.stream().mapToLong(f -> LuatBaoLuu.soNgay(f.getStartsAt(), f.getEndsAt())).sum();
        if (daDung + soNgay > tongToiDa) {
            throw new ProblemException(409, "Tổng số ngày tạm khoá vượt " + tongToiDa + " ngày (đã dùng "
                    + daDung + ", xin thêm " + soNgay + ").", null, "FREEZE_LIMIT_EXCEEDED");
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Đọc
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<MembershipFreezeResponse> list(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        Membership membership = load(tenantId, membershipId);
        Long branchId = sellingBranchId(membership);
        if (!coQuyenXem(principal, branchId)) {
            permissionEvaluator.requirePermission(principal, PERM_REQUEST, branchId);
        }
        return freezeRepository.findByTenantIdAndMembershipId(tenantId, membershipId).stream()
                .sorted(Comparator.comparing(MembershipFreeze::getStartsAt).reversed())
                .map(f -> toResponse(principal, f))
                .toList();
    }

    @Transactional(readOnly = true)
    public MembershipFreezeResponse getById(Long freezeId) {
        TenantUserPrincipal principal = requirePrincipal();
        return toResponse(principal, loadFreeze(principal, freezeId, null));
    }

    // ═══════════════════════════════════════════════════════════════
    // Duyệt / từ chối / huỷ
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public MembershipFreezeResponse approve(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_APPROVE);
        Long tenantId = principal.getActiveTenantId();

        // Repeated approval is a no-op that returns the same row.
        if ("approved".equals(freeze.getStatus())) {
            if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("tam_khoa", freeze.getId());
            return toResponse(principal, freeze);
        }
        requireStatus(freeze, "requested", "Chỉ duyệt yêu cầu ở trạng thái requested");
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        Membership membership = membershipRepository
                .lockByTenantIdAndId(tenantId, freeze.getMembership().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", freeze.getMembership().getId()));
        OffsetDateTime bayGio = OffsetDateTime.now();
        /* Duyệt muộn một yêu cầu bắt đầu "hôm nay" của hôm qua thì ngày bắt đầu đã lùi — vẫn chặn
           khoá lùi ngày, khách cần lập lại với ngày mới. */
        kiemLuat(tenantId, membership, freeze.getStartsAt(), freeze.getEndsAt(), freeze.getId(), bayGio);
        long lich = demLichKhoa(tenantId, membership.getId(), freeze, freeze.getStartsAt(), freeze.getEndsAt());
        if (lich > 0) {
            throw new ProblemException(409, "Còn " + lich + " lịch PT/lớp trong thời gian khoá — huỷ hoặc dời "
                    + "(không trừ buổi) trước khi duyệt.", null, "FUTURE_BOOKINGS_EXIST");
        }

        freeze.setStatus("approved");
        freeze.setApprovedBy(userRepository.getReferenceById(principal.getUserId()));
        freeze.setApprovedAt(bayGio);
        freezeRepository.save(freeze);

        auditService.log("MembershipFreeze", freeze.getId(), "APPROVE_FREEZE", "requested",
                Map.of("status", "approved",
                        "soNgay", String.valueOf(LuatBaoLuu.soNgay(freeze.getStartsAt(), freeze.getEndsAt())),
                        "congNgay", "khi-mo-lai",
                        "reason", String.valueOf(command.getReason())),
                sellingBranchId(membership));

        phi.lapChoBaoLuu(tenantId, freeze, membership);

        // Bắt đầu hôm nay → khoá ngay (nếu phí đã thu đủ); bắt đầu tương lai → job khoá khi tới ngày.
        if (!freeze.getStartsAt().isAfter(bayGio) && phi.daThuDuBaoLuu(tenantId, freeze.getId())) {
            batDau(tenantId, freeze, membership, bayGio);
        }
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("tam_khoa", freeze.getId());
        return toResponse(principal, freeze);
    }

    @Transactional
    public MembershipFreezeResponse reject(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_APPROVE);
        if ("rejected".equals(freeze.getStatus())) {
            if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("tam_khoa", freeze.getId());
            return toResponse(principal, freeze);
        }
        requireStatus(freeze, "requested", "Chỉ từ chối yêu cầu ở trạng thái requested");
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        if (command.getReason() == null || command.getReason().isBlank()) {
            throw new FieldValidationException("reason", "Lý do là bắt buộc khi từ chối");
        }

        freeze.setStatus("rejected");
        freeze.setApprovedBy(userRepository.getReferenceById(principal.getUserId()));
        freeze.setApprovedAt(OffsetDateTime.now());
        freezeRepository.save(freeze);

        auditService.log("MembershipFreeze", freeze.getId(), "REJECT_FREEZE", "requested",
                Map.of("status", "rejected", "reason", command.getReason()),
                sellingBranchId(freeze.getMembership()));

        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("tam_khoa", freeze.getId());

        return toResponse(principal, freeze);
    }

    /**
     * Huỷ (rút) bảo lưu. Chờ duyệt: người lập huỷ được. Đã duyệt nhưng CHƯA bắt đầu khoá: người duyệt
     * huỷ được — chưa có gì để đảo, vì ngày chỉ được cộng lúc mở lại. Đã bắt đầu khoá thì không huỷ:
     * dùng "Mở lại" để kết thúc sớm (cộng đúng số ngày đã khoá).
     */
    @Transactional
    public MembershipFreezeResponse cancel(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        FreezeDecisionRequest command = req != null ? req : new FreezeDecisionRequest();

        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_REQUEST);
        if ("cancelled".equals(freeze.getStatus())) {
            return toResponse(principal, freeze);
        }
        VersionCheck.assertNotStale(freeze.getUpdatedAt(), command.getExpectedVersion());

        String previous = freeze.getStatus();
        if ("approved".equals(previous)) {
            permissionEvaluator.requirePermission(principal, PERM_APPROVE,
                    sellingBranchId(freeze.getMembership()));
            if (daBatDau(principal.getActiveTenantId(), freeze)) {
                throw new StateConflictException("FREEZE_NOT_CANCELLABLE",
                        "Gói đã bắt đầu tạm khoá — dùng Mở lại để kết thúc sớm.");
            }
        } else if (!"requested".equals(previous)) {
            throw new StateConflictException("FREEZE_NOT_CANCELLABLE",
                    "Không huỷ được yêu cầu ở trạng thái " + previous);
        }

        freeze.setStatus("cancelled");
        freezeRepository.save(freeze);

        auditService.log("MembershipFreeze", freeze.getId(), "CANCEL_FREEZE", previous,
                Map.of("status", "cancelled", "reason", String.valueOf(command.getReason())),
                sellingBranchId(freeze.getMembership()));

        return toResponse(principal, freeze);
    }

    // ═══════════════════════════════════════════════════════════════
    // Mở lại (MEM-06)
    // ═══════════════════════════════════════════════════════════════

    /** Khách quay lại sớm: Lễ tân mở lại ngay ({@code PACKAGE_RESUME}). */
    @Transactional
    public MembershipFreezeResponse resume(Long freezeId, FreezeDecisionRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        MembershipFreeze freeze = loadFreeze(principal, freezeId, PERM_RESUME);

        if (laBaoLuuTheo(freeze)) {
            throw new ProblemException(409, "Gói PT này khoá theo gói hội viên — mở lại gói hội viên.",
                    null, "RESUME_NOT_ALLOWED");
        }
        Membership membership = membershipRepository
                .lockByTenantIdAndId(tenantId, freeze.getMembership().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Membership", freeze.getMembership().getId()));
        /* Chống chạy lặp (MEM-06): gói đã Đang hiệu lực / bảo lưu đã mở thì KHÔNG cộng lần hai. */
        if (!"frozen".equals(membership.getStatus()) || !"approved".equals(freeze.getStatus())
                || membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, freeze.getId())) {
            throw new ProblemException(409, "Gói không ở trạng thái Tạm khoá theo bảo lưu này — không mở lại được.",
                    null, "RESUME_NOT_ALLOWED");
        }
        OffsetDateTime bayGio = OffsetDateTime.now();
        if (freeze.getStartsAt().isAfter(bayGio)) {
            throw new ProblemException(409, "Bảo lưu chưa bắt đầu.", null, "RESUME_NOT_ALLOWED");
        }
        moLai(tenantId, freeze, membership, bayGio, principal.getUserId(), "mo-som");
        return toResponse(principal, freeze);
    }

    /**
     * Lượt quét (job {@link MembershipFreezeJob}): bắt đầu khoá các bảo lưu đã tới ngày và tự mở
     * lại các bảo lưu đã hết khoảng khoá. Mỗi tenant một transaction; không có người đăng nhập.
     *
     * @return {@code [số gói bắt đầu khoá, số gói mở lại]}
     */
    /* Không @Transactional: chạy trong transaction REQUIRES_NEW do job mở (xem job — TenantContextAspect). */
    public int[] quetDenHan(Long tenantId, OffsetDateTime tai) {
        sql.datTenant(tenantId);
        OffsetDateTime bayGio = tai != null ? tai : OffsetDateTime.now();
        int batDau = 0;
        int moLai = 0;
        for (Long id : sql.baoLuuToiNgayMoLai(tenantId, bayGio)) {
            MembershipFreeze f = freezeRepository.findByTenantIdAndId(tenantId, id).orElse(null);
            if (f == null) {
                continue;
            }
            Membership m = membershipRepository.lockByTenantIdAndId(tenantId, f.getMembership().getId()).orElse(null);
            if (m == null || !"frozen".equals(m.getStatus())) {
                continue;
            }
            // Tới ngày: mốc mở = ends_at — số ngày cộng đúng bằng khoảng đã duyệt.
            moLai(tenantId, f, m, f.getEndsAt(), null, "tu-dong");
            moLai++;
        }
        for (Long id : sql.baoLuuToiNgayBatDau(tenantId, bayGio)) {
            MembershipFreeze f = freezeRepository.findByTenantIdAndId(tenantId, id).orElse(null);
            if (f == null) {
                continue;
            }
            Membership m = membershipRepository.lockByTenantIdAndId(tenantId, f.getMembership().getId()).orElse(null);
            if (m == null || !"active".equals(m.getStatus())) {
                continue;
            }
            if (!phi.daThuDuBaoLuu(tenantId, f.getId())) {
                // AC-043: phí tạm khoá chưa thu đủ → gói vẫn Đang hiệu lực (FEE_NOT_PAID).
                continue;
            }
            long lich = demLichKhoa(tenantId, m.getId(), f, bayGio, f.getEndsAt());
            if (lich > 0) {
                /* AC-041: còn lịch (đặt sau khi duyệt) → chưa khoá; lượt sau thử lại khi lịch đã xử lý. */
                log.warn("Bảo lưu {} chưa khoá được gói {}: còn {} lịch trong khoảng khoá", id, m.getId(), lich);
                continue;
            }
            batDau(tenantId, f, m, bayGio);
            batDau++;
        }
        if (batDau + moLai > 0) {
            log.info("Bảo lưu (tenant {}): {} gói bắt đầu khoá, {} gói mở lại", tenantId, batDau, moLai);
        }
        return new int[]{batDau, moLai};
    }

    /**
     * Đơn phí tạm khoá vừa thu đủ: tới ngày bắt đầu rồi thì khoá ngay, trong cùng giao dịch thu tiền.
     * Chưa tới ngày thì để job khoá đúng ngày.
     */
    @org.springframework.context.event.EventListener
    @Transactional
    public void khiDonPhiThuDu(vn.vfl.crm.service.sales.DonKhongHopDongService.DonDaThuDu ev) {
        Long freezeId = phi.baoLuuCuaDon(ev.tenantId(), ev.orderId());
        if (freezeId == null) return;
        MembershipFreeze f = freezeRepository.findByTenantIdAndId(ev.tenantId(), freezeId).orElse(null);
        if (f == null || !"approved".equals(f.getStatus())) return;
        OffsetDateTime bayGio = OffsetDateTime.now();
        if (f.getStartsAt().isAfter(bayGio) || !f.getEndsAt().isAfter(bayGio)) return;
        Membership m = membershipRepository.lockByTenantIdAndId(ev.tenantId(), f.getMembership().getId()).orElse(null);
        if (m == null || !"active".equals(m.getStatus())) return;
        if (demLichKhoa(ev.tenantId(), m.getId(), f, bayGio, f.getEndsAt()) > 0) return;
        batDau(ev.tenantId(), f, m, bayGio);
    }

    /**
     * Contract import (sheet "DOANH SỐ", 15/12/2026): a freeze that was agreed on paper, recorded as approved on
     * its own dates. A freeze already over is started and reopened at once (the package gets its days back); one
     * running now freezes the package; one in the future waits for the job. The live rules (no backdating, the
     * limits of P04, future bookings) are for new requests and do not apply to what already happened; an overlap
     * with another freeze of the package is still refused. The sheet's fee order, if given, becomes this
     * freeze's fee so the job sees it paid.
     */
    @Transactional
    public MembershipFreeze recordFromImport(Long membershipId, OffsetDateTime from, OffsetDateTime to,
                                             Long feeOrderId, String note) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        if (!to.isAfter(from)) {
            throw new ProblemException(400, "Ngày kết thúc bảo lưu phải sau ngày bắt đầu.", null, "IMPORT_FREEZE_DATES");
        }
        Membership membership = membershipRepository.lockByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        if (!"active".equals(membership.getStatus())) {
            throw new ProblemException(409, "Gói " + membership.getMembershipNo() + " đang " + membership.getStatus()
                    + " — chỉ bảo lưu được gói Đang hiệu lực.", null, "FREEZE_NOT_ALLOWED");
        }
        freezeRepository.lockMembershipFreezes(0x46525A45, membershipId);
        boolean overlap = freezeRepository.findByTenantIdAndMembershipId(tenantId, membershipId).stream()
                .filter(f -> LIVE_STATUSES.contains(f.getStatus()))
                .anyMatch(f -> f.getStartsAt().isBefore(to) && f.getEndsAt().isAfter(from));
        if (overlap) {
            throw new StateConflictException("FREEZE_OVERLAP", "Gói đã có bảo lưu trùng khoảng thời gian này");
        }
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User actor = userRepository.getReferenceById(principal.getUserId());
        MembershipFreeze freeze = freezeRepository.save(MembershipFreeze.builder()
                .tenant(tenant)
                .membership(membership)
                .startsAt(from)
                .endsAt(to)
                .requestedBy(actor)
                .approvedBy(actor)
                .approvedAt(from.isAfter(OffsetDateTime.now()) ? OffsetDateTime.now() : from)
                .status("approved")
                .reason(note)
                .build());
        if (feeOrderId != null) {
            em.createNativeQuery("update orders set membership_freeze_id = :f where tenant_id = :t and id = :o"
                            + " and order_kind = 'service_fee'")
                    .setParameter("f", freeze.getId()).setParameter("t", tenantId).setParameter("o", feeOrderId)
                    .executeUpdate();
        }
        auditService.log("MembershipFreeze", freeze.getId(), "IMPORT_FREEZE", null,
                Map.of("membershipId", String.valueOf(membershipId), "startsAt", String.valueOf(from),
                        "endsAt", String.valueOf(to), "source", "contract_import"),
                sellingBranchId(membership));
        OffsetDateTime now = OffsetDateTime.now();
        if (!from.isAfter(now)) {
            batDau(tenantId, freeze, membership, from);
            if (!to.isAfter(now)) {
                moLai(tenantId, freeze, membership, to, principal.getUserId(), "nhap-tu-sheet");
            }
        }
        return freeze;
    }

    // ═══════════════════════════════════════════════════════════════
    // Chuyển trạng thái
    // ═══════════════════════════════════════════════════════════════

    /** Gói {@code active → frozen}; gói PT cùng người khoá theo cùng khoảng (PTP-10). */
    private void batDau(Long tenantId, MembershipFreeze freeze, Membership membership, OffsetDateTime luc) {
        membership.setStatus("frozen");
        membershipRepository.save(membership);
        ghiAudit(tenantId, "Membership", membership.getId(), "FREEZE_START",
                Map.of("status", "active"),
                Map.of("status", "frozen", "freezeId", String.valueOf(freeze.getId()),
                        "startsAt", String.valueOf(freeze.getStartsAt()), "endsAt", String.valueOf(freeze.getEndsAt())),
                sellingBranchId(membership));

        if (laBaoLuuTheo(freeze)) {
            return;
        }
        for (Long ptId : sql.goiPtCungNguoi(tenantId, membership.getId())) {
            Membership pt = membershipRepository.lockByTenantIdAndId(tenantId, ptId).orElse(null);
            if (pt == null || !"active".equals(pt.getStatus())) {
                continue;
            }
            MembershipFreeze theo = freezeRepository.save(MembershipFreeze.builder()
                    .tenant(freeze.getTenant())
                    .membership(pt)
                    .startsAt(freeze.getStartsAt())
                    .endsAt(freeze.getEndsAt())
                    .requestedBy(freeze.getRequestedBy())
                    .approvedBy(freeze.getApprovedBy())
                    .approvedAt(luc)
                    .status("approved")
                    .reason(BaoLuuSql.dauTheo(freeze.getId()) + " Khoá theo tạm khoá gói "
                            + membership.getMembershipNo() + " (không thu thêm phí)")
                    .build());
            pt.setStatus("frozen");
            membershipRepository.save(pt);
            ghiAudit(tenantId, "Membership", pt.getId(), "FREEZE_START",
                    Map.of("status", "active"),
                    Map.of("status", "frozen", "freezeId", String.valueOf(theo.getId()),
                            "theoBaoLuu", String.valueOf(freeze.getId())),
                    sellingBranchId(pt));
        }
    }

    /**
     * Gói {@code frozen → active}, cộng số ngày THỰC khoá vào ngày hết hạn (MEM-04, MEM-06).
     *
     * @param luc mốc mở: lúc bấm (mở sớm) hoặc {@code ends_at} (tự mở)
     */
    private void moLai(Long tenantId, MembershipFreeze freeze, Membership membership, OffsetDateTime luc,
                       Long actorId, String cach) {
        if (luc.isBefore(freeze.getEndsAt())) {
            // Mở sớm: khoảng lưu lại = khoảng đã khoá thật (ck: ends_at > starts_at).
            freeze.setEndsAt(luc.isAfter(freeze.getStartsAt()) ? luc : freeze.getStartsAt().plusSeconds(1));
            freezeRepository.save(freeze);
        }
        long soNgay = LuatBaoLuu.soNgay(freeze.getStartsAt(), freeze.getEndsAt());
        OffsetDateTime hanCu = membership.getValidUntil();
        OffsetDateTime hanMoi = hanCu;
        /* Bảo lưu duyệt theo luật CŨ đã cộng bù lúc duyệt (có sẵn dòng freeze_extension): chỉ mở
           lại, không cộng nữa. */
        boolean daCong = membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, freeze.getId());
        if (!daCong && hanCu != null) {
            hanMoi = hanCu.plusDays(soNgay);
            Long nguoiDuyet = freeze.getApprovedBy() != null ? freeze.getApprovedBy().getId() : actorId;
            membershipChangeRepository.save(MembershipChange.builder()
                    .tenant(freeze.getTenant())
                    .membership(membership)
                    .changeType("freeze_extension")
                    .freeze(freeze)
                    .oldValidUntil(hanCu)
                    .newValidUntil(hanMoi)
                    .bonusDays((int) soNgay)
                    .bonusMonths(0)
                    .reason("Cộng " + soNgay + " ngày thực tạm khoá #" + freeze.getId()
                            + ("mo-som".equals(cach) ? " (mở sớm)" : " (tới ngày mở)"))
                    .approvedBy(userRepository.getReferenceById(nguoiDuyet))
                    .appliedAt(OffsetDateTime.now())
                    .idempotencyKey("freeze-ext:" + freeze.getId())
                    .build());
            membership.setValidUntil(hanMoi);
        }
        membership.setStatus("active");
        membershipRepository.save(membership);
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("status", "active");
        sau.put("freezeId", String.valueOf(freeze.getId()));
        sau.put("cach", cach);
        sau.put("soNgayThuc", soNgay);
        sau.put("validUntil", String.valueOf(hanMoi));
        sau.put("daCongTruoc", daCong);
        ghiAudit(tenantId, "Membership", membership.getId(), "FREEZE_RESUME",
                Map.of("status", "frozen", "validUntil", String.valueOf(hanCu)), sau, sellingBranchId(membership));

        if (laBaoLuuTheo(freeze)) {
            return;
        }
        // Gói PT khoá theo: mở cùng lúc, lùi hạn cùng số ngày thực (PTP-10).
        for (Long theoId : sql.baoLuuTheo(tenantId, freeze.getId())) {
            MembershipFreeze theo = freezeRepository.findByTenantIdAndId(tenantId, theoId).orElse(null);
            if (theo == null || membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, theoId)) {
                continue;
            }
            Membership pt = membershipRepository.lockByTenantIdAndId(tenantId, theo.getMembership().getId()).orElse(null);
            if (pt == null || !"frozen".equals(pt.getStatus())) {
                continue;
            }
            moLai(tenantId, theo, pt, luc, actorId, cach);
        }
    }

    /**
     * Lịch còn sống trong khoảng khoá của gói VÀ của các gói PT sẽ khoá theo (PTP-10: "lịch trong
     * thời gian khoá đã được xử lý" — lịch PT nằm trên gói PT, không trên gói hội viên).
     */
    private long demLichKhoa(Long tenantId, Long membershipId, MembershipFreeze freeze,
                             OffsetDateTime tu, OffsetDateTime den) {
        long n = sql.demLichTrongKhoang(tenantId, membershipId, tu, den);
        if (!laBaoLuuTheo(freeze)) {
            for (Long pt : sql.goiPtCungNguoi(tenantId, membershipId)) {
                n += sql.demLichTrongKhoang(tenantId, pt, tu, den);
            }
        }
        return n;
    }

    /** Có người đăng nhập thì ghi theo người; job thì ghi "hệ thống". */
    private void ghiAudit(Long tenantId, String loai, Long id, String hanhDong, Object truoc, Object sau,
                          Long branchId) {
        /* TenantContext.getCurrentPrincipal() NÉM lỗi khi không có người đăng nhập — luồng job phải
           hỏi thẳng SecurityContext. */
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof TenantUserPrincipal) {
            auditService.log(loai, id, hanhDong, truoc, sau, branchId);
        } else {
            auditService.logHeThong(tenantId, loai, id, hanhDong, truoc, sau);
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private MembershipFreezeResponse toResponse(TenantUserPrincipal principal, MembershipFreeze f) {
        MembershipFreezeResponse r = mapper.toResponse(f);
        Long tenantId = principal.getActiveTenantId();
        boolean daMo = "approved".equals(f.getStatus())
                && membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, f.getId());
        boolean dangKhoa = "approved".equals(f.getStatus()) && !daMo
                && "frozen".equals(f.getMembership().getStatus())
                && !f.getStartsAt().isAfter(OffsetDateTime.now());
        String tt = switch (f.getStatus()) {
            case "requested" -> "cho-duyet";
            case "rejected" -> "tu-choi";
            case "cancelled" -> "da-huy";
            default -> daMo ? "da-mo-lai" : dangKhoa ? "dang-khoa" : "cho-bat-dau";
        };
        r.setTrangThaiBaoLuu(tt);
        r.setSoNgay(LuatBaoLuu.soNgay(f.getStartsAt(), f.getEndsAt()));
        r.setTheoBaoLuuId(theoId(f));
        r.setMoLaiDuoc(dangKhoa && !laBaoLuuTheo(f)
                && permissionEvaluator.hasPermission(principal, PERM_RESUME, sellingBranchId(f.getMembership())));
        r.setDuyetDuoc("requested".equals(f.getStatus())
                && permissionEvaluator.hasPermission(principal, PERM_APPROVE, sellingBranchId(f.getMembership())));
        phi.donPhiCuaBaoLuu(tenantId, f.getId()).ifPresent(o -> {
            r.setFeeOrderId(String.valueOf(o.getId()));
            r.setFeeOrderNo(o.getOrderNo());
            r.setFeeTotal(phi.tongPhaiThu(o.getId()));
            r.setFeeOutstanding(phi.tongPhaiThu(o.getId()).subtract(phi.daThu(o.getId())).max(java.math.BigDecimal.ZERO));
        });
        return r;
    }

    private boolean daBatDau(Long tenantId, MembershipFreeze f) {
        return !f.getStartsAt().isAfter(OffsetDateTime.now())
                && ("frozen".equals(f.getMembership().getStatus())
                    || membershipChangeRepository.existsByTenantIdAndFreezeId(tenantId, f.getId()));
    }

    static boolean laBaoLuuTheo(MembershipFreeze f) {
        return f.getReason() != null && f.getReason().startsWith("[theo:#");
    }

    private static String theoId(MembershipFreeze f) {
        if (!laBaoLuuTheo(f)) {
            return null;
        }
        int het = f.getReason().indexOf(']');
        return het > 7 ? f.getReason().substring(7, het) : null;
    }

    private boolean coQuyenXem(TenantUserPrincipal principal, Long branchId) {
        return permissionEvaluator.hasPermission(principal, PERM_REQUEST, branchId)
                || permissionEvaluator.hasPermission(principal, PERM_APPROVE, branchId)
                || permissionEvaluator.hasPermission(principal, PERM_RESUME, branchId);
    }

    /** @param permission null = quyền xem (lập / duyệt / mở lại) */
    private MembershipFreeze loadFreeze(TenantUserPrincipal principal, Long freezeId, String permission) {
        Long tenantId = principal.getActiveTenantId();
        MembershipFreeze freeze = freezeRepository.findByTenantIdAndId(tenantId, freezeId)
                .orElseThrow(() -> new ResourceNotFoundException("MembershipFreeze", freezeId));
        Long branchId = sellingBranchId(freeze.getMembership());
        if (!coQuyenXem(principal, branchId)) {
            // Out of scope reads as not found, so the endpoint does not confirm it exists.
            throw new ResourceNotFoundException("MembershipFreeze", freezeId);
        }
        if (permission != null) {
            permissionEvaluator.requirePermission(principal, permission, branchId);
        }
        return freeze;
    }

    private Membership load(Long tenantId, Long membershipId) {
        return membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
    }

    private static void requireStatus(MembershipFreeze freeze, String expected, String message) {
        if (!expected.equals(freeze.getStatus())) {
            throw new StateConflictException("FREEZE_WRONG_STATE",
                    message + ". Hiện tại: " + freeze.getStatus());
        }
    }

    /**
     * {@code membership_freezes} has no idempotency_key column, so the key is carried in the
     * reason text as a marker.
     */
    private static String idempotencyMarker(String key) {
        return "[key:" + key + "]";
    }

    private static String withIdempotencyMarker(String reason, String key) {
        return (key == null || key.isBlank()) ? reason : reason + " " + idempotencyMarker(key);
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
}
