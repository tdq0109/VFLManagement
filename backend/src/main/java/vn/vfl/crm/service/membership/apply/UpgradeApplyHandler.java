package vn.vfl.crm.service.membership.apply;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.service.membership.HanDungGoi;
import vn.vfl.crm.service.membership.MembershipGrantService;
import vn.vfl.crm.service.membership.NangCapGoiService;
import vn.vfl.crm.service.sales.DonKhongHopDongService;
import vn.vfl.crm.service.sales.PhiYeuCauService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * MEM-08: đóng gói cũ, cấp gói mới từ dòng của đơn tiền bù và cho chạy ngay. Dispatcher đã kiểm đơn
 * thu đủ (FEE_NOT_PAID). Hợp đồng và phiếu thu của gói cũ giữ nguyên.
 */
@Component
@RequiredArgsConstructor
public class UpgradeApplyHandler implements ChangeRequestApplyHandler {

    @PersistenceContext
    private EntityManager em;

    private final NangCapGoiService nangCap;
    private final PhiYeuCauService phiYeuCau;
    private final DonKhongHopDongService don;
    private final MembershipGrantService grantService;
    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final UserRepository userRepository;

    @Override
    public String requestType() {
        return "upgrade";
    }

    @Override
    public ApplyResult apply(ApplyContext context) {
        MembershipChangeRequest request = context.request();
        Membership cu = context.membership();
        Long t = context.tenantId();
        OffsetDateTime at = context.appliedAt();
        nangCap.kiemConHan(request);

        OrderItem dong = phiYeuCau.donPhiCuaYeuCau(t, request.getId())
                .map(o -> don.dongCua(o.getId()).getFirst())
                .orElseThrow(() -> new StateConflictException("UPGRADE_NO_ORDER",
                        "Yêu cầu chưa có đơn tiền bù. Huỷ yêu cầu rồi gửi lại."));

        @SuppressWarnings("unchecked")
        List<Object[]> nguoi = em.createNativeQuery("""
                        select customer_id, relationship_label from membership_participants
                         where tenant_id = :t and membership_id = :m and (valid_until is null or valid_until > now())
                           and customer_id is not null
                         order by id""")
                .setParameter("t", t).setParameter("m", cu.getId()).getResultList();
        var participants = nguoi.stream().map(r -> GrantRequest.Participant.builder()
                .customerId(((Number) r[0]).longValue()).relationshipLabel((String) r[1]).build()).toList();
        var cap = grantService.grantAfterPayment(GrantRequest.builder()
                .orderItemId(dong.getId()).participants(participants)
                .idempotencyKey("upgrade-" + request.getId()).build());
        Membership moi = membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(t, dong.getId())
                .getFirst();
        if (cap.getInstanceCount() != 1) {
            throw new StateConflictException("UPGRADE_GRANT_FAILED", "Không cấp được đúng một gói mới.");
        }
        var thoiHan = HanDungGoi.cuaDong(dong);
        moi.setPreviousMembership(cu);
        moi.setStatus("active");
        moi.setActivatedAt(at);
        moi.setValidFrom(at);
        moi.setValidUntil(thoiHan.ketThuc(at));
        membershipRepository.save(moi);

        Tenant tenant = new Tenant();
        tenant.setId(t);
        MembershipChange change = membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenant)
                .membership(cu)
                .changeType("upgrade")
                .relatedOrderItem(dong)
                .oldValidUntil(cu.getValidUntil())
                .newValidUntil(moi.getValidUntil())
                .bonusDays(0)
                .bonusMonths(0)
                .reason(request.getReason())
                .approvedBy(userRepository.getReferenceById(request.getDecidedBy().getId()))
                .appliedAt(at)
                .idempotencyKey(request.getIdempotencyKey())
                .build());

        cu.setStatus("cancelled");
        cu.setScheduledActivationAt(null);
        membershipRepository.saveAndFlush(cu);
        em.flush();

        /* Người phụ trách (sale chăm sóc, PT) theo sang gói mới. */
        em.createNativeQuery("""
                        insert into membership_staff_assignments (tenant_id, membership_id, employee_id, assignment_role, valid_from)
                        select tenant_id, :moi, employee_id, assignment_role, now() from membership_staff_assignments
                         where tenant_id = :t and membership_id = :cu and (valid_until is null or valid_until > now())""")
                .setParameter("moi", moi.getId()).setParameter("t", t).setParameter("cu", cu.getId()).executeUpdate();
        int the = em.createNativeQuery("""
                        update access_tokens set revoked_at = now(), updated_at = now()
                         where tenant_id = :t and revoked_at is null and participant_id in
                               (select id from membership_participants where tenant_id = :t and membership_id = :cu)""")
                .setParameter("t", t).setParameter("cu", cu.getId()).executeUpdate();

        List<String> theoSau = new ArrayList<>();
        theoSau.add("Gói mới " + moi.getMembershipNo() + " thay gói " + cu.getMembershipNo());
        if (the > 0) theoSau.add(the + " mã vào cửa của gói cũ đã thu hồi, cấp lại cho gói mới");
        return new ApplyResult(change, List.copyOf(theoSau));
    }
}
