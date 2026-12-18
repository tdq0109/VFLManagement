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
    private final vn.vfl.crm.service.customer.HoSoKhachService customerProfiles;

    /** What the commit needs from the check: the club, every row's draft, and the lookups. */
    record Analysis(Long branchId, List<Draft> drafts, Context ctx) {}

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public ContractImportViews.Preview preview(ContractImportViews.PreviewRequest req) {
        Analysis a = req == null ? analyse(null, null, null, null)
                : analyse(req.branchId(), req.rows(), req.sellers(), req.customers());
        return view(a);
    }

    /** Checks and groups the rows; read-only, also used by the commit so both always agree. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Analysis analyse(String rawBranch, List<ImportRow> input) {
        return analyse(rawBranch, input, null, null);
    }

    /**
     * As above, with the choices made on the screen: sheet seller name → employee id, and row number → customer
     * to use when the row's phone belongs to someone with another name (id, or "new").
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Analysis analyse(String rawBranch, List<ImportRow> input, Map<String, String> sellers,
                            Map<String, String> customers) {
        Long branchId = branch(rawBranch);
        List<ImportRow> rows = input == null ? List.of() : input;
        if (rows.isEmpty()) throw new ProblemException(400, "File không có dòng dữ liệu nào.");
        if (rows.size() > MAX_ROWS) {
            throw new ProblemException(400, "Mỗi lần nhập tối đa " + MAX_ROWS + " dòng — chia file ra.");
        }
        Context ctx = new Context(branchId);
        if (sellers != null) sellers.forEach((k, v) -> { if (!blank(v)) ctx.sellerChoice.put(norm(k), v.trim()); });
        if (customers != null) customers.forEach((k, v) -> { if (!blank(v)) ctx.customerChoice.put(k.trim(), v.trim()); });
        List<Draft> drafts = rows.stream().map(r -> check(r, ctx)).toList();
        group(drafts);
        markSharedPhones(drafts);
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
        return new ContractImportViews.Preview(String.valueOf(branchId), out.size(), ready, dup, err, skip, out, people);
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


    private Draft check(ImportRow r, Context ctx) {
        Draft d = new Draft(r);
        String card = norm(r.cardType());
        String code = norm(r.productCode());
        String type = norm(r.contractType());
        String pay = norm(r.paymentStatus());
        d.contractNo = NOT_A_NUMBER.contains(norm(r.contractNo())) ? null : r.contractNo().trim();
        d.kind = pay.startsWith("DAT COC") ? "deposit" : pay.startsWith("HOAN THIEN") ? "completion" : "contract";

        boolean fee = FEE_CODES.contains(code) || FEE_CODES.contains(norm(r.contractNo()));
        String status = norm(r.contractStatus());
        /* 16/12/2026 (chủ repo): transfers, upgrades and freezes are not imported at all — fee rows CN / NC /
           NÂNG CẤP / BL, UPGRADE contracts and contracts whose package is frozen are skipped; they are done on
           the member's screens. */
        if (fee) {
            d.kind = "fee";
            d.skip("Dòng phí " + (FEE_CODES.contains(code) ? r.productCode() : r.contractNo()).trim()
                    + ": lệnh nhập bỏ qua — chuyển nhượng / nâng cấp / bảo lưu làm trên màn Hội viên.");
            return d;
        }
        if (card.equals("BAN LE")) return checkSale(d, ctx);
        if (type.equals("UPGRADE") || type.equals("CHUYEN NHUONG") || type.equals("BAO LUU")) {
            d.skip("Hợp đồng " + r.contractType().trim() + ": lệnh nhập bỏ qua — làm trên màn Hội viên.");
            return d;
        }
        if (status.equals("BAO LUU")) {
            d.skip("Hợp đồng đang BẢO LƯU: lệnh nhập bỏ qua — nhập tay trên màn Hợp đồng rồi bảo lưu gói.");
            return d;
        }
        if (status.isEmpty()) d.error("contractStatus", "Thiếu TRẠNG THÁI HỢP ĐỒNG — chỉ nhập dòng KÍCH HOẠT.");
        else if (!status.equals("KICH HOAT")) {
            d.error("contractStatus", "Trạng thái \"" + r.contractStatus().trim() + "\" chưa nhập được — chỉ nhập KÍCH HOẠT.");
        }

        if (date(r.soldOn()) == null) d.error("soldOn", "Thiếu hoặc sai ngày bán (cột DD/MM/YYYY).");
        if (blank(r.fullName())) d.error("fullName", "Thiếu họ tên khách.");
        String phone = digits(r.phone());
        if (phone.length() < 8) d.error("phone", "Thiếu hoặc sai số điện thoại.");
        if (d.contractNo == null && !d.kind.equals("deposit")) d.error("contractNo", "Thiếu SỐ HỢP ĐỒNG.");
        if (r.revenue() == null || r.revenue().signum() <= 0) d.error("revenue", "Thiếu DOANH SỐ.");
        LocalDate start = date(r.startOn());
        if (start == null) d.error("startOn", "Thiếu hoặc sai NGÀY BẮT ĐẦU.");

        d.contractType = switch (type) {
            case "RENEW" -> "renew";
            case "GIA HAN" -> "extension";
            case "UPGRADE" -> "upgrade";
            default -> "new";
        };
        if (!type.isEmpty() && !Set.of("NEW", "RENEW", "GIA HAN", "UPGRADE").contains(type)) {
            d.warn("contractType", "LOẠI HĐ \"" + r.contractType().trim() + "\" chưa có — nhập như hợp đồng mới.");
        }

        if (code.isEmpty()) {
            d.error("productCode", "Thiếu MÃ GÓI.");
        } else {
            ProductHit p = ctx.product(code);
            if (p.error != null) d.error("productCode", p.error);
            else {
                d.product = p.view;
                if (d.contractType.equals("extension") && !"pt_package".equals(p.view.type())) {
                    d.contractType = "renew";
                    d.warn("contractType", "GIA HẠN chỉ áp cho gói PT — gói này nhập như RENEW.");
                }
                /* 16/12/2026: DOANH SỐ includes VAT, list prices do not — compare before VAT. Above the list
                   price the write refuses the contract, so this is an error here too. */
                if (r.revenue() != null && !d.kind.equals("deposit")
                        && net(r.revenue(), p.view).subtract(BigDecimal.valueOf(p.view.listPrice()))
                                .compareTo(BigDecimal.ONE) >= 0) {
                    d.error("revenue", "DOANH SỐ chưa VAT (" + whole(net(r.revenue(), p.view)) + ") cao hơn giá niêm yết "
                            + "chưa VAT của " + p.view.code() + " (" + p.view.listPrice() + ").");
                }
            }
        }
        if (phone.length() >= 8 && !blank(r.fullName())) d.customer = ctx.customer(r.customerCode(), phone, r.fullName(), r.idNumber(), d);
        /* 16/12/2026: a contract needs a seller (the write refuses one without), so none is an error here. */
        addSellers(d, ctx, true);
        if (date(r.dateOfBirth()) == null && !blank(r.dateOfBirth())) d.warn("dateOfBirth", "Ngày sinh không đọc được — bỏ qua.");
        /* 18/12/2026: under 18 still imports; the guardian is added afterwards (reminder task, contract detail). */
        if (d.customer != null && underAgeWithoutGuardian(d.customer, date(r.dateOfBirth()))) {
            d.warn("dateOfBirth", "Khách dưới 18 tuổi — vẫn nhập được; nhập xong bổ sung người giám hộ ở hồ sơ khách.");
        }
        return d;
    }

    /**
     * Wave 2: a retail row (BÁN LẺ: DAILY, COMBO…) becomes one sale order on its own, paid in full on the sale
     * date. It may be a walk-in. (Fee rows CN / NC / NÂNG CẤP / BL are skipped since 16/12/2026.)
     */
    private Draft checkSale(Draft d, Context ctx) {
        ImportRow r = d.row;
        d.kind = "retail";
        d.contractNo = null;
        d.groupKey = "DON:" + r.rowNo();
        if (date(r.soldOn()) == null) d.error("soldOn", "Thiếu hoặc sai ngày bán (cột DD/MM/YYYY).");
        if (r.revenue() == null || r.revenue().signum() <= 0) d.error("revenue", "Thiếu DOANH SỐ.");

        ProductHit p = ctx.product(norm(r.productCode()));
        if (p.error != null) d.error("productCode", p.error);
        else d.product = p.view;

        String phone = digits(r.phone());
        boolean named = !blank(r.fullName()) && !Set.of("DAILY", "X", "KHACH LE").contains(norm(r.fullName()));
        if (phone.length() >= 8 && named) {
            Customer k = ctx.customer(r.customerCode(), phone, r.fullName(), r.idNumber(), d);
            if (!k.isNew()) d.customer = k;
        }
        addSellers(d, ctx, false);
        return d;
    }

    /** SALE1/2, PT1/2 of the row. A name the screen mapped to an employee counts as matched. */
    private static void addSellers(Draft d, Context ctx, boolean required) {
        ImportRow r = d.row;
        int usable = 0;
        for (String[] s : List.of(new String[] {r.sale1(), "sale", "sale1"}, new String[] {r.sale2(), "sale", "sale2"},
                new String[] {r.pt1(), "pt", "pt1"}, new String[] {r.pt2(), "pt", "pt2"})) {
            if (blank(s[0])) continue;
            Emp e = ctx.employee(s[0]);
            d.sellers.add(new Seller(s[0].trim(), s[1], e == null ? null : String.valueOf(e.id), e == null ? null : e.label()));
            if (e != null || ctx.sellerChoice.containsKey(norm(s[0]))) usable++;
            else d.warn(s[2], "Chưa khớp nhân viên \"" + s[0].trim() + "\" — bấm ô để chọn nhân viên.");
        }
        if (required && usable == 0) {
            d.error("sale1", d.sellers.isEmpty() ? "Không có SALE / PT — nhập tên người bán."
                    : "Chưa khớp được người bán nào — bấm ô SALE / PT để chọn nhân viên.");
        }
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
                    d.warn("paymentStatus", "Chỉ có tiền cọc, không thấy dòng HOÀN THIỆN HỢP ĐỒNG: gói vẫn kích hoạt, phần còn lại thu tiếp trên màn Hợp đồng.");
                }
            } else {
                d.groupKey = "HD:" + d.contractNo.toUpperCase(Locale.ROOT);
                if (d.kind.equals("completion") && drafts.stream().noneMatch(x -> x != d && x.isLive()
                        && x.kind.equals("deposit") && x.depositKey().equals(d.depositKey()))) {
                    d.warn("paymentStatus", "Không thấy dòng ĐẶT CỌC trong file (cọc ở file trước?) — hợp đồng chỉ ghi số tiền của dòng này.");
                }
            }
        }
        Map<String, List<Draft>> groups = new LinkedHashMap<>();
        for (Draft d : drafts) if (d.isLive()) groups.computeIfAbsent(d.groupKey, k -> new ArrayList<>()).add(d);
        for (List<Draft> g : groups.values()) {
            String phone = digits(g.get(0).row.phone());
            if (g.stream().anyMatch(x -> !digits(x.row.phone()).equals(phone))) {
                g.forEach(x -> x.error("contractNo", "Cùng SỐ HỢP ĐỒNG nhưng khác khách — kiểm lại số hợp đồng."));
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
            BigDecimal sold = netRevenue(g);
            if (sold.subtract(list).compareTo(BigDecimal.ONE) >= 0) {
                /* Deposit + completion together above the list price: the write refuses it. */
                String msg = "DOANH SỐ cộng các dòng, chưa VAT (" + whole(sold) + ") cao hơn giá niêm yết chưa VAT ("
                        + list.toBigInteger() + ").";
                g.forEach(d -> d.error("revenue", msg));
                continue;
            }
            if (list.signum() <= 0 || sold.compareTo(list) >= 0) continue;
            BigDecimal rate = list.subtract(sold).divide(list, 4, java.math.RoundingMode.HALF_UP);
            if (rate.compareTo(limits.tuApToiDa()) > 0) {
                String msg = "Giảm " + pct(rate) + " so với giá niêm yết, vượt hạn mức tự áp " + pct(limits.tuApToiDa())
                        + " — lệnh nhập tự duyệt theo DOANH SỐ, có ghi nhật ký.";
                g.forEach(d -> d.warn("revenue", msg));
            }
        }
    }

    /** A row's DOANH SỐ without VAT, by the VAT of its package; scale 2. */
    static BigDecimal net(BigDecimal revenue, Product p) {
        BigDecimal rate = p == null || p.taxRate() == null ? BigDecimal.ZERO : p.taxRate();
        return revenue.divide(BigDecimal.ONE.add(rate), 2, java.math.RoundingMode.HALF_UP);
    }

    /** What a contract group sold, before VAT: each row's DOANH SỐ ÷ (1 + VAT of its package). */
    static BigDecimal netRevenue(List<Draft> group) {
        return group.stream().filter(d -> d.row.revenue() != null && d.product != null)
                .map(d -> net(d.row.revenue(), d.product)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static java.math.BigInteger whole(BigDecimal v) {
        return v.setScale(0, java.math.RoundingMode.HALF_UP).toBigInteger();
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
            for (Draft d : group) {
                d.duplicate = dup;
                if ("awaiting_payment".equals(dup.status())) {
                    d.warn("contractNo", "Hợp đồng này đã nhập trước, còn chờ thu tiền — nhập lần này sẽ kích hoạt gói.");
                }
            }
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
        /** Choices made on the screen (16/12/2026): normalised seller name → employee id; row no → customer. */
        final Map<String, String> sellerChoice = new HashMap<>();
        final Map<String, String> customerChoice = new HashMap<>();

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
                            v.getProduct().getName(), v.getListPriceGross().longValue(), type,
                            v.getTaxRate() == null ? BigDecimal.ZERO : v.getTaxRate()), null);
                } catch (ProblemException e) {
                    return new ProductHit(null, "Gói " + c + ": " + e.getMessage());
                }
            });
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

        Customer customer(String code, String phone, String name, String idNumber, Draft d) {
            if (!blank(code) && !norm(code).equals("X")) {
                @SuppressWarnings("unchecked")
                List<Object[]> byCode = em.createNativeQuery("select id, customer_code, full_name, phone from customers "
                                + "where tenant_id = :t and upper(customer_code) = upper(:c) and archived_at is null")
                        .setParameter("t", tenantId).setParameter("c", code.trim()).getResultList();
                if (!byCode.isEmpty()) {
                    Object[] k = byCode.get(0);
                    if (!digits((String) k[3]).endsWith(phone.substring(phone.length() - 8))) {
                        d.warn("customerCode", "MÃ KHÁCH HÀNG " + code.trim() + " là của " + k[2] + " (SĐT khác) — kiểm lại.");
                    }
                    return new Customer(String.valueOf(k[0]), (String) k[1], (String) k[2], (String) k[3], false);
                }
                d.warn("customerCode", "MÃ KHÁCH HÀNG " + code.trim() + " chưa có — tìm theo số điện thoại.");
            }
            /* 17/12/2026: the ID number (CCCD or passport) is one person. Already on file → the package goes to
               that customer (a renewal, say); the person importing sees the customer's packages to make sure. */
            String id = blank(idNumber) || norm(idNumber).equals("X")
                    ? null : vn.vfl.crm.service.customer.HoSoKhachService.normalizeIdNumber(idNumber);
            if (id != null && !vn.vfl.crm.service.customer.HoSoKhachService.isValidIdNumber(id)) {
                d.error("idNumber", vn.vfl.crm.service.customer.HoSoKhachService.MSG_ID_NUMBER);
            } else if (id != null) {
                vn.vfl.crm.entity.customer.Customer owner;
                try {
                    owner = customerProfiles.findByIdNumber(tenantId, id);
                } catch (ProblemException e) {
                    owner = null; // no PII key configured: the ID number is checked when written
                }
                if (owner != null) {
                    Customer k = new Customer(String.valueOf(owner.getId()), owner.getCustomerCode(), owner.getFullName(),
                            owner.getPhone(), false);
                    boolean same = norm(owner.getFullName()).equals(norm(name))
                            && digits(owner.getPhone()).endsWith(phone.substring(Math.max(0, phone.length() - 9)));
                    if (!same) {
                        d.idMatch = new ContractImportViews.IdMatch(k, packagesOf(owner.getId()));
                        d.warn("idNumber", "CCCD / hộ chiếu này đã có ở hồ sơ " + owner.getCustomerCode() + " · "
                                + owner.getFullName() + (owner.getPhone() == null ? "" : " · " + owner.getPhone())
                                + " — gói sẽ thêm cho khách này. Bấm ô để xem các gói đang có; không phải cùng người thì sửa lại CCCD.");
                    }
                    return k;
                }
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
            if (k != null) return new Customer(String.valueOf(k[0]), (String) k[1], (String) k[2], (String) k[3], false);

            /* 16/12/2026: the phone belongs to someone with another name. The person importing decides on the
               screen: one of those customers (a typo in the name), or a new customer sharing the phone. */
            List<Customer> options = byPhone.stream()
                    .map(x -> new Customer(String.valueOf(x[0]), (String) x[1], (String) x[2], (String) x[3], false))
                    .toList();
            d.customerOptions = options;
            String choice = customerChoice.get(String.valueOf(d.row.rowNo()));
            Customer picked = choice == null ? null
                    : options.stream().filter(c -> c.id().equals(choice)).findFirst().orElse(null);
            if (picked != null) return picked;
            if (!"new".equals(choice)) {
                d.warn("phone", "SĐT " + phone + " đã có khách khác tên (" + options.get(0).name()
                        + (options.size() > 1 ? " và " + (options.size() - 1) + " người khác" : "")
                        + ") — bấm ô để chọn: dùng khách có sẵn hay tạo khách mới (mặc định tạo khách mới).");
            }
            return new Customer(null, null, name.trim(), phone, true);
        }
    }

    /** The customer's latest packages (newest first), to compare with the row. */
    private List<ContractImportViews.OwnedPackage> packagesOf(Long customerId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select m.membership_no, p.name, m.status,
                               to_char(m.valid_from at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD'),
                               to_char(m.valid_until at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD'),
                               (select c.contract_no from contracts c where c.order_id = o.id order by c.id limit 1)
                          from memberships m join order_items i on i.id = m.order_item_id
                          join orders o on o.id = i.order_id
                          join product_versions v on v.id = i.product_version_id join products p on p.id = v.product_id
                         where o.customer_id = :k
                         order by m.valid_from desc nulls first, m.id desc limit 10""")
                .setParameter("k", customerId).getResultList();
        return rows.stream().map(x -> new ContractImportViews.OwnedPackage((String) x[0], (String) x[1], (String) x[2],
                (String) x[3], (String) x[4], (String) x[5])).toList();
    }

    /**
     * 17/12/2026: two rows of the file with the same phone and different names become two customers sharing the
     * phone. Shown so a typo in one name (same person) can be fixed before importing.
     */
    private static void markSharedPhones(List<Draft> drafts) {
        Map<String, List<Draft>> byPhone = new LinkedHashMap<>();
        for (Draft d : drafts) {
            if (!d.isLive() || d.customer == null || !d.customer.isNew()) continue;
            String p = digits(d.row.phone());
            byPhone.computeIfAbsent(p.substring(Math.max(0, p.length() - 9)), k -> new ArrayList<>()).add(d);
        }
        for (List<Draft> same : byPhone.values()) {
            for (Draft d : same) {
                List<String> others = same.stream().filter(o -> !norm(o.row.fullName()).equals(norm(d.row.fullName())))
                        .map(o -> o.row.fullName().trim() + " (dòng " + o.row.rowNo() + ")").distinct().toList();
                if (!others.isEmpty()) {
                    d.warn("phone", "SĐT trùng với " + String.join(", ", others) + " trong file — sẽ tạo các khách riêng "
                            + "dùng chung SĐT. Cùng một người thì sửa họ tên cho giống nhau.");
                }
            }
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
        Customer customer;
        Product product;
        Duplicate duplicate;

        Draft(ImportRow row) {
            this.row = row;
        }

        /** Problems by sheet column (field of ImportRow; null = the row as a whole), 16/12/2026. */
        final List<ContractImportViews.Issue> issues = new ArrayList<>();
        /** Customers already using the row's phone under another name: the person importing picks one or "new". */
        List<Customer> customerOptions;
        /** The row's ID number belongs to an existing customer with another name or phone (17/12/2026). */
        ContractImportViews.IdMatch idMatch;

        void error(String m) {
            error(null, m);
        }

        void error(String field, String m) {
            if (!errors.contains(m)) {
                errors.add(m);
                issues.add(new ContractImportViews.Issue(field, "error", m));
            }
        }

        void warn(String m) {
            warn(null, m);
        }

        void warn(String field, String m) {
            if (!warnings.contains(m)) {
                warnings.add(m);
                issues.add(new ContractImportViews.Issue(field, "warning", m));
            }
        }

        void skip(String m) {
            skipped = true;
            warnings.add(m);
            issues.add(new ContractImportViews.Issue(null, "warning", m));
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
                    List.copyOf(sellers), duplicate, List.copyOf(issues), customerOptions, idMatch);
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

    /** New customer: the sheet's date of birth. Existing customer: their profile (date of birth, guardian). */
    private boolean underAgeWithoutGuardian(Customer k, LocalDate sheetDob) {
        if (k.isNew() || k.id() == null) {
            Integer age = vn.vfl.crm.service.customer.HoSoKhachService.tuoi(sheetDob);
            return age != null && age < vn.vfl.crm.service.customer.HoSoKhachService.TUOI_TRUONG_THANH;
        }
        var c = em.find(vn.vfl.crm.entity.customer.Customer.class, Long.valueOf(k.id()));
        return vn.vfl.crm.service.customer.HoSoKhachService.needsGuardian(c);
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
