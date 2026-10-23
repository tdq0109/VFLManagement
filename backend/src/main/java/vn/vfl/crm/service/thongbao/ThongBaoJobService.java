package vn.vfl.crm.service.thongbao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Sinh thông báo / việc cho từng vai trò (SYS-05, kế hoạch việc 29) — chạy theo lịch mỗi 5 phút.
 *
 * <table>
 *   <tr><th>Sự kiện</th><th>Người nhận</th><th>Đóng khi</th></tr>
 *   <tr><td>{@code lead.moi} — Lead mới giao</td><td>Sale phụ trách</td><td>Lead qua Đã giao</td></tr>
 *   <tr><td>{@code lead.chua_giao} — Lead chưa có Sale</td><td>người giữ LEAD_ASSIGN tại CLB</td><td>đã giao</td></tr>
 *   <tr><td>{@code lead.sla} — quá 30 phút chưa liên hệ lần đầu (CRM-05)</td><td>Sale + LEAD_ASSIGN</td><td>đã liên hệ</td></tr>
 *   <tr><td>{@code lead.qua_han} — quá hạn chăm sóc (next_follow_up_at)</td><td>Sale</td><td>dời hạn / đóng</td></tr>
 *   <tr><td>{@code lich_pt.cho_xac_nhan}</td><td>HLV của buổi + BOOKING_CONFIRM tại CLB</td><td>xác nhận / huỷ</td></tr>
 *   <tr><td>{@code goi.sap_het_han} — Lead tái tục mở (REN)</td><td>Sale phụ trách (chưa có: LEAD_ASSIGN)</td><td>Lead đóng</td></tr>
 *   <tr><td>{@code duyet.*} — yêu cầu chờ duyệt</td><td>người giữ quyền duyệt tương ứng tại CLB</td><td>đã quyết định</td></tr>
 * </table>
 *
 * <p>SLA ở đây đếm theo giờ thực, chưa trừ giờ đóng cửa CLB (CRM-05 nói theo giờ hoạt động) — màn
 * SLA của vận hành Lead vẫn là nơi tính chuẩn; chuông chỉ nhắc.
 *
 * <p>Loại trừ khỏi {@code TenantContextAspect} và tự đặt {@code crm.tenant_id}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ThongBaoJobService {

    @PersistenceContext
    private EntityManager em;

    private final ThongBaoGhi ghi;

    @Transactional
    public int sinh(Long tenantId) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        int n = 0;
        n += leadMoi(tenantId);
        n += leadSla(tenantId);
        n += lichPtChoXacNhan(tenantId);
        n += goiSapHetHan(tenantId);
        n += choDuyet(tenantId);
        return n;
    }

    /* ─────────────────────────────── Lead ─────────────────────────────── */

    private int leadMoi(Long t) {
        int n = 0;
        List<Long> moi = new ArrayList<>();
        List<Long> chuaGiao = new ArrayList<>();
        for (Object[] r : rows("""
                select l.id, l.branch_id, l.assigned_sale_id, c.full_name, l.stage
                  from leads l join customers c on c.id = l.customer_id
                 where l.tenant_id = :t and l.stage in ('new', 'assigned')
                   and l.created_at > now() - interval '14 days'""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            Long sale = soN(r[2]);
            if (sale != null) {
                moi.add(id);
                n += ghi.gui(t, ghi.taiKhoanCuaNhanVien(t, sale), new ThongBaoGhi.Viec("lead.moi", "lead", id, b,
                        "info", "Lead mới: " + r[3], "Liên hệ khách trong 30 phút (CRM-05).", null));
            } else {
                chuaGiao.add(id);
                n += ghi.gui(t, ghi.nguoiCoQuyen(t, "LEAD_ASSIGN", b), new ThongBaoGhi.Viec("lead.chua_giao", "lead", id, b,
                        "warning", "Lead chưa giao Sale: " + r[3], "Giao Sale phụ trách cho lead này.", null));
            }
        }
        ghi.dongNgoai(t, "lead.moi", moi);
        ghi.dongNgoai(t, "lead.chua_giao", chuaGiao);
        return n;
    }

    private int leadSla(Long t) {
        int n = 0;
        List<Long> sla = new ArrayList<>();
        for (Object[] r : rows("""
                select l.id, l.branch_id, l.assigned_sale_id, c.full_name
                  from leads l join customers c on c.id = l.customer_id
                 where l.tenant_id = :t and l.stage in ('new', 'assigned')
                   and l.created_at < now() - interval '30 minutes'
                   and not exists (select 1 from lead_activities a where a.lead_id = l.id
                                    and a.activity_type in ('call', 'message', 'meeting'))""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            sla.add(id);
            Set<Long> nhan = new LinkedHashSet<>(ghi.taiKhoanCuaNhanVien(t, soN(r[2])));
            nhan.addAll(ghi.nguoiCoQuyen(t, "LEAD_ASSIGN", b));
            n += ghi.gui(t, nhan, new ThongBaoGhi.Viec("lead.sla", "lead", id, b, "critical",
                    "Quá 30 phút chưa liên hệ: " + r[3], "SLA liên hệ lần đầu (CRM-05).", null));
        }
        ghi.dongNgoai(t, "lead.sla", sla);

        List<Long> quaHan = new ArrayList<>();
        for (Object[] r : rows("""
                select l.id, l.branch_id, l.assigned_sale_id, c.full_name, l.next_follow_up_at
                  from leads l join customers c on c.id = l.customer_id
                 where l.tenant_id = :t and l.stage not in ('won', 'lost') and l.assigned_sale_id is not null
                   and l.next_follow_up_at < now()""", t)) {
            long id = so(r[0]);
            quaHan.add(id);
            n += ghi.gui(t, ghi.taiKhoanCuaNhanVien(t, soN(r[2])), new ThongBaoGhi.Viec("lead.qua_han", "lead", id,
                    soN(r[1]), "warning", "Quá hạn chăm sóc: " + r[3], "Ghi chăm sóc hoặc hẹn lại.", null));
        }
        ghi.dongNgoai(t, "lead.qua_han", quaHan);
        return n;
    }

    /* ─────────────────────────────── Lịch PT ─────────────────────────────── */

    private int lichPtChoXacNhan(Long t) {
        int n = 0;
        List<Long> ds = new ArrayList<>();
        for (Object[] r : rows("""
                select b.id, s.branch_id, c.full_name,
                       to_char(s.starts_at at time zone br.timezone, 'DD/MM HH24:MI'),
                       (select ss.employee_id from session_staff ss where ss.session_id = s.id limit 1), s.starts_at
                  from bookings b join sessions s on s.id = b.session_id
                  join customers c on c.id = b.customer_id
                  join branches br on br.id = s.branch_id
                 where b.tenant_id = :t and b.status = 'pending' and s.session_kind = 'pt'
                   and s.starts_at > now()""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            ds.add(id);
            Set<Long> nhan = new LinkedHashSet<>(ghi.taiKhoanCuaNhanVien(t, soN(r[4])));
            nhan.addAll(ghi.nguoiCoQuyen(t, "BOOKING_CONFIRM", b));
            n += ghi.gui(t, nhan, new ThongBaoGhi.Viec("lich_pt.cho_xac_nhan", "booking", id, b, "warning",
                    "Lịch PT chờ xác nhận: " + r[2] + " " + r[3],
                    "Xác nhận trước hạn, quá hạn hệ thống tự huỷ (PTB-12).", (OffsetDateTime) r[5]));
        }
        ghi.dongNgoai(t, "lich_pt.cho_xac_nhan", ds);
        return n;
    }

    /* ─────────────────────────────── Gói sắp hết hạn ─────────────────────────────── */

    private int goiSapHetHan(Long t) {
        int n = 0;
        List<Long> ds = new ArrayList<>();
        for (Object[] r : rows("""
                select l.id, l.branch_id, l.assigned_sale_id, c.full_name, m.membership_no,
                       (m.valid_until at time zone br.timezone)::date - (now() at time zone br.timezone)::date
                  from leads l join customers c on c.id = l.customer_id
                  join memberships m on m.id = l.source_membership_id
                  join branches br on br.id = l.branch_id
                 where l.tenant_id = :t and l.opportunity_type = 'renewal' and l.stage not in ('won', 'lost')""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            ds.add(id);
            List<Long> nhan = soN(r[2]) != null ? ghi.taiKhoanCuaNhanVien(t, soN(r[2])) : ghi.nguoiCoQuyen(t, "LEAD_ASSIGN", b);
            String con = r[5] == null ? "" : " còn " + so(r[5]) + " ngày";
            n += ghi.gui(t, nhan, new ThongBaoGhi.Viec("goi.sap_het_han", "lead", id, b, "info",
                    "Gói " + r[4] + " của " + r[3] + con, "Lead tái tục — gọi khách (REN-04).", null));
        }
        ghi.dongNgoai(t, "goi.sap_het_han", ds);
        return n;
    }

    /* ─────────────────────────────── Chờ duyệt ─────────────────────────────── */

    private int choDuyet(Long t) {
        int n = 0;
        n += choDuyetMot(t, "duyet.yeu_cau_goi", "yeu_cau_goi", "PACKAGE_CHANGE_APPROVE", """
                select r.id, o.branch_id, 'Yêu cầu ' || r.request_type || ' gói ' || m.membership_no
                  from membership_change_requests r join memberships m on m.id = r.membership_id
                  join order_items oi on oi.id = m.order_item_id join orders o on o.id = oi.order_id
                 where r.tenant_id = :t and r.status = 'requested'""");
        n += choDuyetMot(t, "duyet.tam_khoa", "tam_khoa", "PACKAGE_CHANGE_APPROVE", """
                select f.id, o.branch_id, 'Tạm khoá gói ' || m.membership_no
                  from membership_freezes f join memberships m on m.id = f.membership_id
                  join order_items oi on oi.id = m.order_item_id join orders o on o.id = oi.order_id
                 where f.tenant_id = :t and f.status = 'requested'""");
        n += choDuyetMot(t, "duyet.giam_tay_l1", "giam_tay", "DISCOUNT_APPROVE_L1", """
                select d.id, d.branch_id, 'Giảm giá tay chờ duyệt'
                  from discount_approval_requests d where d.tenant_id = :t and d.status = 'pending' and d.required_level = 'L1'""");
        n += choDuyetMot(t, "duyet.giam_tay_l2", "giam_tay", "DISCOUNT_APPROVE_L2", """
                select d.id, d.branch_id, 'Giảm giá tay vượt 15% chờ Ban điều hành'
                  from discount_approval_requests d where d.tenant_id = :t and d.status = 'pending' and d.required_level = 'L2'""");
        n += choDuyetMot(t, "duyet.hoan_tien", "hoan_tien", "REFUND_APPROVE", """
                select r.id, r.branch_id, 'Yêu cầu hoàn tiền chờ duyệt'
                  from refund_requests r where r.tenant_id = :t and r.status = 'requested'""");
        n += choDuyetMot(t, "duyet.hoan_tien_bdh", "hoan_tien", "REFUND_APPROVE_EXEC", """
                select r.id, r.branch_id, 'Hoàn tiền trên ngưỡng chờ Ban điều hành'
                  from refund_requests r where r.tenant_id = :t and r.status = 'chief_approved'""");
        n += choDuyetMot(t, "duyet.huy_phieu", "huy_phieu", "PAYMENT_VOID_APPROVE", """
                select v.id, v.branch_id, 'Yêu cầu huỷ phiếu thu chờ duyệt'
                  from payment_void_requests v where v.tenant_id = :t and v.status = 'pending'""");
        n += choDuyetMot(t, "duyet.doi_ten", "doi_ten", "CUSTOMER_NAME_EDIT_APPROVE", """
                select r.id, null, 'Yêu cầu đổi họ tên khách chờ duyệt'
                  from customer_change_requests r where r.tenant_id = :t and r.status = 'pending'""");
        return n;
    }

    private int choDuyetMot(Long t, String event, String entityType, String quyen, String sql) {
        int n = 0;
        List<Long> ds = new ArrayList<>();
        for (Object[] r : rows(sql, t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            ds.add(id);
            n += ghi.gui(t, ghi.nguoiCoQuyen(t, quyen, b), new ThongBaoGhi.Viec(event, entityType, id, b, "warning",
                    (String) r[2], "Mở màn duyệt để xử lý.", null));
        }
        ghi.dongNgoai(t, event, ds);
        return n;
    }

    /* ─────────────────────────────── Tiện ích ─────────────────────────────── */

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, Long t) {
        return em.createNativeQuery(sql).setParameter("t", t).getResultList();
    }

    private static long so(Object o) {
        return ((Number) o).longValue();
    }

    private static Long soN(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }
}
