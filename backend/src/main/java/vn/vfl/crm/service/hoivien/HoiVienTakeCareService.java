package vn.vfl.crm.service.hoivien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.hoivien.TakeCareViews.GhiTakeCare;
import vn.vfl.crm.dto.hoivien.TakeCareViews.TakeCare;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Lịch sử take care hội viên (V63, 27/11/2026).
 *
 * <h2>Ai được ghi</h2>
 * Phải xem được hội viên ({@code MEMBER_VIEW} trong phạm vi), và:
 * <ul>
 *   <li>đang được giao chăm sóc một gói của hội viên ({@code membership_staff_assignments}): care_sale ghi
 *       vai trò {@code sale}, trainer ghi vai trò {@code pt};</li>
 *   <li>hoặc có {@code MEMBER_MANAGE} trong phạm vi hội viên (quản lý) — ghi được cả hai vai trò.</li>
 * </ul>
 * Người chăm sóc luôn là nhân viên của tài khoản đang ghi: không ghi hộ người khác.
 */
@Service
@RequiredArgsConstructor
public class HoiVienTakeCareService {

    static final String SALE = "sale";
    static final String PT = "pt";
    private static final ZoneId MUI_GIO = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final MemberRepository memberRepository;
    private final MemberScopeResolver scopeResolver;
    private final UserRepository userRepository;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public Paged<TakeCare> lichSu(Long memberId, String vaiTro, int page, int pageSize) {
        TenantUserPrincipal principal = requirePrincipal();
        Member member = loadInScope(principal, memberId);
        String loc = vaiTro == null || vaiTro.isBlank() ? null : vaiTro.trim();
        if (loc != null && !SALE.equals(loc) && !PT.equals(loc)) {
            throw ProblemException.field(400, "Vai trò không hợp lệ", "vaiTro", "Vai trò chỉ nhận sale hoặc pt");
        }
        int trang = Math.max(1, page);
        int co = Math.min(Math.max(1, pageSize), 100);
        Long t = principal.getActiveTenantId();

        long total = ((Number) em.createNativeQuery("""
                        select count(*) from member_take_cares
                         where tenant_id = :t and member_id = :m
                           and (cast(:vt as varchar) is null or care_role = cast(:vt as varchar))""")
                .setParameter("t", t).setParameter("m", member.getId()).setParameter("vt", loc)
                .getSingleResult()).longValue();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select tc.id, tc.care_role, tc.employee_id, e.full_name, tc.cared_at, tc.note, tc.created_at
                          from member_take_cares tc
                          join employees e on e.id = tc.employee_id
                         where tc.tenant_id = :t and tc.member_id = :m
                           and (cast(:vt as varchar) is null or tc.care_role = cast(:vt as varchar))
                         order by tc.cared_at desc, tc.id desc
                         limit :lim offset :off""")
                .setParameter("t", t).setParameter("m", member.getId()).setParameter("vt", loc)
                .setParameter("lim", co).setParameter("off", (trang - 1) * co)
                .getResultList();
        List<TakeCare> items = rows.stream().map(HoiVienTakeCareService::toView).toList();
        return new Paged<>(items, trang, co, total, (int) ((total + co - 1) / co));
    }

    @Transactional
    public TakeCare ghi(Long memberId, GhiTakeCare req) {
        TenantUserPrincipal principal = requirePrincipal();
        Member member = loadInScope(principal, memberId);

        String vaiTro = req.vaiTro() == null ? null : req.vaiTro().trim();
        if (!SALE.equals(vaiTro) && !PT.equals(vaiTro)) {
            throw ProblemException.field(400, "Vai trò không hợp lệ", "vaiTro", "Chọn vai trò Sale hoặc PT");
        }
        OffsetDateTime bayGio = OffsetDateTime.now(MUI_GIO);
        OffsetDateTime luc = req.thoiDiem() == null ? bayGio : req.thoiDiem();
        // Lệch đồng hồ máy khách vài giây không phải là "tương lai".
        if (luc.isAfter(bayGio.plusMinutes(5))) {
            throw ProblemException.field(400, "Thời điểm không hợp lệ", "thoiDiem",
                    "Thời điểm take care không được ở tương lai");
        }

        Long nhanVien = userRepository.findEmployeeIdByUserId(principal.getUserId())
                .orElseThrow(() -> new ProblemException(409,
                        "Tài khoản của bạn chưa gắn hồ sơ nhân viên nên chưa ghi take care được. "
                                + "Nhờ quản trị gắn tài khoản với nhân viên."));
        if (!duocGhi(principal, member, nhanVien).contains(vaiTro)) {
            throw new ProblemException(403, SALE.equals(vaiTro)
                    ? "Chỉ sale đang phụ trách hội viên này hoặc quản lý mới ghi take care vai trò Sale."
                    : "Chỉ PT đang phụ trách hội viên này hoặc quản lý mới ghi take care vai trò PT.");
        }

        String ghiChu = req.ghiChu().trim();
        Object[] r = (Object[]) em.createNativeQuery("""
                        insert into member_take_cares (tenant_id, member_id, employee_id, care_role, cared_at, note, created_by)
                        values (:t, :m, :e, :vt, :luc, :note, :u)
                        returning id, care_role, employee_id,
                                  (select full_name from employees where id = :e), cared_at, note, created_at""")
                .setParameter("t", principal.getActiveTenantId()).setParameter("m", member.getId())
                .setParameter("e", nhanVien).setParameter("vt", vaiTro).setParameter("luc", luc)
                .setParameter("note", ghiChu).setParameter("u", principal.getUserId())
                .getSingleResult();
        TakeCare view = toView(r);

        auditService.log("Member", member.getId(), "TAKE_CARE", null,
                Map.of("takeCareId", view.id(), "vaiTro", vaiTro, "employeeId", String.valueOf(nhanVien)),
                member.getHomeBranch() != null ? member.getHomeBranch().getId() : null);
        return view;
    }

    /** Vai trò người đang xem được ghi cho hội viên này (cho màn chi tiết). Gọi trong giao dịch. */
    public List<String> duocGhi(TenantUserPrincipal principal, Member member) {
        Optional<Long> nhanVien = userRepository.findEmployeeIdByUserId(principal.getUserId());
        return nhanVien.map(e -> duocGhi(principal, member, e)).orElse(List.of());
    }

    private List<String> duocGhi(TenantUserPrincipal principal, Member member, Long nhanVien) {
        if (coQuyenQuanLy(principal, member)) {
            return List.of(SALE, PT);
        }
        @SuppressWarnings("unchecked")
        List<String> vaiTro = em.createNativeQuery("""
                        select distinct a.assignment_role
                          from membership_participants pa
                          join memberships ms on ms.tenant_id = pa.tenant_id and ms.id = pa.membership_id
                          join membership_staff_assignments a on a.tenant_id = ms.tenant_id and a.membership_id = ms.id
                         where pa.tenant_id = :t and pa.customer_id = :c and a.employee_id = :e
                           and ms.status <> 'cancelled'
                           and a.valid_from <= now() and (a.valid_until is null or a.valid_until > now())""")
                .setParameter("t", principal.getActiveTenantId())
                .setParameter("c", member.getCustomer().getId())
                .setParameter("e", nhanVien)
                .getResultList();
        List<String> ra = new ArrayList<>(2);
        if (vaiTro.contains("care_sale")) ra.add(SALE);
        if (vaiTro.contains("trainer")) ra.add(PT);
        return ra;
    }

    private boolean coQuyenQuanLy(TenantUserPrincipal principal, Member member) {
        try {
            scopeResolver.requireMemberInScope(principal, member, MemberScopeResolver.PERM_MANAGE);
            return true;
        } catch (ResourceNotFoundException | vn.vfl.crm.exception.InsufficientScopeException e) {
            return false;
        }
    }

    private Member loadInScope(TenantUserPrincipal principal, Long id) {
        Member member = memberRepository.findByTenantIdAndId(principal.getActiveTenantId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Member", id));
        scopeResolver.requireMemberInScope(principal, member, MemberScopeResolver.PERM_VIEW);
        return member;
    }

    private static TakeCare toView(Object[] r) {
        return new TakeCare(String.valueOf(r[0]), (String) r[1], String.valueOf(r[2]), (String) r[3],
                HoiVienBoSungQuery.thoiDiem(r[4]), (String) r[5], HoiVienBoSungQuery.thoiDiem(r[6]));
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
