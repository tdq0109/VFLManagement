package vn.vfl.crm.service.contractimport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.contractimport.ContractImportViews;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Customer;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Duplicate;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Field;
import vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow;
import vn.vfl.crm.dto.contractimport.ContractImportViews.PreviewRow;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Product;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Seller;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.sales.DonKhongHopDongService;
import vn.vfl.crm.service.sales.contract.QuyenHopDong;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Checks the rows of a "DOANH SỐ" sheet before anything is written (Excel import, wave 1: membership and PT
 * contracts). Nothing here changes data.
 *
 * <ul>
 *   <li>Rows with the same contract number become one contract (several lines, e.g. two months of MBSG01).</li>
 *   <li>A deposit row ("ĐẶT CỌC") joins the completion row ("HOÀN THIỆN HỢP ĐỒNG") of the same phone, package
 *       code and start date: one contract, two receipts.</li>
 *   <li>Only "KÍCH HOẠT" (sold) and "BẢO LƯU" rows are imported; an empty contract status is an error.</li>
 *   <li>Retail (BÁN LẺ), fee rows (CN / NÂNG CẤP / BL) and upgrades are skipped until wave 2.</li>
 *   <li>A contract number already in the system is a duplicate: both versions are compared field by field.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ContractImportPreviewService {

    static final int MAX_ROWS = 2000;
    /** Values typed in the contract-number column that are not contract numbers. */
    private static final Set<String> NOT_A_NUMBER = Set.of("", "X", "DAT COC", "CN", "NC", "BL", "NANG CAP", "NONE");
    private static final Set<String> FEE_CODES = Set.of("CN", "NC", "BL", "NANG CAP");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final DonKhongHopDongService orders;
    private final vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService discountLimits;

    /** What the commit needs from the check: the club, every row's draft, and the lookups. */
    record Analysis(Long branchId, List<Draft> drafts, Context ctx) {}

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ContractImportViews.Preview preview(ContractImportViews.PreviewRequest req) {
        Analysis a = analyse(req == null ? null : req.branchId(), req == null ? null : req.rows());
        return view(a);
    }

    /** Checks and groups the rows; read-only, also used by the commit so both always agree. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Analysis analyse(String rawBranch, List<ImportRow> input) {
        Long branchId = branch(rawBranch);
        List<ImportRow> rows = input == null ? List.of() : input;
        if (rows.isEmpty()) throw new ProblemException(400, "File không có dòng dữ liệu nào.");
        if (rows.size() > MAX_ROWS) {
            throw new ProblemException(400, "Mỗi lần nhập tối đa " + MAX_ROWS + " dòng — chia file ra.");
        }
        Context ctx = new Context(branchId);
        List<Draft> drafts = rows.stream().map(r -> check(r, ctx)).toList();
        group(drafts);
        markDuplicates(drafts);
        markImported(branchId, drafts);
        checkDiscount(drafts, discountLimits.limits(TenantContext.getCurrentTenantId()));
        return new Analysis(branchId, drafts, ctx);
    }

    private ContractImportViews.Preview view(Analysis a) {
        Long branchId = a.branchId();
        Context ctx = a.ctx();
        List<Draft> drafts = a.drafts();
        List<PreviewRow> out = drafts.stream().map(Draft::view).toList();
        int ready = (int) out.stream().filter(r -> "ready".equals(r.status())).count();
        int dup = (int) out.stream().filter(r -> "duplicate".equals(r.status())).count();
        int err = (int) out.stream().filter(r -> "error".equals(r.status())).count();
        int skip = (int) out.stream().filter(r -> "skipped".equals(r.status())).count();
        List<ContractImportViews.EmployeeOption> people = ctx.employees.stream()
                .map(e -> new ContractImportViews.EmployeeOption(String.valueOf(e.id), e.label())).toList();
        boolean upgrades = drafts.stream().anyMatch(d -> "upgrade".equals(d.change) && "fee".equals(d.kind));
        return new ContractImportViews.Preview(String.valueOf(branchId), out.size(), ready, dup, err, skip, out, people,
                upgrades ? ctx.upgradeProducts(branchId) : List.of());
    }

    /** The club, after checking the caller may create contracts there. */
    Long branch(String raw) {
        long id;
        try {
            id = Long.parseLong(raw == null ? "" : raw.trim());
        } catch (NumberFormatException e) {
            throw ProblemException.field(400, "Chọn CLB nhập hợp đồng.", "branchId", "Chọn CLB.");
        }
        QuyenHopDong.doiHoi(permissionEvaluator, TenantContext.getCurrentPrincipal(), QuyenHopDong.TAO, id);
        return id;
    }

    // ---------------------------------------------------------------------------------------------------------
    // One row
    // ---------------------------------------------------------------------------------------------------------

    /** Freeze length for a contract the sheet marks BẢO LƯU (no dates in the sheet). */
    static final int FREEZE_DAYS = 30;

    private Draft check(ImportRow r, Context ctx) {
        Draft d = new Draft(r);
        String card = norm(r.cardType());
        String code = norm(r.productCode());
        String type = norm(r.contractType());
        String pay = norm(r.paymentStatus());
        d.contractNo = NOT_A_NUMBER.contains(norm(r.contractNo())) ? null : r.contractNo().trim();
        d.kind = pay.startsWith("DAT COC") ? "deposit" : pay.startsWith("HOAN THIEN") ? "completion" : "contract";

        boolean fee = FEE_CODES.contains(code) || FEE_CODES.contains(norm(r.contractNo()));
        if (fee || card.equals("BAN LE")) return checkSale(d, ctx, fee);
        if (type.equals("UPGRADE")) d.change = "upgrade";
        else if (type.equals("CHUYEN NHUONG") || type.equals("BAO LUU")) {
            d.skip("Hợp đồng " + r.contractType().trim() + " có gói: làm trên màn Hội viên (chuyển nhượng / bảo lưu /"
                    + " nâng cấp gói), lệnh nhập chưa áp được.");
            return d;
        }
        String status = norm(r.contractStatus());
        if (status.isEmpty()) d.error("Thiếu TRẠNG THÁI HỢP ĐỒNG — chỉ nhập dòng KÍCH HOẠT.");
        else if (!status.equals("KICH HOAT") && !status.equals("BAO LUU")) {
            d.error("Trạng thái \"" + r.contractStatus().trim() + "\" chưa nhập được — chỉ nhập KÍCH HOẠT.");
        } else if (status.equals("BAO LUU")) {
            if (d.change == null) {
                /* 15/12/2026: the new package is frozen right after the import. The sheet has no freeze dates:
                   from the import day, 30 days (end exclusive), editable on the screen. */
                d.change = "freeze";
                LocalDate today = LocalDate.now(vn.vfl.crm.service.membership.freeze.LuatBaoLuu.GIO_CLB);
                d.suggestion = new ContractImportViews.Suggestion(null, today.toString(),
                        today.plusDays(FREEZE_DAYS).toString(), null);
                d.warn("Gói đang bảo lưu theo sheet: nhập xong tự bảo lưu gói từ " + today + ", " + FREEZE_DAYS
                        + " ngày (sửa ngày trên màn).");
            } else {
                d.warn("Gói đang bảo lưu theo sheet: hợp đồng nâng cấp không tự bảo lưu — bảo lưu ở màn Đơn phí"
                        + " dịch vụ.");
            }
        }

        if (date(r.soldOn()) == null) d.error("Thiếu hoặc sai ngày bán (cột DD/MM/YYYY).");
        if (blank(r.fullName())) d.error("Thiếu họ tên khách.");
        String phone = digits(r.phone());
        if (phone.length() < 8) d.error("Thiếu hoặc sai số điện thoại.");
        if (d.contractNo == null && !d.kind.equals("deposit")) d.error("Thiếu SỐ HỢP ĐỒNG.");
        if (r.revenue() == null || r.revenue().signum() <= 0) d.error("Thiếu DOANH SỐ.");
        LocalDate start = date(r.startOn());
        if (start == null) d.error("Thiếu hoặc sai NGÀY BẮT ĐẦU.");

        d.contractType = switch (type) {
            case "RENEW" -> "renew";
            case "GIA HAN" -> "extension";
            case "UPGRADE" -> "upgrade";
            default -> "new";
        };
        if (!type.isEmpty() && !Set.of("NEW", "RENEW", "GIA HAN", "UPGRADE").contains(type)) {
            d.warn("LOẠI HĐ \"" + r.contractType().trim() + "\" chưa có — nhập như hợp đồng mới.");
        }

        if (code.isEmpty()) {
            d.error("Thiếu MÃ GÓI.");
        } else {
            ProductHit p = ctx.product(code);
            if (p.error != null) d.error(p.error);
            else {
                d.product = p.view;
                if (d.contractType.equals("extension") && !"pt_package".equals(p.view.type())) {
                    d.contractType = "renew";
                    d.warn("GIA HẠN chỉ áp cho gói PT — gói này nhập như RENEW.");
                }
                if (r.revenue() != null && !d.kind.equals("deposit")
                        && r.revenue().compareTo(BigDecimal.valueOf(p.view.listPrice())) > 0) {
                    d.warn("DOANH SỐ cao hơn giá niêm yết hiện tại (" + p.view.listPrice() + ").");
                }
            }
        }
        if (phone.length() >= 8 && !blank(r.fullName())) d.customer = ctx.customer(r.customerCode(), phone, r.fullName(), d);
        if ("upgrade".equals(d.change)) {
            /* 15/12/2026: an UPGRADE contract is sold like a new one; the person importing picks the old package
               it replaces (closed from the new package's start), or none. */
            if (d.customer != null && !d.customer.isNew()) {
                d.packages = ctx.packages(Long.valueOf(d.customer.id()));
                d.suggestion = new ContractImportViews.Suggestion(onlyActive(d.packages), null, null, null);
            } else {
                d.packages = List.of();
            }
            d.warn("Hợp đồng nâng cấp: chọn gói cũ để đóng từ ngày bắt đầu gói mới (bỏ trống = giữ gói cũ).");
        }

        for (var s : List.of(new String[] {r.sale1(), "sale"}, new String[] {r.sale2(), "sale"},
                new String[] {r.pt1(), "pt"}, new String[] {r.pt2(), "pt"})) {
            if (blank(s[0])) continue;
            Emp e = ctx.employee(s[0]);
            d.sellers.add(new Seller(s[0].trim(), s[1], e == null ? null : String.valueOf(e.id), e == null ? null : e.label()));
            if (e == null) d.warn("Chưa khớp nhân viên \"" + s[0].trim() + "\" — chọn người bán trước khi nhập.");
        }
        if (d.sellers.isEmpty()) d.warn("Không có SALE / PT — hợp đồng chưa gán người bán.");
        if (date(r.dateOfBirth()) == null && !blank(r.dateOfBirth())) d.warn("Ngày sinh không đọc được — bỏ qua.");
        return d;
    }

    /**
     * Wave 2: a retail row (BÁN LẺ: DAILY, COMBO…) or a fee row (CN / NC / NÂNG CẤP / BL) becomes one sale order
     * on its own, paid in full on the sale date. Retail may be a walk-in; a fee belongs to a customer already in
     * the system. The fee only records the revenue: the transfer / upgrade / freeze itself is done on the member.
     */
    private Draft checkSale(Draft d, Context ctx, boolean fee) {
        ImportRow r = d.row;
        d.kind = fee ? "fee" : "retail";
        d.contractNo = null;
        d.groupKey = "DON:" + r.rowNo();
        if (date(r.soldOn()) == null) d.error("Thiếu hoặc sai ngày bán (cột DD/MM/YYYY).");
        if (r.revenue() == null || r.revenue().signum() <= 0) d.error("Thiếu DOANH SỐ.");

        ProductHit p = fee ? ctx.feeProduct(norm(r.productCode()), norm(r.contractNo())) : ctx.product(norm(r.productCode()));
        if (p.error != null) d.error(p.error);
        else d.product = p.view;

        String phone = digits(r.phone());
        boolean named = !blank(r.fullName()) && !Set.of("DAILY", "X", "KHACH LE").contains(norm(r.fullName()));
        if (phone.length() >= 8 && named) {
            Customer k = ctx.customer(r.customerCode(), phone, r.fullName(), d);
            if (!k.isNew()) d.customer = k;
        }
        if (fee && d.customer == null) {
            d.error("Phí phải gắn khách đã có trong hệ thống — không thấy khách " + (named ? r.fullName().trim() : "")
                    + (phone.isEmpty() ? "" : " · " + phone) + ".");
        }
        if (fee && d.customer != null) {
            /* 15/12/2026: the fee row also applies its change; the person importing confirms the package (and the
               recipient / the new package) on the screen. Without a choice only the money is recorded. */
            String code = norm(r.productCode());
            String c = FEE_CODES.contains(code) ? code : norm(r.contractNo());
            d.change = switch (c) {
                case "CN" -> "transfer";
                case "BL" -> "freeze";
                default -> "upgrade";
            };
            d.packages = ctx.packages(Long.valueOf(d.customer.id()));
            String sheetNo = blank(r.contractNo()) || FEE_CODES.contains(norm(r.contractNo())) ? null : r.contractNo().trim();
            String pick = sheetNo == null ? onlyActive(d.packages) : d.packages.stream()
                    .filter(k -> sheetNo.equalsIgnoreCase(k.contractNo())).map(ContractImportViews.PackageOption::id)
                    .findFirst().orElse(null);
            LocalDate sold = date(r.soldOn());
            String from = null, to = null, until = null;
            if ("freeze".equals(d.change) && sold != null) {
                int months = r.bonusMonths() != null && r.bonusMonths() > 0 ? r.bonusMonths() : 1;
                from = sold.toString();
                to = sold.plusDays(30L * months).toString();
            }
            if ("upgrade".equals(d.change) && date(r.endOn()) != null) until = date(r.endOn()).toString();
            d.suggestion = new ContractImportViews.Suggestion(pick, from, to, until);
            d.warn(switch (d.change) {
                case "transfer" -> "Chuyển nhượng: chọn gói của " + r.fullName().trim()
                        + " và người nhận; bỏ trống thì chỉ ghi doanh thu phí.";
                case "freeze" -> "Bảo lưu: kiểm gói và ngày (mặc định từ ngày bán, số tháng = CỘNG THÁNG); bỏ trống"
                        + " thì chỉ ghi doanh thu phí.";
                default -> "Nâng cấp: chọn gói cũ và gói mới" + (sheetNo == null ? "" : " (HĐ " + sheetNo + ")")
                        + "; bỏ trống thì chỉ ghi doanh thu phí.";
            });
            if (d.packages.isEmpty()) d.warn("Khách chưa có gói hội viên / PT nào đang chạy để áp.");
        }
        for (var s : List.of(new String[] {r.sale1(), "sale"}, new String[] {r.sale2(), "sale"},
                new String[] {r.pt1(), "pt"}, new String[] {r.pt2(), "pt"})) {
            if (blank(s[0])) continue;
            Emp e = ctx.employee(s[0]);
            d.sellers.add(new Seller(s[0].trim(), s[1], e == null ? null : String.valueOf(e.id), e == null ? null : e.label()));
            if (e == null) d.warn("Chưa khớp nhân viên \"" + s[0].trim() + "\" — chọn người bán trước khi nhập.");
        }
        return d;
    }

    /** The only running package, as the default choice; null when there are none or several. */
    private static String onlyActive(List<ContractImportViews.PackageOption> packages) {
        var active = packages.stream().filter(k -> "active".equals(k.status()) || "frozen".equals(k.status())).toList();
        return active.size() == 1 ? active.get(0).id() : null;
    }

    /** Idempotency key of a retail / fee row: the same file imported again finds the receipt it wrote. */
    static String saleKey(Long branchId, Draft d) {
        return "import:" + branchId + ":" + iso(d.row.soldOn()) + ":" + d.row.rowNo() + ":"
                + norm(d.row.productCode()).replace(' ', '_') + ":"
                + (d.row.revenue() == null ? "" : d.row.revenue().toBigInteger());
    }

    /** Retail / fee rows already imported (their receipt exists) are skipped. */
    private void markImported(Long branchId, List<Draft> drafts) {
        Map<String, Draft> byKey = new LinkedHashMap<>();
        for (Draft d : drafts) {
            if (d.isLive() && ("retail".equals(d.kind) || "fee".equals(d.kind))) byKey.put(saleKey(branchId, d), d);
        }
        if (byKey.isEmpty()) return;
        @SuppressWarnings("unchecked")
        List<String> found = em.createNativeQuery("select idempotency_key from payments where tenant_id = :t"
                        + " and idempotency_key in (:k)")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("k", byKey.keySet()).getResultList();
        for (String k : found) byKey.get(k).skip("Dòng này đã nhập trước đó.");
    }

    // ---------------------------------------------------------------------------------------------------------
    // Grouping and duplicates
    // ---------------------------------------------------------------------------------------------------------

    /** Same contract number → one group; a deposit joins its completion; same customer across a group. */
    private static void group(List<Draft> drafts) {
        Map<String, Draft> completions = new HashMap<>();
        for (Draft d : drafts) {
            if (d.isLive() && d.kind.equals("completion")) completions.putIfAbsent(d.depositKey(), d);
        }
        for (Draft d : drafts) {
            if (!d.isLive() || d.kind.equals("retail") || d.kind.equals("fee")) continue;
            if (d.kind.equals("deposit")) {
                Draft c = completions.get(d.depositKey());
                if (c != null) {
                    d.groupKey = "HD:" + c.contractNo.toUpperCase(Locale.ROOT);
                    d.contractNo = c.contractNo;
                } else {
                    d.groupKey = "COC:" + d.row.rowNo();
                    d.warn("Chỉ có tiền cọc, không thấy dòng HOÀN THIỆN HỢP ĐỒNG: hợp đồng thu một phần, chưa kích hoạt.");
                }
            } else {
                d.groupKey = "HD:" + d.contractNo.toUpperCase(Locale.ROOT);
                if (d.kind.equals("completion") && drafts.stream().noneMatch(x -> x != d && x.isLive()
                        && x.kind.equals("deposit") && x.depositKey().equals(d.depositKey()))) {
                    d.warn("Không thấy dòng ĐẶT CỌC trong file (cọc ở file trước?) — hợp đồng chỉ ghi số tiền của dòng này.");
                }
            }
        }
        Map<String, List<Draft>> groups = new LinkedHashMap<>();
        for (Draft d : drafts) if (d.isLive()) groups.computeIfAbsent(d.groupKey, k -> new ArrayList<>()).add(d);
        for (List<Draft> g : groups.values()) {
            String phone = digits(g.get(0).row.phone());
            if (g.stream().anyMatch(x -> !digits(x.row.phone()).equals(phone))) {
                g.forEach(x -> x.error("Cùng SỐ HỢP ĐỒNG nhưng khác khách — kiểm lại số hợp đồng."));
            }
        }
    }

    /**
     * The sheet price below list price is a manual discount. Above the self-apply limit the import approves the
     * request itself (allowed since 14/12, logged); the row says so, so the person importing knows before writing.
     */
    private static void checkDiscount(List<Draft> drafts, vn.vfl.crm.service.thamso.ThamSoTien.HanMucGiam limits) {
        Map<String, List<Draft>> groups = new LinkedHashMap<>();
        for (Draft d : drafts) {
            if (d.isLive() && d.duplicate == null && !"retail".equals(d.kind) && !"fee".equals(d.kind)) {
                groups.computeIfAbsent(d.groupKey, k -> new ArrayList<>()).add(d);
            }
        }
        for (List<Draft> g : groups.values()) {
            List<Draft> lines = g.stream().filter(d -> !"deposit".equals(d.kind)).toList();
            if (lines.isEmpty()) continue; // a deposit alone keeps the list price
            BigDecimal list = lines.stream().map(d -> BigDecimal.valueOf(d.product.listPrice()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal sold = g.stream().map(d -> d.row.revenue()).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (list.signum() <= 0 || sold.compareTo(list) >= 0) continue;
            BigDecimal rate = list.subtract(sold).divide(list, 4, java.math.RoundingMode.HALF_UP);
            if (rate.compareTo(limits.tuApToiDa()) > 0) {
                String msg = "Giảm " + pct(rate) + " so với giá niêm yết, vượt hạn mức tự áp " + pct(limits.tuApToiDa())
                        + " — lệnh nhập tự duyệt theo DOANH SỐ, có ghi nhật ký.";
                g.forEach(d -> d.warn(msg));
            }
        }
    }

    private static String pct(BigDecimal rate) {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    private void markDuplicates(List<Draft> drafts) {
        Map<String, List<Draft>> byNo = new LinkedHashMap<>();
        for (Draft d : drafts) if (d.isLive() && d.contractNo != null) {
            byNo.computeIfAbsent(d.contractNo.toUpperCase(Locale.ROOT), k -> new ArrayList<>()).add(d);
        }
        if (byNo.isEmpty()) return;
        @SuppressWarnings("unchecked")
        List<Object[]> found = em.createNativeQuery("""
                        select c.id, c.contract_no, c.workflow_status, k.full_name, k.phone,
                               (select string_agg(p.name, ', ' order by i.id) from order_items i
                                  join product_versions v on v.id = i.product_version_id
                                  join products p on p.id = v.product_id where i.order_id = o.id),
                               (select sum(i.gross_amount) from order_items i where i.order_id = o.id),
                               (select to_char(min(m.valid_from) at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD')
                                  from memberships m join order_items i on i.id = m.order_item_id
                                 where i.order_id = o.id),
                               (select string_agg(distinct coalesce(e.display_name, e.full_name), ', ')
                                  from sales_attributions s join employees e on e.id = s.employee_id
                                  join order_items i on i.id = s.order_item_id where i.order_id = o.id)
                          from contracts c join orders o on o.id = c.order_id join customers k on k.id = o.customer_id
                         where c.tenant_id = :t and upper(c.contract_no) in (:nos)""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("nos", byNo.keySet())
                .getResultList();
        for (Object[] f : found) {
            List<Draft> group = byNo.get(((String) f[1]).toUpperCase(Locale.ROOT));
            if (group == null) continue;
            Draft first = group.get(0);
            BigDecimal fileValue = group.stream().map(x -> x.row.revenue()).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            String fileProducts = String.join(", ", group.stream().filter(x -> x.product != null)
                    .map(x -> x.product.name()).distinct().toList());
            String fileSellers = String.join(", ", first.sellers.stream()
                    .map(s -> s.employeeName() != null ? s.employeeName() : s.name()).toList());
            String sysStart = (String) f[7];
            List<Field> fields = List.of(
                    field("Khách", (String) f[3], first.row.fullName()),
                    field("Số điện thoại", digits((String) f[4]), digits(first.row.phone())),
                    field("Gói", (String) f[5], fileProducts),
                    field("Giá trị hợp đồng", money(f[6]), money(fileValue)),
                    field("Ngày bắt đầu", sysStart, iso(first.row.startOn())),
                    field("Người bán", (String) f[8], fileSellers));
            Duplicate dup = new Duplicate(String.valueOf(f[0]), (String) f[1], (String) f[2], fields);
            for (Draft d : group) d.duplicate = dup;
        }
    }

    private static Field field(String label, String system, String file) {
        String s = system == null || system.isBlank() ? null : system.trim();
        String f = file == null || file.isBlank() ? null : file.trim();
        return new Field(label, s, f, Objects.equals(s == null ? null : norm(s), f == null ? null : norm(f)));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Lookups, loaded once per preview
    // ---------------------------------------------------------------------------------------------------------

    record ProductHit(Product view, String error) {}

    record Emp(long id, String fullName, String displayName) {
        String label() {
            return displayName == null || displayName.isBlank() ? fullName : fullName + " (" + displayName + ")";
        }
    }

    final class Context {
        final Long branchId;
        final Long tenantId = TenantContext.getCurrentTenantId();
        final Map<String, ProductHit> products = new HashMap<>();
        final List<Emp> employees;
        final Map<String, Long> productIds = new HashMap<>();

        Context(Long branchId) {
            this.branchId = branchId;
            @SuppressWarnings("unchecked")
            List<Object[]> ps = em.createNativeQuery("select id, code from products where tenant_id = :t and is_active")
                    .setParameter("t", tenantId).getResultList();
            for (Object[] p : ps) productIds.putIfAbsent(norm((String) p[1]), ((Number) p[0]).longValue());
            @SuppressWarnings("unchecked")
            List<Object[]> es = em.createNativeQuery("select id, full_name, display_name from employees "
                            + "where tenant_id = :t order by full_name")
                    .setParameter("t", tenantId).getResultList();
            employees = es.stream().map(e -> new Emp(((Number) e[0]).longValue(), (String) e[1], (String) e[2])).toList();
        }

        ProductHit product(String code) {
            return products.computeIfAbsent(code, c -> {
                Long id = productIds.get(c);
                if (id == null) return new ProductHit(null, "MÃ GÓI \"" + c + "\" chưa có trong Sản phẩm.");
                try {
                    String type = (String) em.createNativeQuery("select product_type from products where id = :p")
                            .setParameter("p", id).getSingleResult();
                    ProductVersion v = orders.phienBanDangBan(id, branchId, type, "productCode");
                    return new ProductHit(new Product(String.valueOf(v.getId()), v.getProduct().getCode(),
                            v.getProduct().getName(), v.getListPriceGross().longValue(), type), null);
                } catch (ProblemException e) {
                    return new ProductHit(null, "Gói " + c + ": " + e.getMessage());
                }
            });
        }

        /**
         * Fee product: a product with the sheet code (CN, NC, BL — "NÂNG CẤP" also tries NC), else the service
         * fee configured for that kind (transfer, upgrade, freeze — V86 creates all three).
         */
        /** Running membership / PT packages the customer uses (a seat on them), newest end first. */
        List<ContractImportViews.PackageOption> packages(Long customerId) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("""
                            select distinct m.id, m.membership_no, p.name, m.status,
                                   to_char(m.valid_from at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD'),
                                   to_char(m.valid_until at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD'),
                                   c.contract_no, m.valid_until
                              from memberships m
                              join membership_participants mp on mp.tenant_id = m.tenant_id and mp.membership_id = m.id
                                   and mp.customer_id = :c and (mp.valid_until is null or mp.valid_until > now())
                              join order_items i on i.id = m.order_item_id
                              join product_versions v on v.id = i.product_version_id
                              join products p on p.id = v.product_id
                              left join contracts c on c.tenant_id = m.tenant_id and c.order_id = i.order_id
                             where m.tenant_id = :t and m.status in ('active', 'frozen', 'pending')
                               and p.product_type in ('membership', 'pt_package')
                             order by m.valid_until desc nulls last, m.id desc""")
                    .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
            return rows.stream().map(x -> new ContractImportViews.PackageOption(String.valueOf(x[0]), (String) x[1],
                    (String) x[2], (String) x[3], (String) x[4], (String) x[5], (String) x[6])).toList();
        }

        /** Membership / PT packages on sale now: the targets of an upgrade. */
        List<ContractImportViews.ProductOption> upgradeProducts(Long branchId) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("""
                            select v.id, p.code, p.name, p.product_type
                              from products p
                              join product_versions v on v.product_id = p.id and v.tenant_id = p.tenant_id
                             where p.tenant_id = :t and p.is_active and p.product_type in ('membership', 'pt_package')
                               and v.valid_from <= now() and (v.valid_to is null or v.valid_to > now())
                             order by p.product_type, p.name, v.id desc""")
                    .setParameter("t", tenantId).getResultList();
            Map<String, ContractImportViews.ProductOption> one = new LinkedHashMap<>();
            for (Object[] x : rows) {
                one.putIfAbsent((String) x[1], new ContractImportViews.ProductOption(String.valueOf(x[0]),
                        (String) x[1], (String) x[2], (String) x[3]));
            }
            return List.copyOf(one.values());
        }

        ProductHit feeProduct(String code, String contractNo) {
            String c = FEE_CODES.contains(code) ? code : contractNo;
            String alt = c.equals("NANG CAP") ? "NC" : c.equals("NC") ? "NANG CAP" : c;
            if (productIds.containsKey(c)) return product(c);
            if (productIds.containsKey(alt)) return product(alt);
            String kind = switch (c) {
                case "CN" -> "transfer";
                case "BL" -> "freeze";
                case "NC", "NANG CAP" -> "upgrade";
                default -> null;
            };
            if (kind != null) {
                @SuppressWarnings("unchecked")
                List<String> codes = em.createNativeQuery("select code from products where tenant_id = :t and is_active"
                                + " and product_type = 'service_fee' and service_fee_kind = :k order by id")
                        .setParameter("t", tenantId).setParameter("k", kind).getResultList();
                if (!codes.isEmpty()) return product(norm(codes.get(0)));
            }
            return new ProductHit(null, "Chưa có sản phẩm phí cho \"" + c + "\" — tạo ở Sản phẩm (loại Phí dịch vụ, mã "
                    + (c.equals("NANG CAP") ? "NC" : c) + ") rồi kiểm lại.");
        }

        /** Exact display name or full name; else a unique employee whose given name(s) end with the text. */
        Emp employee(String name) {
            String n = norm(name);
            List<Emp> exact = employees.stream()
                    .filter(e -> n.equals(norm(e.displayName)) || n.equals(norm(e.fullName))).toList();
            if (exact.size() == 1) return exact.get(0);
            if (!exact.isEmpty()) return null;
            List<Emp> tail = employees.stream().filter(e -> norm(e.fullName).endsWith(" " + n)).toList();
            return tail.size() == 1 ? tail.get(0) : null;
        }

        Customer customer(String code, String phone, String name, Draft d) {
            if (!blank(code) && !norm(code).equals("X")) {
                @SuppressWarnings("unchecked")
                List<Object[]> byCode = em.createNativeQuery("select id, customer_code, full_name, phone from customers "
                                + "where tenant_id = :t and upper(customer_code) = upper(:c) and archived_at is null")
                        .setParameter("t", tenantId).setParameter("c", code.trim()).getResultList();
                if (!byCode.isEmpty()) {
                    Object[] k = byCode.get(0);
                    if (!digits((String) k[3]).endsWith(phone.substring(phone.length() - 8))) {
                        d.warn("MÃ KHÁCH HÀNG " + code.trim() + " là của " + k[2] + " (SĐT khác) — kiểm lại.");
                    }
                    return new Customer(String.valueOf(k[0]), (String) k[1], (String) k[2], (String) k[3], false);
                }
                d.warn("MÃ KHÁCH HÀNG " + code.trim() + " chưa có — tìm theo số điện thoại.");
            }
            @SuppressWarnings("unchecked")
            List<Object[]> byPhone = em.createNativeQuery("select id, customer_code, full_name, phone from customers "
                            + "where tenant_id = :t and archived_at is null "
                            + "and right(regexp_replace(coalesce(phone, ''), '\\D', '', 'g'), 9) = :p order by id")
                    .setParameter("t", tenantId).setParameter("p", phone.substring(Math.max(0, phone.length() - 9)))
                    .getResultList();
            if (byPhone.isEmpty()) return new Customer(null, null, name.trim(), phone, true);
            Object[] k = byPhone.stream().filter(x -> norm((String) x[2]).equals(norm(name))).findFirst()
                    .orElse(null);
            if (k == null) {
                d.warn("SĐT " + phone + " đã có khách khác tên (" + byPhone.get(0)[2]
                        + ") — sẽ tạo khách mới dùng chung SĐT.");
                d.sharedPhone = true;
                return new Customer(null, null, name.trim(), phone, true);
            }
            return new Customer(String.valueOf(k[0]), (String) k[1], (String) k[2], (String) k[3], false);
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Row draft
    // ---------------------------------------------------------------------------------------------------------

    static final class Draft {
        final ImportRow row;
        final List<String> errors = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        final List<Seller> sellers = new ArrayList<>();
        String kind;
        String contractNo;
        String contractType;
        String groupKey;
        boolean skipped;
        /** The phone belongs to a customer with another name: a new customer shares it. */
        boolean sharedPhone;
        /** transfer / upgrade / freeze: the package change this row carries (15/12/2026); null = none. */
        String change;
        List<ContractImportViews.PackageOption> packages;
        ContractImportViews.Suggestion suggestion;
        Customer customer;
        Product product;
        Duplicate duplicate;

        Draft(ImportRow row) {
            this.row = row;
        }

        void error(String m) {
            if (!errors.contains(m)) errors.add(m);
        }

        void warn(String m) {
            if (!warnings.contains(m)) warnings.add(m);
        }

        void skip(String m) {
            skipped = true;
            warnings.add(m);
        }

        /** Still a candidate for import (not skipped; errors are added later and keep it in its group). */
        boolean isLive() {
            return !skipped && errors.isEmpty();
        }

        /** Idempotency part of the group: the contract number, or for a deposit alone its phone + package + start. */
        String groupKeyStable() {
            return groupKey != null && groupKey.startsWith("COC:") ? "COC:" + depositKey() : groupKey;
        }

        String depositKey() {
            return digits(row.phone()) + "|" + norm(row.productCode()) + "|" + iso(row.startOn());
        }

        PreviewRow view() {
            String status = skipped ? "skipped" : !errors.isEmpty() ? "error" : duplicate != null ? "duplicate" : "ready";
            return new PreviewRow(row.rowNo(), kind, status, skipped || !errors.isEmpty() ? null : groupKey, contractNo,
                    skipped ? null : contractType, List.copyOf(errors), List.copyOf(warnings), customer, product,
                    List.copyOf(sellers), duplicate, change, packages, suggestion);
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    /** Upper case, no accents, single spaces: "Đặt  cọc" → "DAT COC". */
    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return n.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    static String digits(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static LocalDate date(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return LocalDate.parse(iso.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static String iso(String s) {
        LocalDate d = date(s);
        return d == null ? null : d.toString();
    }

    private static String money(Object v) {
        if (v == null) return null;
        return String.format(Locale.ROOT, "%,d", new BigDecimal(String.valueOf(v)).longValue()).replace(',', '.');
    }
}
