package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipParticipantRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.apply.ApplyContext;
import vn.vfl.crm.service.membership.apply.ApplyResult;
import vn.vfl.crm.service.membership.apply.TransferApplyHandler;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package changes that already happened and are recorded by the contract import (sheet "DOANH SỐ", decisions
 * of 15/12/2026): a transfer, an upgrade, a freeze — each on the sheet's date.
 *
 * <p>Transfer and upgrade still go through a change request (requested → approved → applied, by the person
 * importing — the database trigger {@code crm_guard_membership_request} insists on that lifecycle), so the
 * package history, the request list and the free-use count ({@link FreeServiceUses}) all see them. What the
 * import skips is what belongs to a live request: the approval rights, the fee order (the sheet already has
 * the money) and the "not in the past" date rules.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ImportedMembershipChanges {

    @PersistenceContext
    private EntityManager em;

    private final MembershipRepository membershipRepository;
    private final MembershipParticipantRepository participantRepository;
    private final MembershipChangeRequestRepository requestRepository;
    private final MembershipChangeRepository changeRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final TransferApplyHandler transferHandler;
    private final MembershipGrantService grantService;
    private final vn.vfl.crm.service.customer.CustomerService customerService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    /** A new recipient typed on the import screen (no customer yet). */
    public record NewRecipient(String fullName, String phone) {}

    /**
     * Transfer the seat of {@code fromCustomerId} on the package to the recipient, at {@code at}. A seat that
     * opened after {@code at} (a package imported today) moves now instead — the history cannot run backwards.
     */
    @Transactional
    public String transfer(Long membershipId, Long fromCustomerId, Long recipientId, NewRecipient newRecipient,
                           OffsetDateTime at, BigDecimal fee, String note, String key) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Membership m = lock(tenantId, membershipId);
        MembershipParticipant outgoing = participantRepository.findByTenantIdAndMembershipId(tenantId, membershipId)
                .stream()
                .filter(p -> p.getValidUntil() == null || p.getValidUntil().isAfter(OffsetDateTime.now()))
                .filter(p -> fromCustomerId == null
                        || (p.getCustomer() != null && p.getCustomer().getId().equals(fromCustomerId)))
                .findFirst()
                .orElseThrow(() -> new ProblemException(409, "Gói " + m.getMembershipNo()
                        + " không có người dùng là khách trên dòng — chọn đúng gói của người chuyển.", null,
                        "IMPORT_TRANSFER_NO_SEAT"));
        Long recipient = recipientId;
        if (recipient == null) {
            if (newRecipient == null || newRecipient.fullName() == null || newRecipient.fullName().isBlank()) {
                throw new ProblemException(400, "Chọn người nhận chuyển nhượng.", null, "IMPORT_TRANSFER_NO_RECIPIENT");
            }
            recipient = customerService.create(new vn.vfl.crm.dto.customer.CreateCustomerRequest(
                    newRecipient.fullName().trim(),
                    newRecipient.phone() == null || newRecipient.phone().isBlank() ? null : newRecipient.phone().trim(),
                    null, null, null, null, null, null, null, null, null,
                    "Người nhận chuyển nhượng (nhập từ sheet DOANH SỐ)", sellingBranchId(m),
                    Boolean.TRUE, "Nhập người nhận chuyển nhượng từ sheet (không chọn hồ sơ có sẵn)")).getId();
        }
        OffsetDateTime when = moment(at, outgoing.getValidFrom());
        final Long recipientFinal = recipient;

        Map<String, Object> proposal = new LinkedHashMap<>();
        proposal.put("oldParticipantId", outgoing.getId());
        proposal.put("source", "contract_import");
        var request = lifecycleStart(tenantId, principal, m, "transfer", when, note, key, proposal, b -> b
                .newCustomer(customerRepository.getReferenceById(recipientFinal))
                .oldParticipant(outgoing)
                .transferFeeAmount(fee == null ? null : fee.max(BigDecimal.ZERO))
                .transferFeeReason(fee == null || fee.signum() == 0 ? null : "Đã thu theo sheet DOANH SỐ"));
        ApplyResult result = transferHandler.apply(new ApplyContext(principal, request, m, when));
        lifecycleFinish(request, result.change(), when, m);
        return "chuyển nhượng gói " + m.getMembershipNo() + " ngày " + when.toLocalDate();
    }

    /**
     * Grant the new package of an upgrade from a paid order line (a sale order at the sheet's price), running
     * from {@code at} to {@code validUntil} (null = the old package's end), then close the old one.
     */
    @Transactional
    public Membership grantUpgrade(Long oldMembershipId, OrderItem newLine, OffsetDateTime at,
                                   OffsetDateTime validUntil, String note, String key) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Membership old = lock(tenantId, oldMembershipId);
        @SuppressWarnings("unchecked")
        List<Object[]> seats = em.createNativeQuery("""
                        select customer_id, relationship_label from membership_participants
                         where tenant_id = :t and membership_id = :m and (valid_until is null or valid_until > now())
                           and customer_id is not null order by id""")
                .setParameter("t", tenantId).setParameter("m", old.getId()).getResultList();
        grantService.grantAfterPayment(GrantRequest.builder()
                .orderItemId(newLine.getId())
                .participants(seats.stream().map(r -> GrantRequest.Participant.builder()
                        .customerId(((Number) r[0]).longValue()).relationshipLabel((String) r[1]).build()).toList())
                .idempotencyKey("import-upgrade-" + key).build());
        Membership fresh = membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(tenantId, newLine.getId())
                .getFirst();
        fresh.setStatus("active");
        fresh.setActivatedAt(at);
        fresh.setValidFrom(at);
        fresh.setValidUntil(validUntil != null ? validUntil
                : old.getValidUntil() != null ? old.getValidUntil() : HanDungGoi.cuaDong(newLine).ketThuc(at));
        membershipRepository.save(fresh);
        closeForUpgrade(old.getId(), fresh, newLine, at, note, key);
        return fresh;
    }

    /**
     * The old package ends because {@code fresh} (sold on {@code line}) replaced it on {@code at}: an applied
     * upgrade request and its change row, staff and access moved over — like a live upgrade, minus the top-up.
     */
    @Transactional
    public String closeForUpgrade(Long oldMembershipId, Membership fresh, OrderItem line, OffsetDateTime at,
                                  String note, String key) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Membership old = lock(tenantId, oldMembershipId);
        if (!List.of("active", "frozen", "pending").contains(old.getStatus())) {
            throw new ProblemException(409, "Gói cũ " + old.getMembershipNo() + " đang " + old.getStatus()
                    + " — không đóng được để nâng cấp.", null, "IMPORT_UPGRADE_OLD_CLOSED");
        }
        OffsetDateTime when = at.isAfter(OffsetDateTime.now()) ? OffsetDateTime.now() : at;
        Map<String, Object> proposal = new LinkedHashMap<>();
        proposal.put("source", "contract_import");
        proposal.put("newMembershipId", fresh.getId());
        var request = lifecycleStart(tenantId, principal, old, "upgrade", when, note, key, proposal, b -> b
                .targetProductVersionId(line.getProductVersion().getId())
                .relatedOrderItem(line));
        MembershipChange change = changeRepository.save(MembershipChange.builder()
                .tenant(tenantRef(tenantId))
                .membership(old)
                .changeType("upgrade")
                .relatedOrderItem(line)
                .oldValidUntil(old.getValidUntil())
                .newValidUntil(fresh.getValidUntil())
                .bonusDays(0)
                .bonusMonths(0)
                .reason(note)
                .approvedBy(userRepository.getReferenceById(principal.getUserId()))
                .appliedAt(when)
                .idempotencyKey(request.getIdempotencyKey())
                .build());
        fresh.setPreviousMembership(old);
        membershipRepository.save(fresh);
        old.setStatus("cancelled");
        old.setScheduledActivationAt(null);
        membershipRepository.saveAndFlush(old);
        em.createNativeQuery("""
                        insert into membership_staff_assignments (tenant_id, membership_id, employee_id, assignment_role, valid_from)
                        select tenant_id, :moi, employee_id, assignment_role, now() from membership_staff_assignments
                         where tenant_id = :t and membership_id = :cu and (valid_until is null or valid_until > now())""")
                .setParameter("moi", fresh.getId()).setParameter("t", tenantId).setParameter("cu", old.getId())
                .executeUpdate();
        em.createNativeQuery("""
                        update access_tokens set revoked_at = now(), updated_at = now()
                         where tenant_id = :t and revoked_at is null and participant_id in
                               (select id from membership_participants where tenant_id = :t and membership_id = :cu)""")
                .setParameter("t", tenantId).setParameter("cu", old.getId()).executeUpdate();
        lifecycleFinish(request, change, when, old);
        return "nâng cấp gói " + old.getMembershipNo() + " → " + fresh.getMembershipNo();
    }

    // ---------------------------------------------------------------------------------------------------------

    private MembershipChangeRequest lifecycleStart(Long tenantId, TenantUserPrincipal principal, Membership m,
                                                   String type, OffsetDateTime effectiveAt, String note, String key,
                                                   Map<String, Object> proposal,
                                                   java.util.function.UnaryOperator<MembershipChangeRequest.MembershipChangeRequestBuilder> extra) {
        var user = userRepository.getReferenceById(principal.getUserId());
        String json;
        try {
            json = objectMapper.writeValueAsString(proposal);
        } catch (Exception e) {
            json = "{}";
        }
        OffsetDateTime now = OffsetDateTime.now();
        var builder = MembershipChangeRequest.builder()
                .tenant(tenantRef(tenantId))
                .membership(m)
                .requestType(type)
                .status("requested")
                .requestedBy(user)
                .requestedAt(now)
                .effectiveAt(effectiveAt)
                .expectedMembershipUpdatedAt(dbUpdatedAt(tenantId, m.getId()))
                .reason(note)
                .proposal(json)
                .idempotencyKey("import-" + type + ":" + key);
        var request = requestRepository.saveAndFlush(extra.apply(builder).build());
        request.setStatus("approved");
        request.setDecidedBy(user);
        request.setDecidedAt(now);
        request.setDecisionReason("Nhập từ sheet DOANH SỐ");
        return requestRepository.saveAndFlush(request);
    }

    private void lifecycleFinish(MembershipChangeRequest request, MembershipChange change, OffsetDateTime at,
                                 Membership m) {
        request.setStatus("applied");
        request.setAppliedChange(change);
        request.setAppliedAt(at);
        requestRepository.saveAndFlush(request);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "applied");
        after.put("changeId", String.valueOf(change.getId()));
        after.put("appliedAt", String.valueOf(at));
        after.put("source", "contract_import");
        auditService.log("MembershipChangeRequest", request.getId(), "APPLY", "approved", after, sellingBranchId(m));
    }

    /**
     * The package's version as the database has it now: the approval trigger compares it with the request,
     * and the entity in memory may be behind an update made earlier in this transaction.
     */
    private OffsetDateTime dbUpdatedAt(Long tenantId, Long membershipId) {
        em.flush();
        Object v = em.createNativeQuery("select updated_at from memberships where tenant_id = :t and id = :m")
                .setParameter("t", tenantId).setParameter("m", membershipId).getSingleResult();
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (v instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        if (v instanceof java.time.LocalDateTime l) return l.atOffset(java.time.ZoneOffset.UTC);
        throw new IllegalStateException("Unexpected updated_at type " + (v == null ? null : v.getClass()));
    }

    private Membership lock(Long tenantId, Long membershipId) {
        return membershipRepository.lockByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> ProblemException.notFound("Không thấy gói đã chọn."));
    }

    /** The sheet's moment, unless the seat opened after it (then now). */
    private static OffsetDateTime moment(OffsetDateTime at, OffsetDateTime seatFrom) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime when = at == null || at.isAfter(now) ? now : at;
        return seatFrom != null && !when.isAfter(seatFrom) ? now : when;
    }

    private static Long sellingBranchId(Membership m) {
        return m.getOrderItem() != null && m.getOrderItem().getOrder() != null
                && m.getOrderItem().getOrder().getBranch() != null
                ? m.getOrderItem().getOrder().getBranch().getId() : null;
    }

    private static Tenant tenantRef(Long tenantId) {
        Tenant t = new Tenant();
        t.setId(tenantId);
        return t;
    }
}
