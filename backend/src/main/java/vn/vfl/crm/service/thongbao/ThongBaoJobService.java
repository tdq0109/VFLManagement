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
 *   <tr><td>{@code hoi_vien.vang_15_ngay} — hội viên còn gói mà 15 ngày không check-in (SRS v2.2)</td>
 *       <td rowspan="4">Sale phụ trách + PT chính + Quản lý CLB</td><td>khách check-in lại / hết gói</td></tr>
 *   <tr><td>{@code hoi_vien.sinh_nhat} — sinh nhật hôm nay</td><td>qua ngày</td></tr>
 *   <tr><td>{@code goi.het_han} — gói vừa hết hạn (7 ngày), chưa có gói nối tiếp</td><td>tái tục / quá 7 ngày</td></tr>
 *   <tr><td>{@code goi.het_buoi} — gói PT vừa hết buổi (7 ngày)</td><td>có lại buổi / quá 7 ngày</td></tr>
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
        n += canhBaoHoiVien(tenantId);
        n += traGopQuaHan(tenantId);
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

    /* ─────────────────────────────── Trả góp quá hạn (03/11) ─────────────────────────────── */

    /**
     * Hợp đồng có kỳ trả góp đã qua hạn (theo ngày ở CLB bán) mà tiền thu thuần chưa phủ: báo người bán của hợp
     * đồng (không có thì Sale phụ trách lead, rồi người giữ LEAD_ASSIGN). Kỳ quá hạn chỉ cảnh báo, không chặn
     * check-in / đặt lịch (chủ repo 03/11). Đóng khi đã thu đủ các kỳ tới hạn.
     */
    private int traGopQuaHan(Long t) {
        int n = 0;
        List<Long> ds = new ArrayList<>();
        for (Object[] r : rows("""
                select k.id, o.branch_id, coalesce(c.full_name, 'Khách lẻ'), k.contract_no,
                       (select string_agg(distinct s.employee_id::text, ',') from sales_attributions s
                          join order_items i on i.id = s.order_item_id
                         where i.order_id = o.id and s.credit_group = 'SALE'),
                       l.assigned_sale_id,
                       (select sum(i.amount_due) from payment_installments i
                         where i.order_id = o.id
                           and (i.due_at at time zone br.timezone)::date < (now() at time zone br.timezone)::date)
                         - coalesce((select v.thu_thuan from v_cong_no_don v where v.order_id = o.id), 0)
                  from contracts k
                  join orders o on o.id = k.order_id
                  join branches br on br.id = o.branch_id
                  left join customers c on c.id = o.customer_id
                  left join leads l on l.id = o.lead_id
                 where k.tenant_id = :t and k.workflow_status not in ('void', 'terminated')
                   and exists (select 1 from payment_installments i where i.order_id = o.id)
                   and coalesce((select sum(i.amount_due) from payment_installments i
                                  where i.order_id = o.id
                                    and (i.due_at at time zone br.timezone)::date < (now() at time zone br.timezone)::date), 0)
                       > coalesce((select v.thu_thuan from v_cong_no_don v where v.order_id = o.id), 0)""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            ds.add(id);
            Set<Long> nhan = new LinkedHashSet<>();
            if (r[4] != null) {
                for (String e : r[4].toString().split(",")) {
                    if (!e.isBlank()) nhan.addAll(ghi.taiKhoanCuaNhanVien(t, Long.valueOf(e.trim())));
                }
            }
            if (nhan.isEmpty() && soN(r[5]) != null) nhan.addAll(ghi.taiKhoanCuaNhanVien(t, soN(r[5])));
            if (nhan.isEmpty()) nhan.addAll(ghi.nguoiCoQuyen(t, "LEAD_ASSIGN", b));
            String no = r[6] == null ? "" : " — còn nợ " + String.format("%,d", new java.math.BigDecimal(r[6].toString())
                    .setScale(0, java.math.RoundingMode.HALF_UP).longValue()).replace(',', '.') + "đ";
            n += ghi.gui(t, nhan, new ThongBaoGhi.Viec("hop_dong.tra_gop_qua_han", "contract", id, b, "warning",
                    "Quá hạn trả góp: " + r[2] + " (" + r[3] + ")" + no,
                    "Nhắc khách thanh toán kỳ đã tới hạn — ghi phiếu thu ở màn Hợp đồng.", null));
        }
        ghi.dongNgoai(t, "hop_dong.tra_gop_qua_han", ds);
        return n;
    }

    /* ─────────────────────────────── Cảnh báo hội viên (SRS v2.2) ─────────────────────────────── */

    /** Số ngày không check-in thì cảnh báo — "hội viên 15 ngày không thấy check-in" (sau demo 24/10). */
    static final int SO_NGAY_VANG = 15;

    /**
     * Gói còn hiệu lực / vừa kết thúc, kèm CLB bán và người giữ gói. Dùng chung cho bốn cảnh báo hội viên.
     * Cột: membership id, status, branch_id, khách (người đứng gói), valid_until, product_type, activated_at.
     */
    private static final String CTE_GOI = """
            with goi as (
              select m.id, m.status, o.branch_id, m.valid_until, pr.product_type, m.activated_at, m.updated_at,
                     coalesce((select p.customer_id from membership_participants p
                                where p.membership_id = m.id and p.is_bearer and p.customer_id is not null
                                order by p.id limit 1), o.customer_id) as khach
                from memberships m
                join order_items oi on oi.id = m.order_item_id
                join orders o on o.id = oi.order_id
                join product_versions pv on pv.id = oi.product_version_id
                join products pr on pr.id = pv.product_id
               where m.tenant_id = :t
            )
            """;

    /** Sale phụ trách của khách: care_sale của gói còn hiệu lực, không có thì Sale của lead gần nhất. */
    private static final String SQL_SALE = """
            coalesce((select msa.employee_id from membership_staff_assignments msa join goi g2 on g2.id = msa.membership_id
                       where g2.khach = %1$s and msa.assignment_role = 'care_sale'
                         and (msa.valid_until is null or msa.valid_until > now())
                       order by msa.valid_from desc limit 1),
                     (select l.assigned_sale_id from leads l where l.customer_id = %1$s and l.assigned_sale_id is not null
                       order by l.updated_at desc limit 1))""";

    /** PT chính: HLV được gán cho gói PT còn hiệu lực của khách. */
    private static final String SQL_PT = """
            (select msa.employee_id from membership_staff_assignments msa join goi g3 on g3.id = msa.membership_id
              where g3.khach = %1$s and msa.assignment_role = 'trainer' and g3.status in ('active', 'frozen', 'exhausted')
                and (msa.valid_until is null or msa.valid_until > now())
              order by msa.valid_from desc limit 1)""";

    private int canhBaoHoiVien(Long t) {
        int n = 0;

        /* 1. 15 ngày không check-in: khách đang dùng ít nhất một gói Đang hiệu lực (mọi loại gói), lượt vào cửa
              gần nhất (hoặc ngày kích hoạt nếu chưa vào lần nào) đã quá 15 ngày. */
        List<Long> vang = new ArrayList<>();
        for (Object[] r : rows(CTE_GOI + """
                , dang as (
                  select distinct on (mp.customer_id) mp.customer_id as khach, g.branch_id, g.activated_at
                    from goi g join membership_participants mp on mp.membership_id = g.id
                   where g.status = 'active' and mp.customer_id is not null
                     and (mp.valid_until is null or mp.valid_until > now())
                   order by mp.customer_id, g.valid_until desc nulls first
                )
                select d.khach, d.branch_id, c.full_name, lv.lan_cuoi,
                       """ + SQL_SALE.formatted("d.khach") + """
                       , """ + SQL_PT.formatted("d.khach") + """
                  from dang d
                  join customers c on c.id = d.khach and c.archived_at is null
                  left join lateral (select max(v.checked_in_at) as lan_cuoi from access_visits v
                                      where v.tenant_id = :t and (v.customer_id = d.khach
                                            or v.participant_id in (select x.id from membership_participants x
                                                                     where x.customer_id = d.khach))) lv on true
                 where coalesce(lv.lan_cuoi, d.activated_at) < now() - make_interval(days => :ngay)""", t,
                SO_NGAY_VANG)) {
            long khach = so(r[0]);
            Long b = soN(r[1]);
            vang.add(khach);
            String lanCuoi = r[3] == null ? "chưa check-in lần nào kể từ khi kích hoạt"
                    : "lần cuối " + ((OffsetDateTime) r[3]).toLocalDate();
            n += ghi.gui(t, nguoiNhanHoiVien(t, b, soN(r[4]), soN(r[5])), new ThongBaoGhi.Viec("hoi_vien.vang_15_ngay",
                    "customer", khach, b, "warning", r[2] + " đã " + SO_NGAY_VANG + " ngày không check-in",
                    "Gọi hỏi thăm hội viên (" + lanCuoi + ").", null));
        }
        ghi.dongNgoai(t, "hoi_vien.vang_15_ngay", vang);

        /* 2. Sinh nhật hôm nay (theo giờ CLB) của khách đang có gói Đang hiệu lực / Tạm khoá. */
        List<Long> sinhNhat = new ArrayList<>();
        for (Object[] r : rows(CTE_GOI + """
                , dang as (
                  select distinct on (g.khach) g.khach, g.branch_id
                    from goi g where g.status in ('active', 'frozen')
                   order by g.khach, g.valid_until desc nulls first
                )
                select d.khach, d.branch_id, c.full_name,
                       extract(year from (now() at time zone br.timezone)) - extract(year from c.date_of_birth),
                       """ + SQL_SALE.formatted("d.khach") + """
                       , """ + SQL_PT.formatted("d.khach") + """
                  from dang d
                  join customers c on c.id = d.khach and c.archived_at is null and c.date_of_birth is not null
                  join branches br on br.id = d.branch_id
                 where to_char(c.date_of_birth, 'MM-DD') = to_char(now() at time zone br.timezone, 'MM-DD')""", t)) {
            long khach = so(r[0]);
            Long b = soN(r[1]);
            sinhNhat.add(khach);
            n += ghi.gui(t, nguoiNhanHoiVien(t, b, soN(r[4]), soN(r[5])), new ThongBaoGhi.Viec("hoi_vien.sinh_nhat",
                    "customer", khach, b, "info", "Sinh nhật hội viên: " + r[2] + (r[3] == null ? "" : " (" + so(r[3]) + " tuổi)"),
                    "Gửi lời chúc / quà sinh nhật cho hội viên.", null));
        }
        ghi.dongNgoai(t, "hoi_vien.sinh_nhat", sinhNhat);

        /* 3. Gói vừa hết hạn (trong 7 ngày qua) mà khách chưa có gói cùng loại còn hiệu lực / chờ kích hoạt. */
        List<Long> hetHan = new ArrayList<>();
        for (Object[] r : rows(CTE_GOI + """
                select g.id, g.branch_id, c.full_name, mm.membership_no, (g.valid_until at time zone br.timezone)::date,
                       """ + SQL_SALE.formatted("g.khach") + """
                       , """ + SQL_PT.formatted("g.khach") + """
                  from goi g
                  join memberships mm on mm.id = g.id
                  join customers c on c.id = g.khach and c.archived_at is null
                  join branches br on br.id = g.branch_id
                 where g.status in ('active', 'expired') and g.valid_until <= now() and g.valid_until > now() - interval '7 days'
                   and not exists (select 1 from goi g4 where g4.khach = g.khach and g4.id <> g.id
                                     and g4.product_type = g.product_type and g4.status in ('pending', 'active', 'frozen')
                                     and (g4.valid_until is null or g4.valid_until > now()))""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            hetHan.add(id);
            n += ghi.gui(t, nguoiNhanHoiVien(t, b, soN(r[5]), soN(r[6])), new ThongBaoGhi.Viec("goi.het_han",
                    "membership", id, b, "warning", "Hết hạn: gói " + r[3] + " của " + r[2],
                    "Gói hết hạn ngày " + r[4] + ". Liên hệ tái tục.", null));
        }
        ghi.dongNgoai(t, "goi.het_han", hetHan);

        /* 4. Gói PT vừa hết buổi (trong 7 ngày qua). */
        List<Long> hetBuoi = new ArrayList<>();
        for (Object[] r : rows(CTE_GOI + """
                select g.id, g.branch_id, c.full_name, mm.membership_no,
                       """ + SQL_SALE.formatted("g.khach") + """
                       , """ + SQL_PT.formatted("g.khach") + """
                  from goi g
                  join memberships mm on mm.id = g.id
                  join customers c on c.id = g.khach and c.archived_at is null
                 where g.status = 'exhausted' and g.updated_at > now() - interval '7 days'""", t)) {
            long id = so(r[0]);
            Long b = soN(r[1]);
            hetBuoi.add(id);
            n += ghi.gui(t, nguoiNhanHoiVien(t, b, soN(r[4]), soN(r[5])), new ThongBaoGhi.Viec("goi.het_buoi",
                    "membership", id, b, "warning", "Hết buổi: gói PT " + r[3] + " của " + r[2],
                    "Gói PT đã dùng hết buổi. Tư vấn gia hạn / mua thêm buổi.", null));
        }
        ghi.dongNgoai(t, "goi.het_buoi", hetBuoi);
        return n;
    }

    /** Sale phụ trách + PT chính + Quản lý CLB (người duyệt thay đổi gói tại CLB). */
    private Set<Long> nguoiNhanHoiVien(Long t, Long branch, Long saleEmployeeId, Long ptEmployeeId) {
        Set<Long> nhan = new LinkedHashSet<>(ghi.taiKhoanCuaNhanVien(t, saleEmployeeId));
        nhan.addAll(ghi.taiKhoanCuaNhanVien(t, ptEmployeeId));
        nhan.addAll(ghi.nguoiCoQuyen(t, "PACKAGE_CHANGE_APPROVE", branch));
        return nhan;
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
        // Bug log row 16: a contract line asks to start further out than allowed after signing.
        n += choDuyetMot(t, "duyet.ngay_bat_dau", "contract", "CONTRACT_START_APPROVE", """
                select k.id, min(o.branch_id), 'Ngày bắt đầu xa quá hạn chờ Giám đốc duyệt: hợp đồng ' || min(k.contract_no)
                  from order_items i join orders o on o.id = i.order_id
                  join contracts k on k.order_id = o.id and k.status not in ('terminated', 'void')
                 where i.tenant_id = :t and i.start_approval_status = 'pending' and o.status <> 'cancelled'
                 group by k.id""");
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

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, Long t, int ngay) {
        return em.createNativeQuery(sql).setParameter("t", t).setParameter("ngay", ngay).getResultList();
    }

    private static long so(Object o) {
        return ((Number) o).longValue();
    }

    private static Long soN(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }
}
