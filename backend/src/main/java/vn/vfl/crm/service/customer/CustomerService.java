package vn.vfl.crm.service.customer;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.customer.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.CustomerBranch;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.CustomerBranchRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.service.AuditService;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerBranchRepository customerBranchRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CUSTOMER_WRITE')")
    public CustomerResponse create(CreateCustomerRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        // customer_code do DB sinh (DEFAULT 'CUS' || lpad(nextval('customer_code_seq'), 4, '0'))
        Customer customer = Customer.builder()
                .tenant(tenant)
                .fullName(req.getFullName())
                .phone(req.getPhone())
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

        // Auto-create customer_branch link if branchId provided
        if (req.getBranchId() != null) {
            Branch branch = new Branch();
            branch.setId(req.getBranchId());
            CustomerBranch cb = CustomerBranch.builder()
                    .tenant(tenant).customer(customer).branch(branch).build();
            customerBranchRepository.save(cb);
        }

        auditService.log("Customer", customer.getId(), "CREATE", null, req);

        // Check for duplicate phone
        List<CustomerResponse.DuplicateWarning> warnings = new ArrayList<>();
        if (req.getPhone() != null && !req.getPhone().isBlank()) {
            List<Customer> samePhone = customerRepository.findByTenantIdAndPhone(tenantId, req.getPhone());
            for (Customer dup : samePhone) {
                if (!dup.getId().equals(customer.getId())) {
                    warnings.add(CustomerResponse.DuplicateWarning.builder()
                            .customerId(dup.getId())
                            .customerCode(dup.getCustomerCode())
                            .fullName(dup.getFullName())
                            .phone(dup.getPhone())
                            .matchField("phone")
                            .build());
                }
            }
        }

        CustomerResponse response = toResponse(customer);
        response.setDuplicateWarnings(warnings.isEmpty() ? null : warnings);
        return response;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CUSTOMER_WRITE')")
    public CustomerResponse update(Long id, UpdateCustomerRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Customer customer = customerRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));

        CustomerResponse before = toResponse(customer);

        if (req.getFullName() != null) customer.setFullName(req.getFullName());
        if (req.getPhone() != null) customer.setPhone(req.getPhone());
        if (req.getEmail() != null) customer.setEmail(req.getEmail());
        if (req.getDateOfBirth() != null) customer.setDateOfBirth(req.getDateOfBirth());
        if (req.getGender() != null) customer.setGender(req.getGender());
        if (req.getAddress() != null) customer.setAddress(req.getAddress());
        if (req.getFacebookUrl() != null) customer.setFacebookUrl(req.getFacebookUrl());
        if (req.getFacebookPsid() != null) customer.setFacebookPsid(req.getFacebookPsid());
        if (req.getNotes() != null) customer.setNotes(req.getNotes());

        customer = customerRepository.save(customer);
        auditService.log("Customer", customer.getId(), "UPDATE", before, toResponse(customer));
        return toResponse(customer);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CUSTOMER_READ')")
    public CustomerResponse getById(Long id) {
        Long tenantId = TenantContext.getCurrentTenantId();
        return customerRepository.findByTenantIdAndId(tenantId, id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CUSTOMER_READ')")
    public Page<CustomerResponse> list(Pageable pageable) {
        return customerRepository.findByTenantIdAndArchivedAtIsNull(
                TenantContext.getCurrentTenantId(), pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CUSTOMER_READ')")
    public Page<CustomerResponse> search(String query, Pageable pageable) {
        return customerRepository.search(TenantContext.getCurrentTenantId(), query, pageable)
                .map(this::toResponse);
    }

    private CustomerResponse toResponse(Customer c) {
        return CustomerResponse.builder()
                .id(c.getId()).customerCode(c.getCustomerCode())
                .fullName(c.getFullName()).phone(c.getPhone()).hasPhone(c.getHasPhone())
                .email(c.getEmail())
                .facebookUrl(c.getFacebookUrl()).facebookPsid(c.getFacebookPsid())
                .dateOfBirth(c.getDateOfBirth()).gender(c.getGender())
                .address(c.getAddress()).notes(c.getNotes())
                .sourceId(c.getSource() != null ? c.getSource().getId() : null)
                .sourceName(c.getSource() != null ? c.getSource().getName() : null)
                .sourceDetailId(c.getSourceDetail() != null ? c.getSourceDetail().getId() : null)
                .sourceDetailName(c.getSourceDetail() != null ? c.getSourceDetail().getName() : null)
                .referredByCustomerId(c.getReferredByCustomer() != null ? c.getReferredByCustomer().getId() : null)
                .createdAt(c.getCreatedAt()).updatedAt(c.getUpdatedAt())
                .build();
    }
}
