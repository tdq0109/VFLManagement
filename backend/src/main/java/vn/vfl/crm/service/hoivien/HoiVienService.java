package vn.vfl.crm.service.hoivien;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hoivien.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.service.hoivien.policy.MemberCreationPolicy;
import vn.vfl.crm.service.hoivien.policy.MemberCreationPolicyProvider;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.util.VersionCheck;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Member profile service (BE-03) — the hồ sơ hội viên, not the membership package.
 *
 * <p>Every read and write resolves the caller's branch scope first; see
 * {@link MemberScopeResolver}. Contact fields are masked in the service, not in the FE.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HoiVienService {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    private final MemberRepository memberRepository;
    private final CustomerRepository customerRepository;
    private final BranchRepository branchRepository;
    private final MemberScopeResolver scopeResolver;
    private final MemberContactMasker contactMasker;
    private final AuditService auditService;
    private final MemberProvisioningService memberProvisioningService;
    private final MemberCreationPolicyProvider memberCreationPolicyProvider;
    private final vn.vfl.crm.repository.MembershipRepository membershipRepository;
    private final HoiVienBoSungQuery boSungQuery;
    private final HoiVienTakeCareService takeCareService;

    // ═══════════════════════════════════════════════════════════════
    // Read
    // ═══════════════════════════════════════════════════════════════

    /** Bộ lọc thêm của màn Hội viên (04/11/2026). Mọi trường đều tuỳ chọn. */
    public record BoLoc(String goi, String loaiGoi, java.time.LocalDate thamGiaTu, java.time.LocalDate thamGiaDen) {
        public static final BoLoc TRONG = new BoLoc(null, null, null, null);
    }

    /** Tình trạng gói hợp lệ cho bộ lọc {@code goi}. */
    static final Set<String> TINH_TRANG_GOI =
            Set.of("dang-dung", "bao-luu", "cho-kich-hoat", "sap-het-han", "het-buoi", "chua-co-goi");
    /** Loại gói trên dây → {@code products.product_type}. */
    static final Map<String, String> LOAI_GOI = Map.of("hoi-vien", "membership", "pt", "pt_package");
    /** "Sắp hết hạn" = gói đang dùng hết hạn trong số ngày này. */
    static final int SAP_HET_HAN_NGAY = 30;
    private static final java.time.ZoneId MUI_GIO = java.time.ZoneId.of("Asia/Ho_Chi_Minh");

    @Transactional(readOnly = true)
    public HoiVienPageResponse list(String search, String feStatus, String locationId,
                                    int page, int pageSize) {
        return list(search, feStatus, locationId, BoLoc.TRONG, page, pageSize);
    }

    @Transactional(readOnly = true)
    public HoiVienPageResponse list(String search, String feStatus, String locationId, BoLoc boLoc,
                                    int page, int pageSize) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Long requestedBranchId = parseBranchId(locationId);
        // Also applies when locationId is absent: an unscoped list would leak counts.
        Optional<Set<Long>> branchFilter =
                scopeResolver.resolveListFilter(principal, MemberScopeResolver.PERM_VIEW, requestedBranchId);

        String dbStatus = null;
        if (feStatus != null && !feStatus.isBlank()) {
            dbStatus = MemberStatus.fromFeSlug(feStatus)
                    .orElseThrow(() -> fieldError("status",
                            "Trạng thái không hợp lệ. Giá trị hợp lệ: " + MemberStatus.acceptedFeSlugs()))
                    .dbValue();
        }

        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, pageSize), 200);
        Pageable pageable = PageRequest.of(safePage - 1, safeSize);

        BoLoc loc = boLoc != null ? boLoc : BoLoc.TRONG;
        String goi = blankToNull(loc.goi());
        if (goi != null && !TINH_TRANG_GOI.contains(goi)) {
            throw fieldError("goi", "Tình trạng gói không hợp lệ. Giá trị hợp lệ: " + new java.util.TreeSet<>(TINH_TRANG_GOI));
        }
        String loaiGoiFe = blankToNull(loc.loaiGoi());
        String loaiGoi = loaiGoiFe == null ? null : LOAI_GOI.get(loaiGoiFe);
        if (loaiGoiFe != null && loaiGoi == null) {
            throw fieldError("loaiGoi", "Loại gói không hợp lệ. Giá trị hợp lệ: hoi-vien, pt");
        }
        if (loc.thamGiaTu() != null && loc.thamGiaDen() != null && loc.thamGiaDen().isBefore(loc.thamGiaTu())) {
            throw fieldError("thamGiaDen", "Ngày đến phải sau hoặc bằng ngày từ");
        }
        OffsetDateTime bayGio = OffsetDateTime.now(MUI_GIO);
        OffsetDateTime tu = loc.thamGiaTu() == null ? MemberRepository.MOC_DAU
                : loc.thamGiaTu().atStartOfDay(MUI_GIO).toOffsetDateTime();
        OffsetDateTime den = loc.thamGiaDen() == null ? MemberRepository.MOC_CUOI
                : loc.thamGiaDen().plusDays(1).atStartOfDay(MUI_GIO).toOffsetDateTime();

        Page<Member> result = memberRepository.search(
                tenantId,
                (search != null && !search.isBlank()) ? search.trim() : null,
                dbStatus,
                branchFilter.orElse(null),
                goi,
                loaiGoi,
                bayGio,
                bayGio.plusDays(SAP_HET_HAN_NGAY),
                tu,
                den,
                pageable);

        // One query for the whole page rather than one per row.
        Set<Long> holders = holdersOf(tenantId, result.getContent().stream()
                .map(m -> m.getCustomer().getId())
                .toList());

        Map<Long, HoiVienBoSungQuery.BoSung> boSung = boSungQuery.cho(tenantId,
                result.getContent().stream().map(Member::getId).toList(), bayGio);

        List<HoiVienResponse> items = result.getContent().stream()
                .map(m -> toResponse(m, principal, holders,
                        boSung.getOrDefault(m.getId(), HoiVienBoSungQuery.BoSung.TRONG)))
                .toList();

        return HoiVienPageResponse.builder()
                .items(items)
                .page(safePage)
                .pageSize(safeSize)
                .total(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .build();
    }

    @Transactional(readOnly = true)
    public HoiVienResponse getById(Long id) {
        TenantUserPrincipal principal = requirePrincipal();
        Member member = loadInScope(principal, id, MemberScopeResolver.PERM_VIEW);
        HoiVienResponse r = toResponse(member, principal);
        r.setTakeCareDuocGhi(takeCareService.duocGhi(principal, member));
        r.setTakeCareQuanLy(takeCareService.quanLy(principal, member));
        return r;
    }

    // ═══════════════════════════════════════════════════════════════
    // Write
    // ═══════════════════════════════════════════════════════════════

    /**
     * Manual member creation — the P01 path.
     *
     * <p>P01 (may a member be created by hand, outside a grant?) is <strong>still not
     * decided</strong>. This is an interim opening, switched on per tenant through
     * {@code tenants.settings}; with no setting it refuses exactly as before. See
     * {@link MemberCreationPolicyProvider} for the shape, and for why this is a switch rather
     * than a deleted guard.
     *
     * <p>Two ways in:
     * <ul>
     *   <li><b>Existing customer</b> ({@code customerId} set) — preferred, and cannot mint a
     *       duplicate person.</li>
     *   <li><b>New customer</b> — only when {@code allowNewCustomer} is on. This is the path
     *       that went wrong before BE-03: the old implementation created a fresh customer on
     *       <em>every</em> call, so one person became several customers with separate
     *       histories. Here the customer is created once, then the member is provisioned from
     *       it through the same locked path a grant uses.</li>
     * </ul>
     *
     * <p>The member is created with <b>no package</b>. That is not a status: {@code
     * ck_members_1} allows only active/blocked/archived, so "chưa có gói" is derived from
     * having zero memberships and reported separately. Inventing a fourth status would mean
     * breaking that constraint.
     */
    @Transactional
    public HoiVienResponse create(HoiVienCreateRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        MemberCreationPolicy policy = memberCreationPolicyProvider.forTenant(tenantId)
                .filter(MemberCreationPolicy::allowed)
                .orElseThrow(() -> new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Tạo hồ sơ hội viên thủ công chưa được mở: chính sách P01 chưa được duyệt. "
                                + "Hội viên được tạo khi cấp gói cho một khách hàng đã có."));

        Long branchId = parseBranchId(req.getLocationId());
        if (branchId == null) {
            throw fieldError("locationId", "Chi nhánh không hợp lệ");
        }
        Branch homeBranch = branchRepository.findById(branchId)
                .filter(b -> b.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> fieldError("locationId",
                        "Chi nhánh không tồn tại hoặc không được phép"));
        // Creating into a branch the caller cannot write to would put the record out of reach.
        scopeResolver.requireBranchInScope(principal, branchId, MemberScopeResolver.PERM_MANAGE);

        Customer customer = (req.getCustomerId() != null && !req.getCustomerId().isBlank())
                ? existingCustomer(tenantId, req.getCustomerId())
                : newCustomer(tenantId, policy, req);

        // A create that quietly returned the existing profile would look like it had made a
        // second one. Say so instead.
        memberRepository.findByTenantIdAndCustomerId(tenantId, customer.getId())
                .ifPresent(existing -> {
                    throw new StateConflictException("MEMBER_ALREADY_EXISTS",
                            "Khách hàng này đã có hồ sơ hội viên " + existing.getMemberCode());
                });

        Member member = memberProvisioningService.ensureMemberForCustomer(customer.getId(), branchId);

        String notes = blankToNull(req.getGhiChu());
        if (notes != null) {
            member.setNotes(notes);
            member = memberRepository.save(member);
        }

        auditService.log("Member", member.getId(), "CREATE_MANUAL", null,
                Map.of("customerId", String.valueOf(customer.getId()),
                        "homeBranchId", String.valueOf(branchId),
                        "newCustomer", String.valueOf(req.getCustomerId() == null)),
                branchId);

        log.debug("Manual member {} created for customer {}", member.getId(), customer.getId());
        return toResponse(member, principal);
    }

    private Customer existingCustomer(Long tenantId, String rawId) {
        long customerId;
        try {
            customerId = Long.parseLong(rawId.trim());
        } catch (NumberFormatException e) {
            throw fieldError("customerId", "Mã khách hàng không hợp lệ");
        }
        // Out of tenant reads as not found: existence is tenant-scoped information.
        return customerRepository.findByTenantIdAndId(tenantId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
    }

    private Customer newCustomer(Long tenantId, MemberCreationPolicy policy,
                                 HoiVienCreateRequest req) {
        if (!policy.allowNewCustomer()) {
            throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                    "Chỉ được tạo hội viên từ khách hàng đã có. "
                            + "Tạo khách hàng mới cùng lúc chưa được mở cho đơn vị này.");
        }
        if (req.getHoTen() == null || req.getHoTen().isBlank()) {
            throw fieldError("hoTen", "Họ tên là bắt buộc khi tạo khách hàng mới");
        }
        if (req.getSoDienThoai() == null || req.getSoDienThoai().isBlank()) {
            throw fieldError("soDienThoai", "Số điện thoại là bắt buộc khi tạo khách hàng mới");
        }
        LocalDate dateOfBirth = parseDateOfBirth(req.getNgaySinh());

        vn.vfl.crm.entity.tenant.Tenant tenantRef = new vn.vfl.crm.entity.tenant.Tenant();
        tenantRef.setId(tenantId);

        Customer customer = new Customer();
        customer.setTenant(tenantRef);
        customer.setCustomerCode(nextCustomerCode(tenantId));
        customer.setFullName(req.getHoTen().trim());
        customer.setPhone(req.getSoDienThoai().trim());
        customer.setEmail(blankToNull(req.getEmail()));
        customer.setGender(blankToNull(req.getGioiTinh()));
        customer.setDateOfBirth(dateOfBirth);
        return customerRepository.save(customer);
    }

    /**
     * Next customer code for the tenant.
     *
     * <p>Deliberately does not deduplicate on phone: two people may share one number (a parent
     * and a child, a household), which is why {@code customers.phone} carries no unique index.
     * Whoever creates a customer checks the list first — that is what the search is for.
     */
    private String nextCustomerCode(Long tenantId) {
        Integer max = customerRepository.findMaxCustomerCodeSequence(tenantId);
        int next = (max == null ? 0 : max) + 1;
        return String.format("HV%04d", next);
    }

    @Transactional
    public HoiVienResponse update(Long id, HoiVienUpdateRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Member member = loadInScope(principal, id, MemberScopeResolver.PERM_MANAGE);

        // Parse before mutating: an invalid date must fail the request, not blank the column.
        LocalDate dateOfBirth = parseDateOfBirth(req.getNgaySinh());
        Long targetBranchId = parseBranchId(req.getLocationId());
        if (targetBranchId == null) {
            throw fieldError("locationId", "Chi nhánh không hợp lệ");
        }
        Branch targetBranch = branchRepository.findById(targetBranchId)
                .filter(b -> b.getTenant().getId().equals(principal.getActiveTenantId()))
                .orElseThrow(() -> fieldError("locationId", "Chi nhánh không tồn tại hoặc không được phép"));
        // Moving a member into a branch the caller cannot write to would place it out of reach.
        scopeResolver.requireBranchInScope(principal, targetBranchId, MemberScopeResolver.PERM_MANAGE);

        Customer customer = member.getCustomer();
        Map<String, Object> before = snapshot(member, customer);

        /* SYS-15 (QĐ7): hồ sơ khách là nguồn định danh — sửa từ màn hội viên cũng ghi vào hồ sơ khách
           theo ĐÚNG luật SYS-06 của màn khách hàng (lý do khi đổi giá trị đang có; họ tên khoá sau
           hợp đồng ký → yêu cầu chờ duyệt). Hồ sơ hội viên không giữ bản sao định danh nên hai bên
           luôn khớp trong cùng giao dịch. */
        String phoneMoi = vn.vfl.crm.service.customer.HoSoKhachService.chuanHoaSdt(req.getSoDienThoai());
        Map<String, Object[]> doi = new LinkedHashMap<>();
        doi.put("SĐT", new Object[]{customer.getPhone(), phoneMoi});
        doi.put("email", new Object[]{customer.getEmail(), blankToNull(req.getEmail())});
        doi.put("ngày sinh", new Object[]{customer.getDateOfBirth(), dateOfBirth});
        vn.vfl.crm.service.customer.HoSoKhachService.kiemTraLyDo(doi, req.getLyDo(), "lyDo");
        hoSoKhach.doiHoTen(customer, req.getHoTen(), req.getLyDo(), "lyDo");

        // Whitelist — nothing outside these fields is writable through this endpoint.
        customer.setPhone(phoneMoi);
        customer.setEmail(blankToNull(req.getEmail()));
        customer.setGender(blankToNull(req.getGioiTinh()));
        customer.setDateOfBirth(dateOfBirth);
        customerRepository.save(customer);

        member.setHomeBranch(targetBranch);
        member.setNotes(blankToNull(req.getGhiChu()));
        memberRepository.save(member);

        Map<String, Object> sauSua = new LinkedHashMap<>(snapshot(member, customer));
        if (req.getLyDo() != null && !req.getLyDo().isBlank()) sauSua.put("reason", req.getLyDo().trim());
        sauSua.put("nguon", "man-hoi-vien");
        auditService.log("Member", member.getId(), "UPDATE_PROFILE", before, sauSua, targetBranchId);

        return toResponse(member, principal);
    }

    /**
     * Block / archive / reactivate a member profile.
     *
     * <p>Only the profile changes. Packages keep their own lifecycle: blocking a member does
     * not cancel, freeze or expire their memberships, so the history stays intact and a
     * reactivated member still has it. Stopping a blocked member from entering is the access
     * module's job (HV11), not a cascade over {@code memberships}.
     */
    @Transactional
    public HoiVienResponse changeStatus(Long id, HoiVienStatusRequest req) {
        TenantUserPrincipal principal = requirePrincipal();

        MemberStatus target = MemberStatus.fromFeSlug(req.getStatus())
                .orElseThrow(() -> fieldError("status",
                        "Trạng thái không hợp lệ. Giá trị hợp lệ: " + MemberStatus.acceptedFeSlugs()));
        if (target.theoGoi()) {
            throw fieldError("status", "Tạm khoá / Hết hạn tự theo gói của hội viên, không đặt tay (SYS-09).");
        }

        // Until P06 seeds MEMBER_STATUS_CHANGE this reuses MEMBER_MANAGE; see BE-03 handoff.
        Member member = loadInScope(principal, id, MemberScopeResolver.PERM_MANAGE);

        if (target.requiresReason() && (req.getReason() == null || req.getReason().isBlank())) {
            throw fieldError("reason", "Lý do là bắt buộc khi khóa hoặc lưu trữ hồ sơ");
        }

        // The client's own last-read value; never now().
        VersionCheck.assertNotStale(member.getUpdatedAt(), req.getExpectedUpdatedAt());

        String previous = member.getStatus();
        /* Mở lại một hồ sơ bị khoá / lưu trữ: trạng thái quay về đúng theo gói (SYS-15), không phải
           "đang hoạt động" vô điều kiện. Chưa có gói nào thì giữ active như trước. */
        String dich = target == MemberStatus.ACTIVE ? trangThaiTheoGoi(member) : target.dbValue();
        member.setStatus(dich);
        memberRepository.save(member);

        Map<String, Object> auditAfter = new LinkedHashMap<>();
        auditAfter.put("status", dich);
        auditAfter.put("reason", req.getReason());
        auditService.log("Member", member.getId(), "CHANGE_STATUS",
                Map.of("status", String.valueOf(previous)), auditAfter,
                member.getHomeBranch() != null ? member.getHomeBranch().getId() : null);

        return toResponse(member, principal);
    }

    // ═══════════════════════════════════════════════════════════════
    // Reconciliation
    // ═══════════════════════════════════════════════════════════════

    /**
     * Member rows whose stored status is outside {@code active/blocked/archived}.
     *
     * <p>Report only — BE-03 never rewrites these rows. Turning them all into {@code active}
     * would invent a business fact, and deleting them would destroy a profile. See
     * {@code V3__members_status_reconciliation.sql}.
     */
    @Transactional(readOnly = true)
    public List<String> reportOutOfDomainStatuses() {
        TenantUserPrincipal principal = requirePrincipal();
        return memberRepository.findOutOfDomainStatuses(principal.getActiveTenantId()).stream()
                .map(m -> m.getId() + ":" + m.getStatus())
                .toList();
    }

    // ═══════════════════════════════════════════════════════════════
    // Internal
    // ═══════════════════════════════════════════════════════════════

    private Member loadInScope(TenantUserPrincipal principal, Long id, String permissionCode) {
        Member member = memberRepository.findByTenantIdAndId(principal.getActiveTenantId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Member", id));
        scopeResolver.requireMemberInScope(principal, member, permissionCode);
        return member;
    }

    /** Mapping runs inside the transaction: OSIV is off and these are lazy associations. */
    /**
     * Single-record convenience: resolves the package flag for this member alone.
     *
     * <p>The list path must not use this — one query per row is how a page of 20 becomes 21
     * queries. It passes a set resolved once instead.
     */
    private HoiVienResponse toResponse(Member m, TenantUserPrincipal principal) {
        Set<Long> holders = holdersOf(principal.getActiveTenantId(),
                List.of(m.getCustomer().getId()));
        HoiVienBoSungQuery.BoSung boSung = boSungQuery
                .cho(principal.getActiveTenantId(), List.of(m.getId()), OffsetDateTime.now(MUI_GIO))
                .getOrDefault(m.getId(), HoiVienBoSungQuery.BoSung.TRONG);
        return toResponse(m, principal, holders, boSung);
    }

    /** Of these customers, the ones that already hold a package. Empty input, empty answer. */
    private Set<Long> holdersOf(Long tenantId, Collection<Long> customerIds) {
        if (customerIds.isEmpty()) {
            // `IN ()` is not valid SQL; skip the round trip entirely.
            return Set.of();
        }
        return membershipRepository.findCustomerIdsHoldingPackage(tenantId, customerIds);
    }

    private HoiVienResponse toResponse(Member m, TenantUserPrincipal principal,
                                       Set<Long> customersHoldingPackage,
                                       HoiVienBoSungQuery.BoSung boSung) {
        Customer c = m.getCustomer();
        Branch b = m.getHomeBranch();

        boolean canReadContacts =
                contactMasker.canReadContacts(principal, scopeResolver.relatedBranchIds(m));
        String phone = canReadContacts ? c.getPhone() : contactMasker.maskPhone(c.getPhone());
        String email = canReadContacts ? c.getEmail() : contactMasker.maskEmail(c.getEmail());

        Optional<MemberStatus> status = MemberStatus.fromDbValue(m.getStatus());
        if (status.isEmpty()) {
            // Out of domain: report it as a reconciliation item, never as "active".
            log.warn("Member {} has out-of-domain status '{}' — excluded from status reporting",
                    m.getId(), m.getStatus());
        }

        return HoiVienResponse.builder()
                .id(String.valueOf(m.getId()))
                .customerId(c == null ? null : String.valueOf(c.getId()))
                .maHoiVien(m.getMemberCode())
                .hoTen(c.getFullName())
                .soDienThoai(phone)
                .email(email)
                .gioiTinh(c.getGender())
                .ngaySinh(c.getDateOfBirth() != null ? c.getDateOfBirth().toString() : null)
                .locationId(b != null ? String.valueOf(b.getId()) : null)
                .locationName(b != null ? b.getName() : null)
                .trangThai(status.map(MemberStatus::feSlug).orElse(null))
                .ngayThamGia(m.getJoinedAt() != null ? m.getJoinedAt().toLocalDate().toString() : null)
                .ghiChu(m.getNotes())
                .updatedAt(m.getUpdatedAt())
                .contactMasked(canReadContacts ? null : Boolean.TRUE)
                .chuaCoGoi(!customersHoldingPackage.contains(c.getId()))
                .goiConHan(boSung.goiConHan())
                .ngayHetHan(boSung.ngayHetHan())
                .saleTakeCareTen(boSung.saleTen())
                .ptTakeCareTen(boSung.ptTen())
                .saleTakeCareLuc(boSung.saleLuc())
                .saleTakeCareGhiChu(boSung.saleGhiChu())
                .ptTakeCareLuc(boSung.ptLuc())
                .ptTakeCareGhiChu(boSung.ptGhiChu())
                .build();
    }

    private Map<String, Object> snapshot(Member m, Customer c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("fullName", c.getFullName());
        map.put("gender", c.getGender());
        map.put("dateOfBirth", c.getDateOfBirth() != null ? c.getDateOfBirth().toString() : null);
        map.put("homeBranchId", m.getHomeBranch() != null ? m.getHomeBranch().getId() : null);
        map.put("notes", m.getNotes());
        // phone/email deliberately omitted: the audit trail does not need the contact values.
        return map;
    }

    /**
     * Strict date parsing. The pre-BE-03 version swallowed the exception and stored null, so a
     * typo silently erased a date of birth.
     */
    private LocalDate parseDateOfBirth(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw fieldError("ngaySinh", "Ngày sinh không hợp lệ, cần định dạng YYYY-MM-DD");
        }
    }

    private Long parseBranchId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            throw fieldError("locationId", "Chi nhánh không hợp lệ");
        }
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }

    private static FieldValidationException fieldError(String field, String message) {
        return new FieldValidationException(field, message);
    }

    /** Trạng thái hội viên tính từ gói (hàm DB của V38); chưa có gói nào thì {@code active}. */
    private String trangThaiTheoGoi(Member member) {
        Object v = entityManager.createNativeQuery("""
                        select case when exists (select 1 from membership_participants pa
                                                  where pa.tenant_id = :t and pa.customer_id = :c)
                                    then crm_trang_thai_hoi_vien(:t, :c) else 'active' end""")
                .setParameter("t", member.getTenant().getId())
                .setParameter("c", member.getCustomer().getId())
                .getSingleResult();
        return String.valueOf(v);
    }
}
