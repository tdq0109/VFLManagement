package vn.vfl.crm.service.hoivien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.hoivien.HoiVienResponse.GoiConHan;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Phần bổ sung của một trang hội viên (27/11/2026): gói còn hạn, sale / PT đang được giao, lần take care gần
 * nhất theo vai trò. Ba câu cho cả trang — không một câu mỗi dòng.
 *
 * <p>"Còn hạn" = gói {@code active} hoặc {@code frozen} (bảo lưu) có {@code valid_until} sau thời điểm hỏi —
 * cùng luật với thứ tự sắp xếp trong {@code MemberRepository.search}. Gói được tính qua người dùng gói
 * ({@code membership_participants}), như bộ lọc gói và hàm trạng thái hội viên.
 */
@Component
public class HoiVienBoSungQuery {

    private static final ZoneId MUI_GIO = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    /** Bổ sung của một hội viên; các trường null / rỗng khi không có. */
    public record BoSung(List<GoiConHan> goiConHan, String ngayHetHan,
                         String saleTen, String ptTen,
                         OffsetDateTime saleLuc, String saleGhiChu,
                         OffsetDateTime ptLuc, String ptGhiChu) {
        public static final BoSung TRONG = new BoSung(List.of(), null, null, null, null, null, null, null);
    }

    public Map<Long, BoSung> cho(Long tenantId, Collection<Long> memberIds, OffsetDateTime bayGio) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<GoiConHan>> goi = new HashMap<>();
        Map<Long, OffsetDateTime> hetHanXaNhat = new HashMap<>();
        for (Object[] r : rows("""
                select m.id, oi.description_snapshot, ms.valid_until
                  from members m
                  join membership_participants pa on pa.tenant_id = m.tenant_id and pa.customer_id = m.customer_id
                  join memberships ms on ms.tenant_id = pa.tenant_id and ms.id = pa.membership_id
                  join order_items oi on oi.id = ms.order_item_id
                 where m.tenant_id = :t and m.id in (:ids)
                   and ms.status in ('active', 'frozen') and ms.valid_until > :bayGio
                 group by m.id, ms.id, oi.description_snapshot, ms.valid_until
                 order by m.id, ms.valid_until, ms.id""", tenantId, memberIds, bayGio)) {
            Long id = ((Number) r[0]).longValue();
            OffsetDateTime den = thoiDiem(r[2]);
            goi.computeIfAbsent(id, k -> new ArrayList<>()).add(new GoiConHan((String) r[1], ngay(den)));
            hetHanXaNhat.merge(id, den, (a, b) -> a.isAfter(b) ? a : b);
        }

        /* Người đang được giao trên một gói của hội viên. Nhiều người cùng vai trò: ưu tiên gói còn hạn,
           rồi gói hết hạn xa nhất, rồi lần giao mới nhất. */
        Map<Long, String> sale = new HashMap<>();
        Map<Long, String> pt = new HashMap<>();
        for (Object[] r : rows("""
                select distinct on (m.id, a.assignment_role) m.id, a.assignment_role, e.full_name
                  from members m
                  join membership_participants pa on pa.tenant_id = m.tenant_id and pa.customer_id = m.customer_id
                  join memberships ms on ms.tenant_id = pa.tenant_id and ms.id = pa.membership_id
                  join membership_staff_assignments a on a.tenant_id = ms.tenant_id and a.membership_id = ms.id
                  join employees e on e.id = a.employee_id
                 where m.tenant_id = :t and m.id in (:ids)
                   and ms.status <> 'cancelled'
                   and a.valid_from <= :bayGio and (a.valid_until is null or a.valid_until > :bayGio)
                 order by m.id, a.assignment_role,
                          (ms.status in ('active', 'frozen') and ms.valid_until > :bayGio) desc,
                          ms.valid_until desc nulls last, a.valid_from desc, a.id desc""",
                tenantId, memberIds, bayGio)) {
            Long id = ((Number) r[0]).longValue();
            ("trainer".equals(r[1]) ? pt : sale).put(id, (String) r[2]);
        }

        Map<Long, Object[]> lanSale = new HashMap<>();
        Map<Long, Object[]> lanPt = new HashMap<>();
        for (Object[] r : rows("""
                select distinct on (t.member_id, t.care_role) t.member_id, t.care_role, t.cared_at, t.note
                  from member_take_cares t
                 where t.tenant_id = :t and t.member_id in (:ids) and t.deleted_at is null
                 order by t.member_id, t.care_role, t.cared_at desc, t.id desc""", tenantId, memberIds, null)) {
            Long id = ((Number) r[0]).longValue();
            ("pt".equals(r[1]) ? lanPt : lanSale).put(id, r);
        }

        Map<Long, BoSung> ra = new HashMap<>();
        for (Long id : memberIds) {
            Object[] s = lanSale.get(id);
            Object[] p = lanPt.get(id);
            OffsetDateTime xa = hetHanXaNhat.get(id);
            ra.put(id, new BoSung(
                    goi.getOrDefault(id, List.of()),
                    xa == null ? null : ngay(xa),
                    sale.get(id), pt.get(id),
                    s == null ? null : thoiDiem(s[2]), s == null ? null : (String) s[3],
                    p == null ? null : thoiDiem(p[2]), p == null ? null : (String) p[3]));
        }
        return ra;
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, Long tenantId, Collection<Long> ids, OffsetDateTime bayGio) {
        var q = em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("ids", ids);
        if (bayGio != null) {
            q.setParameter("bayGio", bayGio);
        }
        return q.getResultList();
    }

    private static String ngay(OffsetDateTime t) {
        return t.atZoneSameInstant(MUI_GIO).toLocalDate().toString();
    }

    /** Hibernate 6 trả {@code timestamptz} là {@link java.time.Instant} hoặc {@link OffsetDateTime} tuỳ cấu hình. */
    static OffsetDateTime thoiDiem(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof java.time.Instant i) return i.atZone(MUI_GIO).toOffsetDateTime();
        if (v instanceof java.sql.Timestamp ts) return ts.toInstant().atZone(MUI_GIO).toOffsetDateTime();
        if (v instanceof java.time.ZonedDateTime z) return z.toOffsetDateTime();
        throw new IllegalStateException("Kiểu thời điểm không hỗ trợ: " + v.getClass());
    }
}
