package vn.vfl.crm.service.report;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.crm.lead.LeadHieuSuatService;
import vn.vfl.crm.service.sales.contract.SaleBanHopDong;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Role overview reports (bug log rows 42/43), built on the logic of the club's "WEST BAY 2026" sheet.
 *
 * <h2>Operations tab (CS, operations) — every figure opens its own list</h2>
 * Days are the club's days (branch time zone); the period is closed at both ends.
 * <ul>
 *   <li>new-members / renewals: confirmed contracts sold in the period with a membership, PT or class
 *       package line of type {@code new} / {@code renew} ({@code order_items.sale_type}).</li>
 *   <li>freezes: approved freezes starting in the period. extensions: extensions applied in the period.</li>
 *   <li>active-members: people holding an active / frozen package right now (not tied to the period).</li>
 *   <li>expiring: membership, PT and class packages whose end date falls in the period.</li>
 *   <li>check-ins: entries at the door. group-classes: classes held (not cancelled), with attendance.</li>
 *   <li>visits: club visits (tour, trial, deal). trials-fo / trials-fa: trial sessions 1 / 2 the guest came
 *       to. pt-shows: PT sessions (not trials) the member came to.</li>
 *   <li>revenue: the sales tab's club total — only at clubs where the viewer may open the sales tab.</li>
 * </ul>
 *
 * <h2>Sales tab — the sheet's WB block</h2>
 * <ul>
 *   <li>Revenue = the sheet's THỰC THU: confirmed receipts minus refunds paid in the period, without VAT
 *       and minus the POS fee. A receipt is split over its contract lines by its allocation; a refund
 *       (no allocation) over the lines by their value.</li>
 *   <li>Credit: the contract's sellers ({@code sales_attributions}, group SALE, at most two, equal shares
 *       — the sheet's SALE1/SALE2 halves). A contract with no seller goes to the lead's sale, the same
 *       rule as the Sales performance screen. A seller who is a PT (position PT / teacher, or role COACH /
 *       PT_MANAGER) is in the PT table, everyone else in the Sale table.</li>
 *   <li>NEW / RENEW: a contract counts once, in the period of its first receipt — a deposit and the
 *       balance paid later do not count it twice (a known error of the sheet). Revenue of a type is what
 *       was collected in the period on lines of that type.</li>
 *   <li>Target: each person's monthly revenue target (Sales performance screen) for the months the period
 *       touches. Club target = sum of the people's targets.</li>
 *   <li>PT trials / sessions: trial and PT sessions the PT taught and the guest came to.</li>
 *   <li>Team and club totals add every person (the sheet only adds part of the rows).</li>
 * </ul>
 * <h2>Who sees what (per club)</h2>
 * <ul>
 *   <li>REPORT_FINANCE (club manager, director, admin, accountant): everything.</li>
 *   <li>REPORT_OPERATION (PT, PT manager): the operations tab.</li>
 *   <li>Sales tab: REPORT_FINANCE, REPORT_SALES, or a PT with REPORT_OPERATION. Without REPORT_FINANCE at
 *       every club in view, the viewer sees the club block and only their own team's table: a PT the PT
 *       table, anyone else the Sale table.</li>
 * </ul>
 * No club given = every active club the viewer may report on.
 */
@Service
public class RoleReportService {

    static final String FINANCE = "REPORT_FINANCE";
    static final String OPERATION = "REPORT_OPERATION";
    static final String SALES = "REPORT_SALES";
    static final int MAX_DAYS = 366;

    public static final List<String> METRICS = List.of("new-members", "renewals", "freezes", "extensions",
            "active-members", "expiring", "check-ins", "group-classes", "visits", "trials-fo", "trials-fa",
            "pt-shows");

    /** Package types sold on a contract — the sheet's MBS / PT rows. */
    private static final String CONTRACT_TYPES = "('membership', 'pt_package', 'class_pack')";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissions;
    private final SaleBanHopDong sellers;

    public RoleReportService(PermissionEvaluator permissions, SaleBanHopDong sellers) {
        this.permissions = permissions;
        this.sellers = sellers;
    }

    /* ════════════════════════ Views ════════════════════════ */

    public record Metric(String code, int count, int quantity) {}

    public record Operations(String fromDate, String toDate, String locationId, List<Metric> metrics, Long revenue) {}

    /**
     * One line of an operations list. {@code at} / {@code until}: ISO instant or date; {@code quantity}:
     * attendees of a class; {@code note}: code the screen translates (visit outcome, freeze reason…).
     */
    public record DetailRow(String id, String at, String until, String customerCode, String name, String item,
                            String staff, String note, Integer quantity, Long amount) {}

    public record Club(long target, long revenue, long mbs, long pt, long retail, long other,
                       long cash, long transfer, long card, long otherMethod,
                       int newCount, long newRevenue, int renewCount, long renewRevenue, long unassigned) {}

    public record SellerRow(String employeeId, String name, String team, Long target, long revenue,
                            int newCount, long newRevenue, int renewCount, long renewRevenue,
                            int trials, int sessions) {}

    public record TeamTotal(String team, long target, long revenue, int newCount, long newRevenue,
                            int renewCount, long renewRevenue, int trials, int sessions) {}

    public record Sales(String fromDate, String toDate, String locationId, Club club,
                        List<SellerRow> sellers, List<TeamTotal> teams) {}

    /** Tabs the viewer may open; team: the only seller table shown, null = both. */
    public record Access(boolean operations, boolean sales, String team) {}

    public record SaleLine(String id, String at, String receiptNo, String customerCode, String customerName,
                           String item, String kind, String category, long amount, long credited) {}

    @Transactional(readOnly = true)
    public Access access(String locationId) {
        Viewer v = viewer(locationId);
        return new Access(!v.operations.isEmpty(), !v.sales.isEmpty(), v.team);
    }

    /* ════════════════════════ Operations ════════════════════════ */

    @Transactional(readOnly = true)
    public Operations operations(String fromDate, String toDate, String locationId) {
        Scope s = scope(fromDate, toDate, locationId, false);
        List<Metric> out = new ArrayList<>();
        for (String code : METRICS) {
            Object[] r = (Object[]) bind(em.createNativeQuery(
                    "select count(*), coalesce(sum(qty), 0) from (" + detailSql(code) + ") x"), s).getSingleResult();
            out.add(new Metric(code, num(r[0]), num(r[1])));
        }
        Long revenue = s.forMoney().all.isEmpty() ? null : vnd(bind(em.createNativeQuery(
                "with " + revenueCte() + " select coalesce(sum(amount), 0) from rev"), s.forMoney()).getSingleResult());
        return new Operations(s.from.toString(), s.to.toString(), s.location, out, revenue);
    }

    @Transactional(readOnly = true)
    public Paged<DetailRow> operationsDetail(String metric, String fromDate, String toDate, String locationId,
                                             Integer page, Integer pageSize) {
        if (!METRICS.contains(metric)) throw ProblemException.notFound("Không có chỉ số này.");
        Scope s = scope(fromDate, toDate, locationId, false);
        int p = Paged.trang(page), size = Paged.co(pageSize);
        String sql = detailSql(metric);
        long total = ((Number) bind(em.createNativeQuery("select count(*) from (" + sql + ") x"), s)
                .getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bind(em.createNativeQuery("select * from (" + sql + ") x order by at desc nulls last, id desc"), s)
                .setFirstResult(Paged.boQua(p, size)).setMaxResults(size).getResultList();
        List<DetailRow> items = new ArrayList<>();
        for (Object[] r : rows) {
            items.add(new DetailRow(str(r[0]), iso(r[1]), iso(r[2]), (String) r[3], (String) r[4], (String) r[5],
                    (String) r[6], (String) r[7], r[8] == null ? null : num(r[8]), r[9] == null ? null : vnd(r[9])));
        }
        return Paged.of(items, p, size, total);
    }

    /**
     * Rows of one operations list: {@code id, at, until, customer_code, name, item, staff, note, qty, amount}.
     * Parameters :t, :clb, :from, :to.
     */
    private static String detailSql(String metric) {
        return switch (metric) {
            case "new-members", "renewals" -> """
                    select o.id, coalesce(o.sold_at, o.created_at) as at, null::timestamptz as until,
                           c.customer_code, c.full_name as name,
                           string_agg(oi.description_snapshot, ', ' order by oi.line_no) as item,
                           (select string_agg(distinct e.full_name, ', ') from sales_attributions sa
                              join order_items si on si.id = sa.order_item_id join employees e on e.id = sa.employee_id
                             where si.order_id = o.id and sa.credit_group = 'SALE') as staff,
                           o.order_no as note, null::int as qty, sum(oi.net_amount) as amount
                      from orders o join branches b on b.id = o.branch_id
                      join order_items oi on oi.order_id = o.id
                      join product_versions pv on pv.id = oi.product_version_id join products pr on pr.id = pv.product_id
                      left join customers c on c.id = o.customer_id
                     where o.tenant_id = :t and o.branch_id in (:clb) and o.status = 'confirmed'
                       and pr.product_type in %s and oi.sale_type = '%s'
                       and (coalesce(o.sold_at, o.created_at) at time zone b.timezone)::date between :from and :to
                     group by o.id, c.customer_code, c.full_name""".formatted(CONTRACT_TYPES,
                    metric.equals("new-members") ? "new" : "renew");
            case "freezes" -> """
                    select f.id, f.starts_at as at, f.ends_at as until, c.customer_code, c.full_name as name,
                           oi.description_snapshot as item, null as staff, f.reason as note, null::int as qty,
                           null::numeric as amount
                      from membership_freezes f join memberships m on m.id = f.membership_id
                      join order_items oi on oi.id = m.order_item_id join orders o on o.id = oi.order_id
                      join branches b on b.id = o.branch_id left join customers c on c.id = o.customer_id
                     where f.tenant_id = :t and o.branch_id in (:clb) and f.status = 'approved'
                       and (f.starts_at at time zone b.timezone)::date between :from and :to""";
            case "extensions" -> """
                    select r.id, r.applied_at as at, coalesce(r.proposed_valid_until, m.valid_until) as until,
                           c.customer_code, c.full_name as name, oi.description_snapshot as item, null as staff,
                           r.reason as note, null::int as qty, null::numeric as amount
                      from membership_change_requests r join memberships m on m.id = r.membership_id
                      join order_items oi on oi.id = m.order_item_id join orders o on o.id = oi.order_id
                      join branches b on b.id = o.branch_id left join customers c on c.id = o.customer_id
                     where r.tenant_id = :t and o.branch_id in (:clb) and r.request_type = 'extension'
                       and r.status = 'applied' and (r.applied_at at time zone b.timezone)::date between :from and :to""";
            case "active-members" -> """
                    select c.id, null::timestamptz as at, max(m.valid_until) as until, c.customer_code,
                           c.full_name as name, string_agg(distinct oi.description_snapshot, ', ') as item,
                           null as staff, null as note, null::int as qty, null::numeric as amount
                      from memberships m join order_items oi on oi.id = m.order_item_id
                      join orders o on o.id = oi.order_id
                      join product_versions pv on pv.id = oi.product_version_id join products pr on pr.id = pv.product_id
                      left join membership_participants mp on mp.membership_id = m.id
                            and mp.valid_from <= now() and (mp.valid_until is null or mp.valid_until > now())
                      join customers c on c.id = coalesce(mp.customer_id, o.customer_id)
                     where m.tenant_id = :t and o.branch_id in (:clb) and m.status in ('active', 'frozen')
                       and (m.valid_from is null or m.valid_from <= now())
                       and (m.valid_until is null or m.valid_until > now())
                       and pr.product_type in %s and cast(:from as date) is not null and cast(:to as date) is not null
                     group by c.id, c.customer_code, c.full_name""".formatted(CONTRACT_TYPES);
            case "expiring" -> """
                    select m.id, m.valid_until as at, null::timestamptz as until, c.customer_code, c.full_name as name,
                           oi.description_snapshot as item, null as staff, m.status as note, null::int as qty,
                           null::numeric as amount
                      from memberships m join order_items oi on oi.id = m.order_item_id
                      join orders o on o.id = oi.order_id join branches b on b.id = o.branch_id
                      join product_versions pv on pv.id = oi.product_version_id join products pr on pr.id = pv.product_id
                      left join customers c on c.id = o.customer_id
                     where m.tenant_id = :t and o.branch_id in (:clb) and m.status in ('active', 'frozen', 'expired')
                       and pr.product_type in %s
                       and (m.valid_until at time zone b.timezone)::date between :from and :to""".formatted(CONTRACT_TYPES);
            case "check-ins" -> """
                    select v.id, v.checked_in_at as at, null::timestamptz as until, c.customer_code, c.full_name as name,
                           null as item, null as staff, null as note, null::int as qty, null::numeric as amount
                      from access_visits v join branches b on b.id = v.branch_id
                      left join membership_participants mp on mp.id = v.participant_id
                      left join customers c on c.id = coalesce(v.customer_id, mp.customer_id)
                     where v.tenant_id = :t and v.branch_id in (:clb)
                       and (v.checked_in_at at time zone b.timezone)::date between :from and :to""";
            case "group-classes" -> """
                    select s.id, s.starts_at as at, s.ends_at as until, null as customer_code, s.name,
                           null as item, %s as staff, s.status as note,
                           (select count(*) from bookings bk where bk.session_id = s.id
                               and bk.status in ('checked_in', 'completed'))::int as qty,
                           null::numeric as amount
                      from sessions s join branches b on b.id = s.branch_id
                     where s.tenant_id = :t and s.branch_id in (:clb) and s.session_kind = 'group_class'
                       and s.status <> 'cancelled'
                       and (s.starts_at at time zone b.timezone)::date between :from and :to""".formatted(INSTRUCTORS);
            case "visits" -> """
                    select v.id, v.arrived_at as at, v.departed_at as until, c.customer_code, c.full_name as name,
                           ls.name as item, e.full_name as staff, v.outcome as note, null::int as qty,
                           null::numeric as amount
                      from club_visits v join branches b on b.id = v.branch_id
                      left join customers c on c.id = v.customer_id
                      left join lead_sources ls on ls.id = v.source_id
                      left join employees e on e.id = coalesce(v.sale_employee_id, v.pt_employee_id)
                     where v.tenant_id = :t and v.branch_id in (:clb)
                       and (v.arrived_at at time zone b.timezone)::date between :from and :to""";
            case "trials-fo", "trials-fa", "pt-shows" -> """
                    select bk.id, s.starts_at as at, s.ends_at as until, c.customer_code, c.full_name as name,
                           s.name as item, %s as staff, bk.trial_code as note, null::int as qty,
                           null::numeric as amount
                      from bookings bk join sessions s on s.id = bk.session_id join branches b on b.id = s.branch_id
                      left join customers c on c.id = bk.customer_id
                     where bk.tenant_id = :t and s.branch_id in (:clb) and bk.status in ('checked_in', 'completed')
                       and %s
                       and (s.starts_at at time zone b.timezone)::date between :from and :to""".formatted(INSTRUCTORS,
                    switch (metric) {
                        case "trials-fo" -> "bk.is_trial and coalesce(bk.trial_session_no, 1) = 1";
                        case "trials-fa" -> "bk.is_trial and bk.trial_session_no = 2";
                        default -> "s.session_kind = 'pt' and not bk.is_trial";
                    });
            default -> throw new IllegalArgumentException(metric);
        };
    }

    private static final String INSTRUCTORS = "(select string_agg(e.full_name, ', ') from session_staff ss "
            + "join employees e on e.id = ss.employee_id where ss.session_id = s.id and ss.staff_role = 'instructor')";

    /* ════════════════════════ Sales ════════════════════════ */

    /**
     * One row per (receipt or refund × contract line) paid in the period: revenue without VAT, minus POS fee.
     * Columns: payment_id, paid_at, receipt_no, method, order_id, item_id, customer_id, description, category,
     * kind (new / renew / … for package lines, null otherwise), amount.
     */
    private static String revenueCte() {
        return """
                rev as (
                  select p.id as payment_id, p.paid_at, p.receipt_no, p.method, o.id as order_id, oi.id as item_id,
                         o.customer_id, oi.description_snapshot as description,
                         case when pr.product_type = 'pt_package' or pr.revenue_category = 'PT' then 'pt'
                              when pr.product_type = 'retail' or pr.revenue_category = 'RETAIL' then 'retail'
                              when pr.product_type in ('membership', 'class_pack', 'day_pass') then 'mbs'
                              else 'other' end as category,
                         case when pr.product_type in %s then oi.sale_type end as kind,
                         (case when p.direction = 'receipt' then 1 else -1 end)
                           * coalesce(a.net_amount - a.allocated_pos_fee,
                                      (p.amount * oi.net_amount - p.pos_fee * oi.gross_amount) / nullif(tot.gross, 0),
                                      0) as amount
                    from payments p
                    join orders o on o.id = p.order_id
                    join branches b on b.id = o.branch_id
                    join order_items oi on oi.order_id = o.id
                    join product_versions pv on pv.id = oi.product_version_id
                    join products pr on pr.id = pv.product_id
                    join (select order_id, sum(gross_amount) as gross from order_items group by order_id) tot
                      on tot.order_id = o.id
                    left join payment_allocations a on a.payment_id = p.id and a.order_item_id = oi.id
                   where p.tenant_id = :t and o.branch_id in (:clb) and p.status = 'confirmed'
                     and (p.paid_at at time zone b.timezone)::date between :from and :to
                     and (a.id is not null
                          or not exists (select 1 from payment_allocations a2 where a2.payment_id = p.id))
                )""".formatted(CONTRACT_TYPES);
    }

    /** Who is credited with an order and their share (order_id, employee_id, ratio). Parameter :t. */
    private static final String CREDIT_CTE = """
            ban as (select distinct oi.order_id, sa.employee_id from sales_attributions sa
                      join order_items oi on oi.id = sa.order_item_id
                     where sa.tenant_id = :t and sa.credit_group = 'SALE'),
            credit as (select b.order_id, b.employee_id, 1.0 / count(*) over (partition by b.order_id) as ratio from ban b
                       union all
                       select o.id, l.assigned_sale_id, 1.0 from orders o join leads l on l.id = o.lead_id
                        where o.tenant_id = :t and l.assigned_sale_id is not null
                          and not exists (select 1 from ban where ban.order_id = o.id))""";

    /** Package contracts whose first receipt falls in the period, with their type (new / renew). */
    private static final String DEALS_CTE = """
            deals as (
              select o.id as order_id,
                     case when bool_or(oi.sale_type = 'new') then 'new'
                          when bool_or(oi.sale_type = 'renew') then 'renew' end as kind
                from orders o join branches b on b.id = o.branch_id
                join order_items oi on oi.order_id = o.id
                join product_versions pv on pv.id = oi.product_version_id join products pr on pr.id = pv.product_id
                join (select p.order_id, min(p.paid_at) as first_at from payments p
                       where p.tenant_id = :t and p.status = 'confirmed' and p.direction = 'receipt' and p.amount > 0
                       group by p.order_id) fp on fp.order_id = o.id
               where o.tenant_id = :t and o.branch_id in (:clb) and o.status <> 'cancelled'
                 and pr.product_type in %s
                 and (fp.first_at at time zone b.timezone)::date between :from and :to
               group by o.id)""".formatted(CONTRACT_TYPES);

    @Transactional(readOnly = true)
    public Sales sales(String fromDate, String toDate, String locationId) {
        Scope s = scope(fromDate, toDate, locationId, true);

        /* Club block. */
        Object[] c = (Object[]) bind(em.createNativeQuery("with " + revenueCte() + """
                 select coalesce(sum(amount), 0),
                        coalesce(sum(amount) filter (where category = 'mbs'), 0),
                        coalesce(sum(amount) filter (where category = 'pt'), 0),
                        coalesce(sum(amount) filter (where category = 'retail'), 0),
                        coalesce(sum(amount) filter (where category = 'other'), 0),
                        coalesce(sum(amount) filter (where method = 'cash'), 0),
                        coalesce(sum(amount) filter (where method = 'bank_transfer'), 0),
                        coalesce(sum(amount) filter (where method = 'card'), 0),
                        coalesce(sum(amount) filter (where method not in ('cash', 'bank_transfer', 'card')), 0),
                        coalesce(sum(amount) filter (where kind = 'new'), 0),
                        coalesce(sum(amount) filter (where kind = 'renew'), 0)
                   from rev"""), s).getSingleResult();
        Object[] d = (Object[]) bind(em.createNativeQuery("with " + DEALS_CTE + """
                 select count(*) filter (where kind = 'new'), count(*) filter (where kind = 'renew') from deals"""), s)
                .getSingleResult();

        /* Revenue per person. */
        Map<Long, long[]> money = new LinkedHashMap<>(); // revenue, newRevenue, renewRevenue
        long assigned = 0;
        for (Object[] r : rows(bind(em.createNativeQuery("with " + revenueCte() + ", " + CREDIT_CTE + """
                 select cr.employee_id, sum(rev.amount * cr.ratio),
                        coalesce(sum(rev.amount * cr.ratio) filter (where rev.kind = 'new'), 0),
                        coalesce(sum(rev.amount * cr.ratio) filter (where rev.kind = 'renew'), 0)
                   from rev join credit cr on cr.order_id = rev.order_id group by cr.employee_id"""), s))) {
            long[] v = {vnd(r[1]), vnd(r[2]), vnd(r[3])};
            money.put(((Number) r[0]).longValue(), v);
            assigned += v[0];
        }
        /* NEW / RENEW contracts per person: each seller counts the contract once. */
        Map<Long, int[]> deals = new HashMap<>();
        for (Object[] r : rows(bind(em.createNativeQuery("with " + DEALS_CTE + ", " + CREDIT_CTE + """
                 select cr.employee_id, count(*) filter (where d.kind = 'new'), count(*) filter (where d.kind = 'renew')
                   from deals d join credit cr on cr.order_id = d.order_id group by cr.employee_id"""), s))) {
            deals.put(((Number) r[0]).longValue(), new int[]{num(r[1]), num(r[2])});
        }
        /* PT trials / sessions taught. */
        Map<Long, int[]> taught = new HashMap<>();
        for (Object[] r : rows(bind(em.createNativeQuery("""
                 select ss.employee_id, count(*) filter (where bk.is_trial),
                        count(*) filter (where not bk.is_trial and s.session_kind = 'pt')
                   from bookings bk join sessions s on s.id = bk.session_id join branches b on b.id = s.branch_id
                   join session_staff ss on ss.session_id = s.id and ss.staff_role = 'instructor'
                  where bk.tenant_id = :t and s.branch_id in (:clb) and bk.status in ('checked_in', 'completed')
                    and (s.starts_at at time zone b.timezone)::date between :from and :to
                    and (bk.is_trial or s.session_kind = 'pt')
                  group by ss.employee_id"""), s))) {
            taught.put(((Number) r[0]).longValue(), new int[]{num(r[1]), num(r[2])});
        }
        /* Monthly targets for the months the period touches. */
        Map<Long, Long> targets = new HashMap<>();
        for (Object[] r : rows(em.createNativeQuery("""
                 select employee_id, sum(target_value) from kpi_targets
                  where tenant_id = :t and branch_id in (:clb) and scope = 'employee' and metric_code = :m
                    and basis = :basis and target_kind = 'target' and period_start between :fromMonth and :to
                  group by employee_id""")
                .setParameter("t", s.tenant).setParameter("clb", s.money).setParameter("m", LeadHieuSuatService.METRIC)
                .setParameter("basis", LeadHieuSuatService.BASIS).setParameter("fromMonth", s.from.withDayOfMonth(1))
                .setParameter("to", s.to))) {
            targets.put(((Number) r[0]).longValue(), vnd(r[1]));
        }

        Set<Long> people = new HashSet<>(money.keySet());
        people.addAll(deals.keySet());
        people.addAll(targets.keySet());
        people.addAll(taught.keySet());
        Set<Long> pts = people.isEmpty() ? Set.of() : sellers.laPt(s.tenant, people);
        /* Someone who only taught (not a PT, sold nothing, no target) is not a seller. */
        people.removeIf(id -> !pts.contains(id) && !money.containsKey(id) && !deals.containsKey(id)
                && !targets.containsKey(id));

        Map<Long, String> names = names(s.tenant, people);
        List<SellerRow> list = new ArrayList<>();
        for (Long id : people) {
            long[] m = money.getOrDefault(id, new long[3]);
            int[] dl = deals.getOrDefault(id, new int[2]);
            int[] tg = taught.getOrDefault(id, new int[2]);
            boolean pt = pts.contains(id);
            list.add(new SellerRow(String.valueOf(id), names.getOrDefault(id, "—"), pt ? "pt" : "sale",
                    targets.get(id), m[0], dl[0], m[1], dl[1], m[2], pt ? tg[0] : 0, pt ? tg[1] : 0));
        }
        list.sort(Comparator.comparing(SellerRow::team).reversed()
                .thenComparing(Comparator.comparingLong(SellerRow::revenue).reversed())
                .thenComparing(SellerRow::name));

        if (s.team != null) list.removeIf(r -> !r.team().equals(s.team));

        List<TeamTotal> teams = new ArrayList<>();
        for (String team : s.team == null ? List.of("sale", "pt") : List.of(s.team)) {
            List<Long> ids = list.stream().filter(r -> r.team().equals(team)).map(r -> Long.valueOf(r.employeeId())).toList();
            int[] teamDeals = teamDeals(s, ids);
            long target = 0, revenue = 0, newRev = 0, renewRev = 0;
            int trials = 0, sessions = 0;
            for (SellerRow r : list) {
                if (!r.team().equals(team)) continue;
                target += r.target() == null ? 0 : r.target();
                revenue += r.revenue();
                newRev += r.newRevenue();
                renewRev += r.renewRevenue();
                trials += r.trials();
                sessions += r.sessions();
            }
            teams.add(new TeamTotal(team, target, revenue, teamDeals[0], newRev, teamDeals[1], renewRev, trials, sessions));
        }

        long total = vnd(c[0]);
        long clubTarget = targets.values().stream().mapToLong(Long::longValue).sum();
        Club club = new Club(clubTarget, total, vnd(c[1]), vnd(c[2]), vnd(c[3]), vnd(c[4]),
                vnd(c[5]), vnd(c[6]), vnd(c[7]), vnd(c[8]),
                num(d[0]), vnd(c[9]), num(d[1]), vnd(c[10]), total - assigned);
        return new Sales(s.from.toString(), s.to.toString(), s.location, club, list, teams);
    }

    /** NEW / RENEW contracts of a team — a contract two team members sold together counts once. */
    private int[] teamDeals(Scope s, List<Long> ids) {
        if (ids.isEmpty()) return new int[2];
        Object[] r = (Object[]) bind(em.createNativeQuery("with " + DEALS_CTE + ", " + CREDIT_CTE + """
                 select count(distinct d.order_id) filter (where d.kind = 'new'),
                        count(distinct d.order_id) filter (where d.kind = 'renew')
                   from deals d join credit cr on cr.order_id = d.order_id where cr.employee_id in (:ids)"""), s)
                .setParameter("ids", ids).getSingleResult();
        return new int[]{num(r[0]), num(r[1])};
    }

    /** Revenue lines credited to one person in the period, newest first. */
    @Transactional(readOnly = true)
    public Paged<SaleLine> sellerLines(Long employeeId, String fromDate, String toDate, String locationId,
                                       Integer page, Integer pageSize) {
        Scope s = scope(fromDate, toDate, locationId, true);
        if (s.team != null && sellers.laPt(s.tenant, List.of(employeeId)).isEmpty() == s.team.equals("pt")) {
            throw new ProblemException(403, "Bạn chỉ xem được người trong đội của mình.");
        }
        int p = Paged.trang(page), size = Paged.co(pageSize);
        String from = " from rev join credit cr on cr.order_id = rev.order_id and cr.employee_id = :e"
                + " left join customers c on c.id = rev.customer_id";
        String with = "with " + revenueCte() + ", " + CREDIT_CTE;
        long total = ((Number) bind(em.createNativeQuery(with + " select count(*)" + from), s)
                .setParameter("e", employeeId).getSingleResult()).longValue();
        List<SaleLine> items = new ArrayList<>();
        for (Object[] r : rows(bind(em.createNativeQuery(with + """
                 select rev.payment_id || '-' || rev.item_id, rev.paid_at, rev.receipt_no, c.customer_code, c.full_name,
                        rev.description, rev.kind, rev.category, rev.amount, rev.amount * cr.ratio""" + from
                + " order by rev.paid_at desc, rev.payment_id desc, rev.item_id"), s)
                .setParameter("e", employeeId).setFirstResult(Paged.boQua(p, size)).setMaxResults(size))) {
            items.add(new SaleLine((String) r[0], iso(r[1]), (String) r[2], (String) r[3], (String) r[4],
                    (String) r[5], (String) r[6], (String) r[7], vnd(r[8]), vnd(r[9])));
        }
        return Paged.of(items, p, size, total);
    }

    /* ════════════════════════ Scope ════════════════════════ */

    /**
     * @param all     clubs the viewer may see this tab at
     * @param money   clubs where the viewer may see revenue (the sales tab's clubs)
     * @param team    the only seller table the viewer may see, null = both
     */
    private record Scope(long tenant, List<Long> all, List<Long> money, String team, LocalDate from, LocalDate to,
                         String location) {
        /** Revenue at the clubs of this tab where the viewer may also see the sales tab. */
        Scope forMoney() {
            List<Long> both = all.stream().filter(money::contains).toList();
            return new Scope(tenant, both, both, team, from, to, location);
        }
    }

    /**
     * @param clubs       the clubs asked for
     * @param operations  clubs where the viewer may open the operations tab
     * @param sales       clubs where the viewer may open the sales tab
     * @param team        "pt" / "sale" when the viewer lacks REPORT_FINANCE at one of the sales clubs, else null
     */
    private record Viewer(long tenant, List<Long> clubs, List<Long> operations, List<Long> sales, String team) {}

    private Viewer viewer(String locationId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        long t = p.getActiveTenantId();
        List<Long> clubs = clubs(t, locationId);
        List<Long> finance = clubs.stream().filter(b -> permissions.hasPermission(p, FINANCE, b)).toList();
        List<Long> operation = clubs.stream().filter(b -> permissions.hasPermission(p, OPERATION, b)).toList();
        boolean pt = isPt(t, p.getUserId());
        List<Long> sales = clubs.stream().filter(b -> finance.contains(b)
                || permissions.hasPermission(p, SALES, b) || (pt && operation.contains(b))).toList();
        List<Long> ops = clubs.stream().filter(b -> finance.contains(b) || operation.contains(b)).toList();
        String team = finance.containsAll(sales) ? null : pt ? "pt" : "sale";
        return new Viewer(t, clubs, ops, sales, team);
    }

    /** The signed-in user is a PT (same definition as the PT table). */
    private boolean isPt(long t, Long userId) {
        List<?> ids = em.createNativeQuery("select employee_id from users where tenant_id = :t and id = :u"
                        + " and employee_id is not null")
                .setParameter("t", t).setParameter("u", userId).getResultList();
        return !ids.isEmpty() && !sellers.laPt(t, List.of(((Number) ids.getFirst()).longValue())).isEmpty();
    }

    private Scope scope(String fromDate, String toDate, String locationId, boolean salesTab) {
        Viewer v = viewer(locationId);
        long t = v.tenant;
        List<Long> clubs = v.clubs;
        List<Long> all = salesTab ? v.sales : v.operations;
        if (all.isEmpty()) {
            throw new ProblemException(403, salesTab ? "Bạn chưa có quyền xem báo cáo doanh số ở CLB này."
                    : "Bạn chưa có quyền xem báo cáo ở CLB này.");
        }
        ZoneId zone = zone(t, clubs.size() == 1 ? clubs.getFirst() : null);
        LocalDate today = LocalDate.now(zone);
        LocalDate to = date(toDate, "toDate", today);
        LocalDate from = date(fromDate, "fromDate", to);
        if (from.isAfter(to)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "fromDate",
                "Từ ngày phải trước hoặc bằng đến ngày.");
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw ProblemException.field(400,
                "Khoảng ngày quá dài.", "toDate", "Xem tối đa " + MAX_DAYS + " ngày.");
        String loc = LeadFlow.trimToNull(locationId) == null ? null : String.valueOf(clubs.getFirst());
        return new Scope(t, all, v.sales, v.team, from, to, loc);
    }

    private List<Long> clubs(long t, String locationId) {
        if (LeadFlow.trimToNull(locationId) != null) {
            Long id = LeadFlow.parseIdOrNull(locationId);
            if (id == null) throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "CLB không hợp lệ.");
            if (em.createNativeQuery("select 1 from branches where tenant_id = :t and id = :b")
                    .setParameter("t", t).setParameter("b", id).getResultList().isEmpty()) {
                throw ProblemException.notFound("Không tìm thấy CLB.");
            }
            return List.of(id);
        }
        List<Long> out = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", t).getResultList()) {
            out.add(((Number) o).longValue());
        }
        return out;
    }

    private ZoneId zone(long t, Long branch) {
        if (branch != null) {
            for (Object tz : em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                    .setParameter("t", t).setParameter("b", branch).getResultList()) {
                try {
                    if (tz != null) return ZoneId.of(tz.toString());
                } catch (RuntimeException ignored) {
                    // fall back to the default zone
                }
            }
        }
        return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    private static Query bind(Query q, Scope s) {
        return q.setParameter("t", s.tenant).setParameter("clb", s.all)
                .setParameter("from", s.from).setParameter("to", s.to);
    }

    private Map<Long, String> names(long t, Set<Long> ids) {
        Map<Long, String> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        for (Object[] r : rows(em.createNativeQuery("select id, full_name from employees where tenant_id = :t and id in (:ids)")
                .setParameter("t", t).setParameter("ids", ids))) {
            out.put(((Number) r[0]).longValue(), (String) r[1]);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query q) {
        return q.getResultList();
    }

    private static LocalDate date(String v, String field, LocalDate fallback) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return fallback;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày phải có dạng YYYY-MM-DD.");
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o instanceof Number n ? n.longValue() : o);
    }

    private static String iso(Object o) {
        if (o == null) return null;
        if (o instanceof java.time.Instant i) return i.toString();
        if (o instanceof OffsetDateTime odt) return odt.toInstant().toString();
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().toString();
        return String.valueOf(o);
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static long vnd(Object o) {
        if (o == null) return 0L;
        if (o instanceof BigDecimal b) return b.setScale(0, RoundingMode.HALF_UP).longValue();
        return ((Number) o).longValue();
    }
}
