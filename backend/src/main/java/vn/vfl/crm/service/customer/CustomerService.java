package vn.vfl.crm.service.customer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.customer.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.customer.CustomerCareAssignment;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.CustomerBranchRepository;
import vn.vfl.crm.repository.CustomerCareAssignmentRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Customer directory, scoped by action and by reach.
 *
 * <p><b>Changed: authorization no longer runs through {@code @PreAuthorize}.</b> The previous
 * rules were {@code hasRole('ADMIN') or hasAuthority('CUSTOMER_READ')}, which had two problems:
 * it granted a blanket ADMIN bypass, and it checked only that the permission was held
 * <em>somewhere</em> — so a grant at one club opened every club's customers. Reach is now
 * resolved per call by {@link CustomerScopeResolver} and applied inside the query, so a filter
 * can never widen access.
 *
 * <p>Out-of-reach single records answer 404, not 403: whether a customer id exists is itself
 * scoped information.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerBranchRepository customerBranchRepository;
    private final CustomerCareAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;
    private final CustomerScopeResolver scope;
    private final AuditService auditService;
    private final HoSoKhachService hoSoKhach;

    // ═══════════════════════════════════════════════════════════════
    // Write
    // ═══════════════════════════════════════════════════════════════

    /**
     * Take on a new customer at a branch.
     *
     * <p><b>{@code branchId} is now required.</b> A customer with no branch relation belongs to
     * nobody's scope: only a tenant-wide reader could ever see it again, and the person who
     * created it could not. Requiring the receiving branch is what makes the record reachable
     * and what gives the permission check something to check against.
     *
     * <p>The creating employee is assigned to the new customer straight away, so a staff member
     * whose read reach is assignment-based still sees what they just created.
     */
    @Transactional
    public CustomerResponse create(CreateCustomerRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        if (req.getBranchId() == null) {
            throw new FieldValidationException("branchId",
                    "Chi nhánh tiếp nhận là bắt buộc: khách hàng không gắn CLB nào sẽ nằm ngoài phạm vi của mọi người dùng");
        }
        // Permission at the RECEIVING branch, not merely somewhere.
        scope.requireCreateAtBranch(principal, req.getBranchId());

        /* SYS-01: trùng SĐT chỉ cảnh báo — nhưng người tạo phải CHỌN: dùng hồ sơ cũ (không gọi
           lệnh này) hoặc xác nhận "người khác" kèm lý do. Chưa chọn → 409 DUPLICATE_PHONE_WARNING. */
        String phone = HoSoKhachService.chuanHoaSdt(req.getPhone());
        boolean xacNhanNguoiKhac = hoSoKhach.yeuCauXacNhanTrung(tenantId, phone, null,
                Boolean.TRUE.equals(req.getNguoiKhac()), req.getLyDoNguoiKhac(), "phone", "lyDoNguoiKhac");

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        // customer_code sinh từ sequence của DB, không phải MAX(...)+1 trong ứng dụng.
        // MAX+1 không có khoá nào chặn hai request đồng thời đọc cùng một giá trị; sequence
        // cộng thêm unique index ux_customers_tenant_code thì có. Sequence + DEFAULT được
        // khai báo ở V6__tdq0109_schema_catchup.sql.
        Customer customer = Customer.builder()
                .tenant(tenant)
                .fullName(req.getFullName().trim())
                .phone(phone)
                .email(req.getEmail())
                .facebookUrl(req.getFacebookUrl())
                .facebookPsid(req.getFacebookPsid())
                .dateOfBirth(req.getDateOfBirth())
                .gender(req.getGender())
                .address(req.getAddress())
                .notes(req.getNotes())
                .build();

        if (req.getSourceId() != null) {
            LeadSource ls = new LeadSource();
            ls.setId(req.getSourceId());
            customer.setSource(ls);
        }
        if (req.getSourceDetailId() != null) {
            SourceDetail sd = new SourceDetail();
            sd.setId(req.getSourceDetailId());
            customer.setSourceDetail(sd);
        }
        if (req.getReferredByCustomerId() != null) {
            Customer ref = new Customer();
            ref.setId(req.getReferredByCustomerId());
            customer.setReferredByCustomer(ref);
        }

        customer = customerRepository.save(customer);

        Branch branch = new Branch();
        branch.setId(req.getBranchId());
        CustomerBranch relation = customerBranchRepository.save(CustomerBranch.builder()
                .tenant(tenant)
                .customer(customer)
                .branch(branch)
                .status("active")
                .build());

        assignCreator(principal, tenant, relation);

        if (xacNhanNguoiKhac) {
            java.util.Map<String, Object> sau = new java.util.LinkedHashMap<>();
            sau.put("request", req);
            sau.put("duplicatePhoneConfirmed", true);
            sau.put("reason", req.getLyDoNguoiKhac().trim());
            auditService.log("Customer", customer.getId(), "CREATE", null, sau, req.getBranchId());
        } else {
            auditService.log("Customer", customer.getId(), "CREATE", null, req, req.getBranchId());
        }

        CustomerResponse response = toResponse(customer);
        response.setDuplicateWarnings(duplicateWarnings(principal, customer.getPhone(), customer.getId()));
        return response;
    }

    /** Quyền tạo khách tại CLB {@code branchId} — cùng luật với {@link #create}. */
    @Transactional(readOnly = true)
    public void requireCreateAt(Long branchId) {
        scope.requireCreateAtBranch(requirePrincipal(), branchId);
    }

    /**
     * Hoàn tất hồ sơ một khách vừa được tạo ở đường "lập hợp đồng cho khách mới".
     *
     * <p>Đường đó tạo khách qua lead (chuẩn hoá SĐT, chặn trùng, gắn CLB), vốn chỉ biết họ tên
     * và SĐT. Ở đây ghi nốt các trường hồ sơ, và gán người lập làm người phụ trách như
     * {@link #create} làm — thiếu bước này, nhân viên có phạm vi theo phân công sẽ lập hợp đồng
     * xong rồi không thấy chính khách của mình ở màn Khách hàng.
     */
    @Transactional
    public void completeNewCustomer(Long customerId, Long branchId, String email,
                                    java.time.LocalDate dateOfBirth, String gender,
                                    String address, String cccd, String ngayCapCccd,
                                    String notes) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();
        Customer customer = customerRepository.findByTenantIdAndId(tenantId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        if (email != null && !email.isBlank()) customer.setEmail(email.trim());
        if (dateOfBirth != null) customer.setDateOfBirth(dateOfBirth);
        if (gender != null && !gender.isBlank()) customer.setGender(gender.trim());
        if (address != null && !address.isBlank()) customer.setAddress(address.trim());
        if (notes != null && !notes.isBlank()) customer.setNotes(notes.trim());
        /* A brand-new customer has no ID card yet, so no reason is needed. */
        hoSoKhach.ganCccd(customer, cccd, null, "newCustomer.cccd", "newCustomer.cccd");
        hoSoKhach.ganNgayCapCccd(customer, ngayCapCccd, "newCustomer.ngayCapCccd");
        customerRepository.save(customer);

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        customerBranchRepository.findByTenantIdAndCustomerId(tenantId, customerId).stream()
                .filter(cb -> cb.getBranch() != null && branchId.equals(cb.getBranch().getId()))
                .findFirst()
                /* Giao lead cho người lập đã có thể tạo phân công này (LeadCommandService
                   .ganPhuTrachKhach) — không tạo dòng thứ hai cho cùng một người. */
                .filter(relation -> !scope.isAssignedToCaller(principal, customerId))
                .ifPresent(relation -> assignCreator(principal, tenant, relation));
        auditService.log("Customer", customerId, "CREATE_FROM_CONTRACT", null, null, branchId);
    }

    /**
     * Assign the creating employee to the customer they just took on.
     *
     * <p>Without this, a staff member whose reach is assignment-based would create a record and
     * immediately lose sight of it. Accounts with no employee record (an integration user, say)
     * simply get no assignment.
     */
    private void assignCreator(TenantUserPrincipal principal, Tenant tenant, CustomerBranch relation) {
        userRepository.findEmployeeIdByUserId(principal.getUserId()).ifPresent(employeeId -> {
            Employee employee = new Employee();
            employee.setId(employeeId);
            User assignedBy = new User();
            assignedBy.setId(principal.getUserId());

            assignmentRepository.save(CustomerCareAssignment.builder()
                    .tenant(tenant)
                    .customerBranch(relation)
                    .employee(employee)
                    .validFrom(OffsetDateTime.now())
                    .assignedBy(assignedBy)
                    .reason("Tự động: người tạo hồ sơ khách hàng")
                    .build());
        });
    }

    @Transactional
    public CustomerResponse update(Long id, UpdateCustomerRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        CustomerReach reach = scope.requireWriteReach(principal);
        Customer customer = customerRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        scope.requireCustomerInReach(principal, id, reach, CustomerScopeResolver.PERM_WRITE);

        if (customer.getArchivedAt() != null) {
            throw new vn.vfl.crm.exception.ProblemException(409, "Hồ sơ đã ngừng dùng, không sửa được.",
                    null, HoSoKhachService.MA_NGUNG_DUNG);
        }

        CustomerResponse before = toResponse(customer);

        /* SYS-06: đổi SĐT / ngày sinh / email / địa chỉ ĐANG CÓ cần lý do; họ tên khoá sau hợp
           đồng ký (tạo yêu cầu chờ Quản lý CLB duyệt). Kiểm hết trước khi ghi trường nào. */
        String phoneMoi = req.getPhone() == null ? null : HoSoKhachService.chuanHoaSdt(req.getPhone());
        java.util.Map<String, Object[]> doi = new java.util.LinkedHashMap<>();
        if (req.getPhone() != null) doi.put("SĐT", new Object[]{customer.getPhone(), phoneMoi});
        if (req.getEmail() != null) doi.put("email", new Object[]{customer.getEmail(), blankToNull(req.getEmail())});
        if (req.getDateOfBirth() != null) doi.put("ngày sinh", new Object[]{customer.getDateOfBirth(), req.getDateOfBirth()});
        if (req.getAddress() != null) doi.put("địa chỉ", new Object[]{customer.getAddress(), blankToNull(req.getAddress())});
        HoSoKhachService.kiemTraLyDo(doi, req.getLyDo(), "lyDo");
        String sdtKhanCap = req.getEmergencyContactPhone() == null ? null
                : HoSoKhachService.chuanHoaSdt(req.getEmergencyContactPhone());
        if (sdtKhanCap != null && !vn.vfl.crm.service.crm.lead.LeadFlow.sdtHopLe(sdtKhanCap)) {
            throw new FieldValidationException("emergencyContactPhone", "SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");
        }
        hoSoKhach.ganCccd(customer, req.getCccd(), req.getLyDo(), "cccd", "lyDo");
        hoSoKhach.ganNgayCapCccd(customer, req.getNgayCapCccd(), "ngayCapCccd");
        HoSoKhachService.DoiTen doiTen = hoSoKhach.doiHoTen(customer, req.getFullName(), req.getLyDo(), "lyDo");

        // Whitelist — nothing outside these fields is writable through this endpoint.
        if (req.getPhone() != null) customer.setPhone(phoneMoi);
        if (req.getEmail() != null) customer.setEmail(blankToNull(req.getEmail()));
        if (req.getDateOfBirth() != null) customer.setDateOfBirth(req.getDateOfBirth());
        if (req.getGender() != null) customer.setGender(req.getGender());
        if (req.getAddress() != null) customer.setAddress(blankToNull(req.getAddress()));
        if (req.getFacebookUrl() != null) customer.setFacebookUrl(req.getFacebookUrl());
        if (req.getFacebookPsid() != null) customer.setFacebookPsid(req.getFacebookPsid());
        if (req.getNotes() != null) customer.setNotes(req.getNotes());
        if (req.getEmergencyContactName() != null) {
            customer.setEmergencyContactName(blankToNull(req.getEmergencyContactName()));
        }
        if (req.getEmergencyContactPhone() != null) customer.setEmergencyContactPhone(sdtKhanCap);

        customer = customerRepository.save(customer);
        java.util.Map<String, Object> sau = new java.util.LinkedHashMap<>();
        sau.put("customer", toResponse(customer));
        if (req.getLyDo() != null && !req.getLyDo().isBlank()) sau.put("reason", req.getLyDo().trim());
        auditService.log("Customer", customer.getId(), "UPDATE", before, sau);
        CustomerResponse out = toResponse(customer);
        if (doiTen == HoSoKhachService.DoiTen.CHO_DUYET) out.setKetQuaDoiTen(HoSoKhachService.MA_KHOA_TEN);
        return out;
    }

    // ═══════════════════════════════════════════════════════════════
    // Read
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public CustomerResponse getById(Long id) {
        TenantUserPrincipal principal = requirePrincipal();
        CustomerReach reach = scope.requireReadReach(principal);

        Customer customer = customerRepository
                .findByTenantIdAndId(principal.getActiveTenantId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        scope.requireCustomerInReach(principal, id, reach, CustomerScopeResolver.PERM_READ);

        return toResponse(customer);
    }

    @Transactional(readOnly = true)
    public Page<CustomerResponse> list(Pageable pageable) {
        return search(null, pageable);
    }

    /** One scoped query serves both list and search; a blank term simply means no filter. */
    @Transactional(readOnly = true)
    public Page<CustomerResponse> search(String query, Pageable pageable) {
        return search(query, BoLoc.TRONG, pageable);
    }

    /**
     * Bộ lọc màn Khách hàng (04/11/2026). Mọi trường tuỳ chọn.
     *
     * @param clbId    CLB khách có liên kết (customer_branches); vẫn nằm trong phạm vi đọc của người gọi
     * @param hoiVien  {@code co} — đã có hồ sơ hội viên; {@code chua} — chưa có
     * @param nguonId  nguồn khách (lead_sources.id)
     * @param sdt      {@code co} | {@code thieu}
     */
    public record BoLoc(Long clbId, String hoiVien, Long nguonId, String sdt,
                        java.time.LocalDate taoTu, java.time.LocalDate taoDen) {
        public static final BoLoc TRONG = new BoLoc(null, null, null, null, null, null);
    }

    private static final java.time.ZoneId MUI_GIO = java.time.ZoneId.of("Asia/Ho_Chi_Minh");

    @Transactional(readOnly = true)
    public Page<CustomerResponse> search(String query, BoLoc boLoc, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        CustomerReach reach = scope.requireReadReach(principal);

        BoLoc loc = boLoc != null ? boLoc : BoLoc.TRONG;
        String hoiVien = loc.hoiVien() == null || loc.hoiVien().isBlank() ? null : loc.hoiVien().trim();
        if (hoiVien != null && !java.util.Set.of("co", "chua").contains(hoiVien)) {
            throw new FieldValidationException("hoiVien", "Giá trị hợp lệ: co, chua");
        }
        String sdt = loc.sdt() == null || loc.sdt().isBlank() ? null : loc.sdt().trim();
        if (sdt != null && !java.util.Set.of("co", "thieu").contains(sdt)) {
            throw new FieldValidationException("sdt", "Giá trị hợp lệ: co, thieu");
        }
        if (loc.taoTu() != null && loc.taoDen() != null && loc.taoDen().isBefore(loc.taoTu())) {
            throw new FieldValidationException("taoDen", "Ngày đến phải sau hoặc bằng ngày từ");
        }
        java.time.OffsetDateTime tu = loc.taoTu() == null ? vn.vfl.crm.repository.MemberRepository.MOC_DAU
                : loc.taoTu().atStartOfDay(MUI_GIO).toOffsetDateTime();
        java.time.OffsetDateTime den = loc.taoDen() == null ? vn.vfl.crm.repository.MemberRepository.MOC_CUOI
                : loc.taoDen().plusDays(1).atStartOfDay(MUI_GIO).toOffsetDateTime();

        return customerRepository.searchInReach(
                        principal.getActiveTenantId(),
                        reach.tenantWide(),
                        reach.branchIdsForQuery(),
                        reach.assignedIdsForQuery(),
                        (query != null && !query.isBlank()) ? query.trim() : null,
                        loc.clbId() == null ? 0L : loc.clbId(),
                        hoiVien,
                        loc.nguonId() == null ? 0L : loc.nguonId(),
                        sdt,
                        tu,
                        den,
                        pageable)
                .map(this::toResponse);
    }

    // ═══════════════════════════════════════════════════════════════
    // Duplicate prevention
    // ═══════════════════════════════════════════════════════════════

    /**
     * Warn about people who may already be in the system under another record.
     *
     * <p>Two tiers on purpose:
     * <ul>
     *   <li>Matches <b>inside</b> the caller's read reach come back in full — they could open
     *       those records anyway, so naming them costs nothing and helps them merge.</li>
     *   <li>Matches <b>outside</b> it are reported only as a count, and only to callers holding
     *       {@code CUSTOMER_LOOKUP}. Knowing that a match exists is what prevents a duplicate;
     *       reading whose it is requires {@code CUSTOMER_READ} at a branch in reach.</li>
     * </ul>
     *
     * <p>Phone is a hint, never a key: two people may legitimately share one (a parent and a
     * child), which is why {@code customers.phone} carries no unique index. This warns; it
     * never blocks.
     */
    private List<CustomerResponse.DuplicateWarning> duplicateWarnings(
            TenantUserPrincipal principal, String phone, Long excludeId) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        Long tenantId = principal.getActiveTenantId();
        CustomerReach reach = scope.reachForRead(principal);

        List<CustomerResponse.DuplicateWarning> warnings = new ArrayList<>();
        for (Customer dup : customerRepository.findByTenantIdAndPhone(tenantId, phone)) {
            if (dup.getId().equals(excludeId)) {
                continue;
            }
            if (inReach(principal, dup.getId(), reach)) {
                warnings.add(CustomerResponse.DuplicateWarning.builder()
                        .customerId(dup.getId())
                        .customerCode(dup.getCustomerCode())
                        .fullName(dup.getFullName())
                        .phone(dup.getPhone())
                        .matchField("phone")
                        .build());
            }
        }

        if (scope.canLookupAcrossBranches(principal)) {
            long total = customerRepository.countSamePhoneInTenant(tenantId, phone, excludeId);
            long hidden = total - warnings.size();
            if (hidden > 0) {
                // Deliberately nameless: existence is all this permission buys.
                warnings.add(CustomerResponse.DuplicateWarning.builder()
                        .matchField("phone_out_of_scope")
                        .fullName(null)
                        .customerCode(null)
                        .phone(null)
                        .customerId(null)
                        .build());
                log.debug("{} duplicate(s) outside reach reported as existence only", hidden);
            }
        }
        return warnings.isEmpty() ? null : warnings;
    }

    private boolean inReach(TenantUserPrincipal principal, Long customerId, CustomerReach reach) {
        try {
            scope.requireCustomerInReach(principal, customerId, reach, CustomerScopeResolver.PERM_READ);
            return true;
        } catch (ResourceNotFoundException e) {
            return false;
        }
    }

    // ═══════════════════════════════════════════════════════════════

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }

    private CustomerResponse toResponse(Customer c) {
        return CustomerResponse.builder()
                .id(c.getId()).customerCode(c.getCustomerCode())
                .fullName(c.getFullName()).phone(c.getPhone()).hasPhone(c.getHasPhone())
                .email(c.getEmail())
                .facebookUrl(c.getFacebookUrl()).facebookPsid(c.getFacebookPsid())
                .dateOfBirth(c.getDateOfBirth()).gender(c.getGender())
                .address(c.getAddress()).notes(c.getNotes())
                .emergencyContactName(c.getEmergencyContactName())
                .emergencyContactPhone(c.getEmergencyContactPhone())
                .cccdCuoi4(hoSoKhach.cccdCuoi4(c))
                .ngayCapCccd(hoSoKhach.ngayCapCccd(c))
                .sourceId(c.getSource() != null ? c.getSource().getId() : null)
                .sourceName(c.getSource() != null ? c.getSource().getName() : null)
                .sourceDetailId(c.getSourceDetail() != null ? c.getSourceDetail().getId() : null)
                .sourceDetailName(c.getSourceDetail() != null ? c.getSourceDetail().getName() : null)
                .referredByCustomerId(c.getReferredByCustomer() != null ? c.getReferredByCustomer().getId() : null)
                .createdAt(c.getCreatedAt()).updatedAt(c.getUpdatedAt())
                .ngungDung(c.getArchivedAt() != null)
                .build();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
