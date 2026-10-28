package vn.vfl.crm.service.baocao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.pos.CaThuNganService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Báo cáo chốt ngày của một CLB (RPT-09, SRS v2.2 — sau demo 24/10/2026).
 *
 * <p>Mọi số tính theo NGÀY của CLB (giờ CLB):
 * <ul>
 *   <li>Lượt check-in: {@code access_visits} vào trong ngày (cả lượt ngoại lệ, nhập bù).</li>
 *   <li>Gói đang còn hạn: gói {@code active} / {@code frozen} bán tại CLB, hết hạn sau cuối ngày (hoặc không hạn).</li>
 *   <li>Lớp nhóm trong ngày: buổi {@code group_class} không huỷ.</li>
 *   <li>Lead mới: lead tạo trong ngày tại CLB.</li>
 *   <li>Khách đến theo hẹn của Sale: lịch hẹn tư vấn trong ngày đã "Đã đến", tách theo nhân viên tiếp.</li>
 *   <li>Walk-in: lượt khách đến CLB trong ngày không có lịch hẹn "Đã đến" cùng ngày của cùng khách.</li>
 *   <li>Tập thử F0 / FA: buổi thử (is_trial) trong ngày, buổi thứ nhất / thứ hai của lead, không huỷ.</li>
 *   <li>Tổng show PT: buổi PT (không phải buổi thử) trong ngày khách đã vào tập (đã check-in / hoàn thành).</li>
 *   <li>Doanh số = tiền thu ĐÃ XÁC NHẬN trong ngày (khách đã chọn — không phải giá trị hợp đồng ký), chia theo
 *       nhóm sản phẩm qua phân bổ khoản thu xuống dòng đơn: Sale (gói hội viên / lớp / vé ngày / vé trải nghiệm /
 *       phí dịch vụ), PT, Bán lẻ, Bơi. Ngày của khoản thu = ngày làm việc của ca (tiền mặt) hoặc ngày thu theo
 *       giờ CLB — cùng luật màn Tổng quan. Tổng doanh số ngày = thu − hoàn đã chi trong ngày.</li>
 * </ul>
 * Quyền: một trong REPORT_OPERATION / REPORT_FINANCE / REPORT_SALES tại CLB. Phần doanh số chỉ hiện khi có
 * REPORT_FINANCE hoặc REPORT_SALES.
 */
@Service
public class BaoCaoChotNgayService {

    /** Có khoảng trắng đầu: text block cắt khoảng trắng cuối dòng của đoạn đứng trước ("and "). */
    private static final String SQL_NGAY_PHIEU = " coalesce(cs.business_date, (p.paid_at at time zone b.timezone)::date)";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;

    public BaoCaoChotNgayService(PermissionEvaluator permissionEvaluator) {
        this.permissionEvaluator = permissionEvaluator;
    }

    public record TheoNguoi(String nhanVienId, String ten, int so) {}

    public record GoiConHan(int tong, int hoiVien, int pt, int khac) {}

    public record DoanhSo(long sale, long pt, long banLe, long boi, long khac, long hoan, long tong,
                          long tienMat, long chuyenKhoan, long the) {}

    public record BaoCaoNgay(String ngay, String locationId, String locationTen, int luotCheckIn, int khachCheckIn,
                             GoiConHan goiConHan, int lopNhomTrongNgay, int leadMoi, int khachDenTheoHen,
                             List<TheoNguoi> theoHenCuaSale, int walkIn, int tapThuF0, int tapThuFa, int tapThuDaTap,
                             int showPt, DoanhSo doanhSo) {}

    @Transactional(readOnly = true)
    public BaoCaoNgay xem(String locationId, String ngay) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        long t = p.getActiveTenantId();
        long b = CaThuNganService.idBatBuoc(locationId, "locationId");
        boolean taiChinh = permissionEvaluator.hasPermission(p, "REPORT_FINANCE", b)
                || permissionEvaluator.hasPermission(p, "REPORT_SALES", b);
        if (!taiChinh && !permissionEvaluator.hasPermission(p, "REPORT_OPERATION", b)) {
            throw new ProblemException(403, "Bạn không có quyền xem báo cáo ở CLB này.");
        }
        List<?> br = em.createNativeQuery("select name, timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", t).setParameter("b", b).getResultList();
        if (br.isEmpty()) throw ProblemException.notFound("Không tìm thấy CLB.");
        Object[] clb = (Object[]) br.getFirst();
        ZoneId z;
        try {
            z = ZoneId.of((String) clb[1]);
        } catch (RuntimeException e) {
            z = ZoneId.of("Asia/Ho_Chi_Minh");
        }
        LocalDate d;
        try {
            d = LeadFlow.trimToNull(ngay) == null ? LocalDate.now(z) : LocalDate.parse(ngay.trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "ngay", "Ngày dạng YYYY-MM-DD.");
        }

        Object[] vao = mot("""
                select count(*), count(distinct coalesce(v.customer_id, mp.customer_id))
                  from access_visits v join branches b on b.id = v.branch_id
                  left join membership_participants mp on mp.id = v.participant_id
                 where v.tenant_id = :t and v.branch_id = :b and (v.checked_in_at at time zone b.timezone)::date = :d""", t, b, d);

        Object[] goi = mot("""
                select count(*),
                       count(*) filter (where pr.product_type = 'membership'),
                       count(*) filter (where pr.product_type = 'pt_package'),
                       count(*) filter (where pr.product_type not in ('membership', 'pt_package'))
                  from memberships m
                  join order_items oi on oi.id = m.order_item_id
                  join orders o on o.id = oi.order_id
                  join branches b on b.id = o.branch_id
                  join product_versions pv on pv.id = oi.product_version_id
                  join products pr on pr.id = pv.product_id
                 where m.tenant_id = :t and o.branch_id = :b and m.status in ('active', 'frozen')
                   and (m.valid_until is null or (m.valid_until at time zone b.timezone)::date > :d)
                   and (m.valid_from is null or (m.valid_from at time zone b.timezone)::date <= :d)""", t, b, d);

        int lop = so(mot("""
                select count(*) from sessions s join branches b on b.id = s.branch_id
                 where s.tenant_id = :t and s.branch_id = :b and s.session_kind = 'group_class' and s.status <> 'cancelled'
                   and (s.starts_at at time zone b.timezone)::date = :d""", t, b, d)[0]);

        int leadMoi = so(mot("""
                select count(*) from leads l join branches b on b.id = l.branch_id
                 where l.tenant_id = :t and l.branch_id = :b and (l.created_at at time zone b.timezone)::date = :d""", t, b, d)[0]);

        @SuppressWarnings("unchecked")
        List<Object[]> henRows = em.createNativeQuery("""
                select a.employee_id, coalesce(e.full_name, '—'), count(*)
                  from consultation_appointments a join branches b on b.id = a.branch_id
                  left join employees e on e.id = a.employee_id
                 where a.tenant_id = :t and a.branch_id = :b and a.status = 'arrived'
                   and (a.starts_at at time zone b.timezone)::date = :d
                 group by a.employee_id, e.full_name order by count(*) desc""")
                .setParameter("t", t).setParameter("b", b).setParameter("d", d).getResultList();
        List<TheoNguoi> theoSale = new ArrayList<>();
        int theoHen = 0;
        for (Object[] r : henRows) {
            int n = so(r[2]);
            theoHen += n;
            theoSale.add(new TheoNguoi(r[0] == null ? null : String.valueOf(((Number) r[0]).longValue()), (String) r[1], n));
        }

        int walkIn = so(mot("""
                select count(*) from club_visits v join branches b on b.id = v.branch_id
                 where v.tenant_id = :t and v.branch_id = :b and (v.arrived_at at time zone b.timezone)::date = :d
                   and not exists (select 1 from consultation_appointments a
                                    where a.tenant_id = v.tenant_id and a.customer_id = v.customer_id and a.status = 'arrived'
                                      and (a.starts_at at time zone b.timezone)::date = :d)""", t, b, d)[0]);

        Object[] thu = mot("""
                select count(*) filter (where coalesce(bk.trial_session_no, 1) = 1),
                       count(*) filter (where bk.trial_session_no = 2),
                       count(*) filter (where bk.status = 'completed')
                  from bookings bk join sessions s on s.id = bk.session_id join branches b on b.id = s.branch_id
                 where bk.tenant_id = :t and s.branch_id = :b and bk.is_trial and bk.status <> 'cancelled'
                   and (s.starts_at at time zone b.timezone)::date = :d""", t, b, d);

        int showPt = so(mot("""
                select count(*) from bookings bk join sessions s on s.id = bk.session_id join branches b on b.id = s.branch_id
                 where bk.tenant_id = :t and s.branch_id = :b and s.session_kind = 'pt' and not bk.is_trial
                   and bk.status in ('checked_in', 'completed') and (s.starts_at at time zone b.timezone)::date = :d""", t, b, d)[0]);

        DoanhSo ds = null;
        if (taiChinh) {
            Object[] nhom = mot("""
                    with thu as (
                      select p.id, p.amount, p.method from payments p
                        join orders o on o.id = p.order_id join branches b on b.id = o.branch_id
                        left join cash_sessions cs on cs.id = p.cash_session_id
                       where p.tenant_id = :t and o.branch_id = :b and p.status = 'confirmed' and p.direction = 'receipt'
                         and """ + SQL_NGAY_PHIEU + """
                     = :d
                    ), pb as (
                      select a.payment_id, a.gross_amount,
                             case when pr.product_type = 'pt_package' or pr.revenue_category = 'PT' then 'pt'
                                  when pr.product_type = 'pool_ticket' then 'boi'
                                  when pr.product_type = 'retail' or pr.revenue_category = 'RETAIL' then 'ban_le'
                                  else 'sale' end as nhom
                        from payment_allocations a
                        join thu on thu.id = a.payment_id
                        join order_items oi on oi.id = a.order_item_id
                        join product_versions pv on pv.id = oi.product_version_id
                        join products pr on pr.id = pv.product_id
                    )
                    select coalesce((select sum(gross_amount) from pb where nhom = 'sale'), 0),
                           coalesce((select sum(gross_amount) from pb where nhom = 'pt'), 0),
                           coalesce((select sum(gross_amount) from pb where nhom = 'ban_le'), 0),
                           coalesce((select sum(gross_amount) from pb where nhom = 'boi'), 0),
                           coalesce((select sum(amount) from thu), 0) - coalesce((select sum(gross_amount) from pb), 0),
                           coalesce((select sum(amount) from thu where method = 'cash'), 0),
                           coalesce((select sum(amount) from thu where method = 'bank_transfer'), 0),
                           coalesce((select sum(amount) from thu where method = 'card'), 0)""", t, b, d);
            long hoan = vnd(mot("""
                    select coalesce(sum(p.amount), 0) from payments p
                      join orders o on o.id = p.order_id join branches b on b.id = o.branch_id
                      left join cash_sessions cs on cs.id = p.cash_session_id
                     where p.tenant_id = :t and o.branch_id = :b and p.status = 'confirmed' and p.direction = 'refund'
                       and """ + SQL_NGAY_PHIEU + " = :d", t, b, d)[0]);
            long sale = vnd(nhom[0]), pt = vnd(nhom[1]), banLe = vnd(nhom[2]), boi = vnd(nhom[3]),
                    khac = Math.max(0, vnd(nhom[4]));
            ds = new DoanhSo(sale, pt, banLe, boi, khac, hoan, sale + pt + banLe + boi + khac - hoan,
                    vnd(nhom[5]), vnd(nhom[6]), vnd(nhom[7]));
        }

        return new BaoCaoNgay(d.toString(), String.valueOf(b), (String) clb[0], so(vao[0]), so(vao[1]),
                new GoiConHan(so(goi[0]), so(goi[1]), so(goi[2]), so(goi[3])), lop, leadMoi, theoHen, theoSale,
                walkIn, so(thu[0]), so(thu[1]), so(thu[2]), showPt, ds);
    }

    private Object[] mot(String sql, long t, long b, LocalDate d) {
        Object r = em.createNativeQuery(sql).setParameter("t", t).setParameter("b", b).setParameter("d", d).getSingleResult();
        return r instanceof Object[] a ? a : new Object[]{r};
    }

    private static int so(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal x) return x.setScale(0, RoundingMode.HALF_UP).longValue();
        return ((Number) o).longValue();
    }
}
