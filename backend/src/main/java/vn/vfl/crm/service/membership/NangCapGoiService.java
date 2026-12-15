package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.NangCapDtos;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.sales.DonKhongHopDongService;
import vn.vfl.crm.service.sales.pricing.ThueVat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MEM-08 — nâng cấp gói (chủ repo chốt 01/12/2026).
 *
 * <ul>
 *   <li>Gói hội viên: giá trị còn lại = đã trả × ngày còn ÷ tổng ngày mua.</li>
 *   <li>Gói PT: đã trả × buổi mua còn lại ÷ số buổi mua. Buổi tặng không có giá trị tiền.</li>
 *   <li>Khách bù = giá niêm yết gói đích (gồm VAT) − giá trị còn lại; âm thì không cho.</li>
 *   <li>Gói mới tính trọn thời hạn từ ngày áp dụng; gói cũ đóng lại.</li>
 *   <li>Số tiền chốt lúc GỬI yêu cầu (đề xuất đã gửi là bất biến), có hiệu lực {@value #SO_NGAY_GIU_GIA} ngày.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class NangCapGoiService {

    public static final int SO_NGAY_GIU_GIA = 7;

    @PersistenceContext
    private EntityManager em;

    private final MembershipRepository membershipRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final DonKhongHopDongService don;
    private final ObjectMapper objectMapper;

    public record BaoGia(BigDecimal giaTriConLai, BigDecimal giaGoiMoi, BigDecimal tienBu, Integer buoiConLai) {}

    private record GiaTri(BigDecimal tien, Integer buoiCon) {}

    /** Các gói đích chọn được cho một gói, kèm số tiền phải bù. */
    @Transactional(readOnly = true)
    public NangCapDtos.LuaChon luaChon(Long membershipId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Membership m = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        permissionEvaluator.requirePermission(TenantContext.getCurrentPrincipal(), ChangeRequestService.PERM_REQUEST,
                m.getOrderItem().getOrder().getBranch().getId());
        String chan = lyDoKhongDuoc(m);
        if (chan != null) return new NangCapDtos.LuaChon(chan, null, null, List.of());
        GiaTri gt = giaTri(m);
        List<NangCapDtos.GoiDich> ds = new ArrayList<>();
        for (ProductVersion pv : phienBanDich(m, null)) {
            BigDecimal gia = giaGom(pv);
            if (gia.compareTo(gt.tien()) < 0) continue;
            ds.add(new NangCapDtos.GoiDich(String.valueOf(pv.getId()), pv.getProduct().getName(), gia, gia.subtract(gt.tien())));
        }
        return new NangCapDtos.LuaChon(null, gt.tien(), gt.buoiCon(), ds);
    }

    /** Báo giá cho đúng một gói đích; không đủ điều kiện thì ném lỗi gắn vào ô gói đích. */
    @Transactional(readOnly = true)
    public BaoGia baoGia(Membership m, Long versionId) {
        String chan = lyDoKhongDuoc(m);
        if (chan != null) throw loi(chan);
        ProductVersion pv = phienBanDich(m, versionId).stream().findFirst()
                .orElseThrow(() -> loi("Gói đích không bán được cho gói này (khác loại, ngừng bán, không bán tại CLB "
                        + "hoặc ít người dùng hơn)."));
        GiaTri gt = giaTri(m);
        BigDecimal gia = giaGom(pv);
        if (gia.compareTo(gt.tien()) < 0) {
            throw loi("Gói đích rẻ hơn phần còn lại của gói đang dùng: chỉ hỗ trợ nâng lên.");
        }
        return new BaoGia(gt.tien(), gia, gia.subtract(gt.tien()), gt.buoiCon());
    }

    /** Yêu cầu được duyệt → đơn tiền bù (cả khi bù 0đ: dòng đơn là gốc của gói mới). */
    @Transactional
    public void lapDon(MembershipChangeRequest yc) {
        kiemConHan(yc);
        Membership m = yc.getMembership();
        ProductVersion pv = em.find(ProductVersion.class, so(yc, "targetProductVersionId").longValueExact());
        BigDecimal rate = pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate();
        BigDecimal chuaThue = so(yc, "tienBu").divide(BigDecimal.ONE.add(rate), 2, RoundingMode.HALF_UP);
        var goc = m.getOrderItem().getOrder();
        don.taoDon(goc.getBranch().getId(), goc.getCustomer().getId(), null, DonKhongHopDongService.KIND_SERVICE_FEE,
                yc.getId(), "Nâng cấp gói " + m.getMembershipNo(),
                List.of(new DonKhongHopDongService.Dong(pv, 1, chuaThue)));
    }

    /** Báo giá đã chốt còn dùng được không: chưa quá hạn giữ giá, gói PT chưa tập thêm buổi. */
    public void kiemConHan(MembershipChangeRequest yc) {
        if (yc.getRequestedAt().plusDays(SO_NGAY_GIU_GIA).isBefore(java.time.OffsetDateTime.now())) {
            throw new ProblemException(409, "Báo giá quá " + SO_NGAY_GIU_GIA + " ngày. Huỷ yêu cầu rồi gửi lại.",
                    null, "UPGRADE_QUOTE_EXPIRED");
        }
        String chan = lyDoKhongDuoc(yc.getMembership());
        if (chan != null) throw new ProblemException(409, chan, null, "UPGRADE_NOT_ALLOWED");
        BigDecimal buoi = so(yc, "buoiConLai");
        if (buoi != null && giaTri(yc.getMembership()).buoiCon() < buoi.intValue()) {
            throw new ProblemException(409, "Khách đã tập thêm sau khi báo giá. Huỷ yêu cầu rồi gửi lại.",
                    null, "UPGRADE_QUOTE_STALE");
        }
    }

    private BigDecimal so(MembershipChangeRequest yc, String khoa) {
        try {
            var node = objectMapper.readTree(yc.getProposal());
            return node.hasNonNull(khoa) ? new BigDecimal(node.get(khoa).asText()) : null;
        } catch (Exception e) {
            throw new ProblemException(409, "Yêu cầu nâng cấp thiếu báo giá. Huỷ rồi gửi lại.", null, "UPGRADE_NO_QUOTE");
        }
    }

    private static ProblemException loi(String message) {
        return ProblemException.field(409, message, "targetProductVersionId", message);
    }

    private static BigDecimal giaGom(ProductVersion pv) {
        return ThueVat.tuChuaThue(pv.getListPriceGross() == null ? BigDecimal.ZERO : pv.getListPriceGross(),
                pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate()).gross().setScale(0, RoundingMode.HALF_UP);
    }

    /** Vì sao gói này không nâng cấp được; null = được. */
    private String lyDoKhongDuoc(Membership m) {
        var item = m.getOrderItem();
        if (item == null || item.getProductVersion() == null) return "Gói không gắn đơn bán.";
        String loai = item.getProductVersion().getProduct().getProductType();
        if (!"membership".equals(loai) && !"pt_package".equals(loai)) return "Chỉ nâng cấp gói hội viên và gói PT.";
        if (!"active".equals(m.getStatus()) || m.getValidFrom() == null || m.getValidUntil() == null
                || !m.getValidUntil().isAfter(java.time.OffsetDateTime.now())) {
            return "Chỉ nâng cấp gói đang dùng và còn hạn.";
        }
        if (item.getQuantity() != null && item.getQuantity() > 1) {
            return "Dòng đơn mua nhiều gói cùng lúc chưa hỗ trợ nâng cấp.";
        }
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select count(*) from bookings b
                                  join sessions s on s.id = b.session_id
                                  join membership_entitlements e on e.id = b.entitlement_id
                                 where b.tenant_id = :t and e.membership_id = :m
                                   and b.status in ('pending', 'waitlisted', 'confirmed') and s.starts_at > now()),
                               (select count(*) from membership_freezes f
                                 where f.tenant_id = :t and f.membership_id = :m
                                   and f.status in ('requested', 'approved') and f.ends_at > now())""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("m", m.getId()).getSingleResult();
        if (((Number) r[0]).intValue() > 0) return "Gói còn lịch đã đặt. Huỷ hoặc hoàn thành lịch trước.";
        if (((Number) r[1]).intValue() > 0) return "Gói đang hoặc sắp bảo lưu. Xử lý bảo lưu trước.";
        BigDecimal phaiTra = item.getGrossAmount() == null ? BigDecimal.ZERO : item.getGrossAmount();
        if (daTra(item.getId()).add(BigDecimal.ONE).compareTo(phaiTra) < 0) {
            return "Gói đang dùng chưa thu đủ tiền. Thu hết công nợ trước.";
        }
        return null;
    }

    private BigDecimal daTra(Long orderItemId) {
        return new BigDecimal(em.createNativeQuery("""
                        select coalesce(sum(case when p.direction = 'receipt' then pa.gross_amount
                                                 else -pa.gross_amount end), 0)
                          from payment_allocations pa join payments p on p.id = pa.payment_id
                         where pa.tenant_id = :t and pa.order_item_id = :i and p.status = 'confirmed'""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("i", orderItemId)
                .getSingleResult().toString());
    }

    /** Giá trị tiền còn lại. Gói sinh từ lần nâng cấp trước tính cả phần đã cấn trừ. */
    private GiaTri giaTri(Membership m) {
        Long t = TenantContext.getCurrentTenantId();
        Long item = m.getOrderItem().getId();
        BigDecimal canTru = new BigDecimal(em.createNativeQuery("""
                        select coalesce(max(cast(r.proposal ->> 'giaTriConLai' as numeric)), 0)
                          from membership_change_requests r
                          join membership_changes c on c.id = r.applied_change_id
                         where r.tenant_id = :t and c.change_type = 'upgrade' and c.related_order_item_id = :i""")
                .setParameter("t", t).setParameter("i", item).getSingleResult().toString());
        BigDecimal tong = daTra(item).add(canTru);
        if (HanDungGoi.laGoiPt(m.getOrderItem().getProductVersion())) {
            Object[] r = (Object[]) em.createNativeQuery("""
                            select coalesce(sum(e.initial_units_snapshot), 0),
                                   coalesce(sum((select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                                  where u.entitlement_id = e.id)), 0),
                                   count(*) filter (where e.is_unlimited)
                              from membership_entitlements e
                             where e.tenant_id = :t and e.membership_id = :m and e.usage_kind = 'pt'""")
                    .setParameter("t", t).setParameter("m", m.getId()).getSingleResult();
            int mua = ((Number) r[0]).intValue();
            if (mua <= 0 || ((Number) r[2]).intValue() > 0) throw loi("Gói PT không có số buổi nên không quy đổi được.");
            Integer tang = m.getOrderItem().getBonusSessions();
            int conSo = ((Number) r[1]).intValue();
            /* Giá trị tính trên TỔNG buổi gồm buổi tặng: mỗi buổi cùng đơn giá = đã trả ÷ (mua + tặng). */
            int tongBuoi = mua + (tang == null ? 0 : tang);
            int con = Math.max(0, Math.min(conSo, tongBuoi));
            return new GiaTri(tong.multiply(BigDecimal.valueOf(con))
                    .divide(BigDecimal.valueOf(tongBuoi), 0, RoundingMode.HALF_UP), con);
        }
        Object[] r = (Object[]) em.createNativeQuery("""
                        select ((m.valid_from at time zone b.timezone)
                                  + make_interval(months => coalesce(v.duration_months, 0),
                                                  days => coalesce(v.duration_days, 0)))::date
                                 - (m.valid_from at time zone b.timezone)::date,
                               greatest(0, (m.valid_until at time zone b.timezone)::date
                                             - (now() at time zone b.timezone)::date)
                          from memberships m
                          join order_items oi on oi.id = m.order_item_id
                          join orders o on o.id = oi.order_id
                          join branches b on b.id = o.branch_id
                          join product_versions v on v.id = oi.product_version_id
                         where m.id = :m""")
                .setParameter("m", m.getId()).getSingleResult();
        int tongNgay = ((Number) r[0]).intValue();
        if (tongNgay <= 0) throw loi("Gói không có thời hạn nên không quy đổi được.");
        int con = Math.min(((Number) r[1]).intValue(), tongNgay);
        return new GiaTri(tong.multiply(BigDecimal.valueOf(con))
                .divide(BigDecimal.valueOf(tongNgay), 0, RoundingMode.HALF_UP), null);
    }

    /**
     * Giá trị còn lại của gói PT để gợi ý khi huỷ / chuyển nhượng: đã trả × buổi còn ÷ tổng buổi (gồm buổi tặng).
     * Null khi không phải gói PT hoặc không quy đổi được (không có số buổi, không giới hạn).
     */
    @Transactional(readOnly = true)
    public BigDecimal giaTriConLaiGoiPt(Membership m) {
        var item = m.getOrderItem();
        if (item == null || !HanDungGoi.laGoiPt(item.getProductVersion())) return null;
        try {
            return giaTri(m).tien();
        } catch (ProblemException e) {
            return null;
        }
    }

    /** Phiên bản đang bán, cùng loại sản phẩm, bán tại CLB, đủ chỗ cho số người đang dùng. */
    @SuppressWarnings("unchecked")
    private List<ProductVersion> phienBanDich(Membership m, Long versionId) {
        Long t = TenantContext.getCurrentTenantId();
        ProductVersion cu = m.getOrderItem().getProductVersion();
        List<Object> ids = em.createNativeQuery("""
                        select v.id from product_versions v
                          join products p on p.id = v.product_id
                         where v.tenant_id = :t and p.is_active and p.product_type = :loai and v.id <> :cu
                           and v.valid_from <= now() and (v.valid_to is null or v.valid_to > now())
                           and v.version_no = (select max(x.version_no) from product_versions x
                                                where x.product_id = v.product_id and x.valid_from <= now()
                                                  and (x.valid_to is null or x.valid_to > now()))
                           and (not exists (select 1 from plan_branch_access a where a.product_version_id = v.id)
                                or exists (select 1 from plan_branch_access a
                                            where a.product_version_id = v.id and a.branch_id = :b))
                           and coalesce(v.max_participants, 1) >= (select count(*) from membership_participants mp
                                where mp.membership_id = :m and (mp.valid_until is null or mp.valid_until > now()))
                           and coalesce(v.duration_months, 0) + coalesce(v.duration_days, 0) > 0
                           and (cast(:v as bigint) = 0 or v.id = :v)
                         order by v.list_price_gross, p.name""")
                .setParameter("t", t).setParameter("loai", cu.getProduct().getProductType())
                .setParameter("cu", cu.getId()).setParameter("b", m.getOrderItem().getOrder().getBranch().getId())
                .setParameter("m", m.getId()).setParameter("v", versionId == null ? 0L : versionId)
                .getResultList();
        return ids.stream().map(i -> em.find(ProductVersion.class, ((Number) i).longValue())).toList();
    }

    /** Đề xuất lưu kèm yêu cầu (bất biến sau khi gửi). */
    public static Map<String, Object> ghiBaoGia(Map<String, Object> proposal, BaoGia g) {
        proposal.put("giaTriConLai", g.giaTriConLai().toPlainString());
        proposal.put("giaGoiMoi", g.giaGoiMoi().toPlainString());
        proposal.put("tienBu", g.tienBu().toPlainString());
        if (g.buoiConLai() != null) proposal.put("buoiConLai", String.valueOf(g.buoiConLai()));
        return proposal;
    }
}
