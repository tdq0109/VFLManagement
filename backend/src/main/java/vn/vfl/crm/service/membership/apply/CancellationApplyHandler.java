package vn.vfl.crm.service.membership.apply;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.sales.CreditNote;
import vn.vfl.crm.entity.sales.CreditNoteItem;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.CreditNoteItemRepository;
import vn.vfl.crm.repository.CreditNoteRepository;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.HuyGoiLuat;
import vn.vfl.crm.service.sales.contract.HopDongChamDutService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Áp dụng yêu cầu huỷ gói — MEM-10 (gói hội viên) và PTP-09 (gói PT), đợt C.
 *
 * <p>Dispatcher đã khoá yêu cầu + gói, đã kiểm quyền {@code PACKAGE_CHANGE_APPLY}, trạng thái
 * {@code approved}, ngày hiệu lực đã tới và gói không đổi từ lúc lập yêu cầu. Lớp này chỉ làm phần
 * riêng của huỷ gói, tất cả trong transaction của dispatcher — lỗi ở bước nào thì cả lần áp dụng
 * quay lui, không có gói "huỷ một nửa".
 *
 * <h2>Những gì xảy ra</h2>
 * <ol>
 *   <li>Gói → {@code cancelled}. GIỮ nguyên ngày ({@code valid_from/valid_until}) và không xoá gì:
 *       gói đã huỷ vẫn là lịch sử bán hàng. Quyền sử dụng mất ngay vì mọi phép kiểm vào cửa / đặt
 *       lịch đều đòi gói {@code active}.</li>
 *   <li>Một dòng {@code membership_changes} {@code cancellation} — nguồn của giao dịch huỷ; trigger
 *       {@code crm_guard_membership_request} buộc {@code approved_by = decided_by} và
 *       {@code applied_at} trùng của yêu cầu.</li>
 *   <li>Huỷ mọi lịch tương lai (PT và lớp) của gói, KHÔNG trừ buổi: chỉ đổi trạng thái booking
 *       về {@code cancelled} và nhả {@code reserved_units} — y như đường huỷ buổi của
 *       {@code LichPtService} khi huỷ trước giờ, không bao giờ ghi {@code consume}. Số buổi còn lại
 *       của gói PT vì thế giữ nguyên trong sổ (PTP-09).</li>
 *   <li>Đơn còn nợ → một ĐỀ XUẤT giảm công nợ ({@code credit_notes} {@code draft},
 *       {@code source='huy_goi'}) cho dòng đơn của gói (PAY-14). Không tự duyệt: four-eyes là của
 *       màn duyệt giảm công nợ, không phải của người áp dụng huỷ.</li>
 *   <li>Gọi {@link HopDongChamDutService#chamDutNeuMoiGoiDaHuy} — hợp đồng "Đã chấm dứt" khi MỌI
 *       gói của đơn đã huỷ (luật của c_hopdong).</li>
 * </ol>
 *
 * <p><strong>Không tự sinh hoàn tiền</strong> (AC-046): hoàn là một yêu cầu riêng do Quản lý CLB
 * lập sau đó (PAY-09), gắn với yêu cầu huỷ đã {@code applied} này.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CancellationApplyHandler implements ChangeRequestApplyHandler {

    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final CreditNoteRepository creditNoteRepository;
    private final CreditNoteItemRepository creditNoteItemRepository;
    private final UserRepository userRepository;
    private final HopDongChamDutService hopDongChamDutService;
    private final AuditService auditService;

    @PersistenceContext
    private EntityManager em;

    @Override
    public String requestType() {
        return "cancellation";
    }

    @Override
    public ApplyResult apply(ApplyContext context) {
        MembershipChangeRequest request = context.request();
        Membership membership = context.membership();
        Long tenantId = context.tenantId();
        Long actorId = context.principal().getUserId();
        OffsetDateTime at = context.appliedAt();

        /* Kiểm lại lúc áp dụng (MEM-12: "lúc áp dụng, hệ thống kiểm tra lại điều kiện"). Guard đã
           chặn gói đổi từ lúc lập yêu cầu, nhưng yêu cầu có thể đã được lập trên một gói lúc ấy
           đã ở trạng thái không huỷ được (dữ liệu cũ trước đợt C). */
        boolean laGoiPt = HuyGoiLuat.laGoiPt(membership);
        if (!HuyGoiLuat.huyDuoc(membership.getStatus(), laGoiPt)) {
            throw new ProblemException(409, "Không huỷ được gói ở trạng thái " + membership.getStatus() + ".",
                    null, "CANCEL_NOT_ALLOWED");
        }

        String trangThaiCu = membership.getStatus();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        MembershipChange change = membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenant)
                .membership(membership)
                .changeType("cancellation")
                .oldValidUntil(membership.getValidUntil())
                .newValidUntil(membership.getValidUntil())
                .bonusDays(0)
                .bonusMonths(0)
                .reason(request.getReason())
                // Trigger đòi đúng người đã DUYỆT, không phải người bấm áp dụng.
                .approvedBy(userRepository.getReferenceById(request.getDecidedBy().getId()))
                .appliedAt(at)
                .idempotencyKey(request.getIdempotencyKey())
                .build());

        membership.setStatus("cancelled");
        // ck_memberships_scheduled_at: mốc hẹn chỉ được có khi đang 'scheduled'.
        membership.setScheduledActivationAt(null);
        membershipRepository.saveAndFlush(membership);

        int bao = huyBaoLuuChuaDung(tenantId, membership.getId());
        int lich = huyLichTuongLai(tenantId, membership.getId(), actorId, at,
                "Huỷ gói " + membership.getMembershipNo() + ": " + request.getReason());

        OrderItem item = membership.getOrderItem();
        Order order = item.getOrder();
        String deXuat = deXuatGiamCongNo(tenantId, order, item, request, actorId);

        /* Đẩy mọi thay đổi xuống DB TRƯỚC khi gọi c_hopdong: thân của họ đọc trạng thái gói bằng
           SQL, và phải thấy gói này đã 'cancelled'. */
        em.flush();
        boolean chamDut = hopDongChamDutService.chamDutNeuMoiGoiDaHuy(
                tenantId, order.getId(), actorId, request.getReason());

        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("status", trangThaiCu);
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("status", "cancelled");
        sau.put("changeRequestId", String.valueOf(request.getId()));
        sau.put("loaiGoi", laGoiPt ? "pt_package" : "membership");
        sau.put("benKhoiXuong", String.valueOf(request.getCancelInitiator()));
        sau.put("lichDaHuy", lich);
        sau.put("baoLuuDaHuy", bao);
        sau.put("deXuatGiamCongNo", deXuat == null ? "khong" : deXuat);
        // Ghi cả lời gọi lẫn kết quả: ở vùng thử (thân c_hopdong rỗng) vẫn thấy được là đã gọi.
        sau.put("goiChamDutHopDong", true);
        sau.put("hopDongChamDut", chamDut);
        sau.put("hoanTien", "khong-tu-sinh");
        auditService.log("Membership", membership.getId(), "MEMBERSHIP_CANCEL", truoc, sau,
                order.getBranch() != null ? order.getBranch().getId() : null);

        List<String> theoSau = new ArrayList<>();
        theoSau.add("Hoàn tiền (nếu có) lập riêng qua yêu cầu hoàn — không tự sinh (AC-046)");
        if (deXuat != null) {
            theoSau.add("Đề xuất giảm công nợ " + deXuat + " chờ duyệt (PAY-14)");
        }
        log.info("Huỷ gói {} (yêu cầu {}): {} lịch huỷ, hợp đồng chấm dứt = {}",
                membership.getId(), request.getId(), lich, chamDut);
        return new ApplyResult(change, List.copyOf(theoSau));
    }

    /**
     * Bảo lưu chưa bắt đầu (chờ duyệt / đã duyệt nhưng chưa tới ngày) của gói đã huỷ thì không còn
     * ý nghĩa — huỷ luôn để lượt quét bảo lưu không đụng tới gói này nữa. Bảo lưu đã bắt đầu giữ
     * nguyên làm lịch sử.
     */
    private int huyBaoLuuChuaDung(Long tenantId, Long membershipId) {
        return em.createNativeQuery("""
                        update membership_freezes set status = 'cancelled', updated_at = now()
                         where tenant_id = :t and membership_id = :m
                           and (status = 'requested' or (status = 'approved' and starts_at > now()))
                        """)
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .executeUpdate();
    }

    /**
     * Huỷ lịch tương lai của gói, không trừ buổi.
     *
     * <p>Bắt chước {@code LichPtService.huy}: booking → {@code cancelled}, {@code reserved_units = 0},
     * {@code cancelled_at}, {@code cancel_reason}; một dòng {@code booking_events} cho mỗi booking.
     * Buổi PT (một kèm một) không còn ai thì huỷ luôn buổi để HLV được giải phóng giờ; buổi lớp
     * vẫn giữ cho người khác.
     */
    private int huyLichTuongLai(Long tenantId, Long membershipId, Long actorId,
                                OffsetDateTime at, String lyDo) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select b.id, b.status, b.session_id, s.session_kind
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                          join membership_entitlements e on e.tenant_id = b.tenant_id and e.id = b.entitlement_id
                         where b.tenant_id = :t and e.membership_id = :m
                           and b.status in ('pending', 'waitlisted', 'confirmed')
                           and s.starts_at > :at
                         order by b.id
                           for update of b
                        """)
                .setParameter("t", tenantId).setParameter("m", membershipId).setParameter("at", at)
                .getResultList();
        for (Object[] r : rows) {
            long bookingId = ((Number) r[0]).longValue();
            String tu = (String) r[1];
            long sessionId = ((Number) r[2]).longValue();
            em.createNativeQuery("""
                            update bookings set status = 'cancelled', reserved_units = 0, cancelled_at = now(),
                                   cancel_reason = :ly, updated_at = now()
                             where tenant_id = :t and id = :b
                            """)
                    .setParameter("ly", lyDo).setParameter("t", tenantId).setParameter("b", bookingId)
                    .executeUpdate();
            em.createNativeQuery("""
                            insert into booking_events (tenant_id, booking_id, from_status, to_status, actor_user_id,
                                                        reason, event_type)
                            values (:t, :b, :tu, 'cancelled', :u, :ly, 'status')
                            """)
                    .setParameter("t", tenantId).setParameter("b", bookingId).setParameter("tu", tu)
                    .setParameter("u", actorId).setParameter("ly", lyDo)
                    .executeUpdate();
            if ("pt".equals(r[3])) {
                em.createNativeQuery("""
                                update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now()
                                 where tenant_id = :t and id = :s and status = 'scheduled'
                                   and not exists (select 1 from bookings o
                                                    where o.tenant_id = sessions.tenant_id and o.session_id = sessions.id
                                                      and o.status <> 'cancelled')
                                """)
                        .setParameter("ly", lyDo).setParameter("t", tenantId).setParameter("s", sessionId)
                        .executeUpdate();
            }
        }
        return rows.size();
    }

    /**
     * Đơn còn nợ lúc huỷ → đề xuất giảm công nợ cho phần còn nợ của dòng đơn sinh ra gói (MEM-10:
     * "các kỳ trả góp chưa trả được đóng bằng một đề xuất giảm công nợ").
     *
     * <p>Số đề xuất = min(còn phải trả của đơn theo {@code v_cong_no_don}, giá trị dòng). Thuế tách
     * theo tỷ lệ thuế của chính dòng đơn để net + VAT = tổng (CHECK của bảng). Mỗi yêu cầu huỷ tối
     * đa một đề xuất (số chứng từ suy từ id yêu cầu) — áp dụng lặp không sinh thêm.
     *
     * @return số chứng từ đề xuất, hoặc {@code null} khi đơn không còn nợ
     */
    private String deXuatGiamCongNo(Long tenantId, Order order, OrderItem item,
                                    MembershipChangeRequest request, Long actorId) {
        @SuppressWarnings("unchecked")
        List<Object> no = em.createNativeQuery(
                        "select con_phai_tra from v_cong_no_don where tenant_id = :t and order_id = :o")
                .setParameter("t", tenantId).setParameter("o", order.getId())
                .getResultList();
        BigDecimal conNo = no.isEmpty() || no.get(0) == null ? BigDecimal.ZERO : (BigDecimal) no.get(0);
        BigDecimal giaDong = item.getGrossAmount() == null ? BigDecimal.ZERO : item.getGrossAmount();
        BigDecimal soTien = conNo.min(giaDong).setScale(2, RoundingMode.HALF_UP);
        if (soTien.signum() <= 0) {
            return null;
        }
        String so = "GCN-HG-" + request.getId();
        @SuppressWarnings("unchecked")
        List<Object> daCo = em.createNativeQuery(
                        "select id from credit_notes where tenant_id = :t and credit_note_no = :so")
                .setParameter("t", tenantId).setParameter("so", so).getResultList();
        if (!daCo.isEmpty()) {
            return so;
        }
        BigDecimal thue = BigDecimal.ZERO;
        if (item.getTaxAmount() != null && giaDong.signum() > 0) {
            thue = soTien.multiply(item.getTaxAmount()).divide(giaDong, 2, RoundingMode.HALF_UP);
        }
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        CreditNote cn = creditNoteRepository.save(CreditNote.builder()
                .tenant(tenant)
                .creditNoteNo(so)
                .order(order)
                .status("draft")
                .reason("Đề xuất giảm công nợ do huỷ gói (yêu cầu #" + request.getId() + "): "
                        + request.getReason())
                .requestedBy(actorId)
                .source("huy_goi")
                .membershipChangeRequestId(request.getId())
                .build());
        creditNoteItemRepository.save(CreditNoteItem.builder()
                .tenant(tenant)
                .creditNote(cn)
                .orderItem(item)
                .grossAmount(soTien)
                .taxAmount(thue)
                .netAmount(soTien.subtract(thue))
                .build());
        auditService.log("CreditNote", cn.getId(), "CREDIT_NOTE_PROPOSE", null,
                Map.of("soChungTu", so, "soTien", soTien.toPlainString(), "nguon", "huy_goi",
                        "changeRequestId", String.valueOf(request.getId())),
                order.getBranch() != null ? order.getBranch().getId() : null);
        return so;
    }
}
