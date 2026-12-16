package vn.vfl.crm.service.contractimport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.contractimport.ContractImportViews.GroupResult;
import vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow;
import vn.vfl.crm.dto.contractimport.ContractImportViews.Seller;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.contractimport.ContractImportPreviewService.Draft;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Writes ONE contract of a "DOANH SỐ" import in its own transaction, so a bad group never undoes the others.
 * The contract goes through the normal create command (pricing, customer + lead, sellers), then
 * {@link HopDongCommandService#hoanTatTuLenhNhap} finishes it as the sale that already happened.
 */
@Service
@RequiredArgsConstructor
public class ContractImportWriter {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    static final String NOTE = "Nhập từ sheet DOANH SỐ";

    @PersistenceContext
    private EntityManager em;

    private final HopDongCommandService contracts;
    private final vn.vfl.crm.repository.OrderRepository orderRepository;
    private final vn.vfl.crm.repository.PaymentRepository paymentRepository;
    private final vn.vfl.crm.service.finance.PhanBoThanhToan allocation;
    private final vn.vfl.crm.service.sales.contract.SaleBanHopDong saleSellers;
    private final vn.vfl.crm.service.AuditService auditService;
    private final vn.vfl.crm.service.membership.ImportedMembershipChanges packageChanges;
    private final vn.vfl.crm.service.membership.MembershipFreezeService freezes;
    private final vn.vfl.crm.repository.MembershipRepository memberships;
    /** Receipt document (biên nhận) for a confirmed payment; optional like in the other sale flows. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien moneyEvents;

    /** A new contract for the group (deposit + completion, or the lines of one contract number). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public GroupResult create(Long branchId, List<Draft> group, Map<String, String> sellerChoice,
                              Map<String, vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction> actions) {
        Draft first = group.get(0);
        Long sourceId = first.customer.isNew() ? sourceId(first.row.source()) : null;
        List<Draft> lines = group.stream().filter(d -> !"deposit".equals(d.kind)).toList();
        boolean depositOnly = lines.isEmpty();
        if (depositOnly) lines = group;

        CreateOrderRequest req = new CreateOrderRequest();
        req.setBranchId(branchId);
        req.setChannel("contract");
        req.setContractType(lines.get(0).contractType);
        req.setImportFromSheet(true);
        req.setNotes(notes(group));
        if (first.customer.isNew()) {
            if (sourceId == null) {
                throw new ProblemException(400, "Công ty chưa khai nguồn khách nào — thêm ở Cài đặt › Nguồn khách.");
            }
            req.setNewCustomer(newCustomer(first.row, sourceId));
            if (first.sharedPhone) {
                req.getNewCustomer().setLyDoNguoiKhac(NOTE + ": khác tên với khách đang dùng SĐT này.");
            }
        } else {
            req.setCustomerId(Long.valueOf(first.customer.id()));
        }
        List<String> sellers = sellers(group, sellerChoice);
        if (sellers.isEmpty()) {
            throw new ProblemException(400, "Chưa có người bán — chọn SALE / PT cho dòng này rồi nhập lại.");
        }
        req.setSaleBanIds(sellers);

        List<OrderItemRequest> items = new ArrayList<>();
        BigDecimal listTotal = BigDecimal.ZERO;
        for (Draft d : lines) {
            OrderItemRequest i = new OrderItemRequest();
            i.setProductVersionId(Long.valueOf(d.product.versionId()));
            i.setQuantity(1);
            i.setSaleType(switch (d.contractType) {
                case "renew" -> "renew";
                case "extension" -> "extend";
                case "upgrade" -> "upgrade";
                default -> "new";
            });
            i.setBonusSessions(positive(d.row.bonusSessions()));
            i.setBonusDays(positive(d.row.bonusDays()));
            i.setBonusMonths(positive(d.row.bonusMonths()));
            i.setRequestedStartAt(startOfDay(d.row.startOn()));
            items.add(i);
            listTotal = listTotal.add(BigDecimal.valueOf(d.product.listPrice()));
        }
        req.setItems(items);

        /* Contract value = everything the sheet says was sold (deposit + completion). A deposit on its own
           does not say the full price: the contract keeps the list price and stays partly paid.
           16/12/2026: the sheet's DOANH SỐ includes VAT while list prices are before VAT (QĐ1), so the
           discount is worked out before VAT: list price − DOANH SỐ ÷ (1 + VAT of the row's package), in whole
           đồng so the VAT added back gives a whole-đồng contract total. */
        BigDecimal value = depositOnly ? listTotal
                : ContractImportPreviewService.netRevenue(group).setScale(0, RoundingMode.HALF_UP);
        BigDecimal discount = listTotal.subtract(value);
        if (discount.compareTo(BigDecimal.ONE.negate()) <= 0) {
            throw new ProblemException(400, "DOANH SỐ chưa VAT (" + value.toBigInteger()
                    + ") cao hơn giá niêm yết chưa VAT (" + listTotal.toBigInteger() + ") — kiểm lại giá gói hoặc dòng sheet.");
        }
        discount = discount.max(BigDecimal.ZERO);
        if (discount.signum() > 0) {
            req.setDiscountSource("manual");
            req.setManualAmount(discount.toPlainString());
            req.setManualReason(NOTE);
        } else {
            req.setDiscountSource("none");
        }

        String key = "import:" + branchId + ":" + first.groupKeyStable();
        var hd = contracts.tao(req, key);
        Long contractId = Long.valueOf(hd.id());

        List<HopDongCommandService.KhoanNhap> payments = new ArrayList<>();
        for (Draft d : group) {
            if (d.row.revenue() == null || d.row.revenue().signum() <= 0) continue;
            payments.add(new HopDongCommandService.KhoanNhap(
                    d.row.revenue().setScale(0, RoundingMode.HALF_UP).longValueExact(), method(d.row.paymentMethod()),
                    midday(d.row.soldOn()), NOTE + " — dòng " + d.row.rowNo()
                    + (d.row.receiptNo() == null ? "" : ", BN " + d.row.receiptNo()),
                    key + ":dong" + d.row.rowNo()));
        }
        /* VAT is rounded per line, so the contract total can differ from the sheet by a few đồng: the last
           receipt takes the difference, so the contract ends fully paid and nothing is collected twice. */
        long rounding = depositOnly || payments.isEmpty() ? 0 : contractTotal(contractId) - payments.stream()
                .mapToLong(HopDongCommandService.KhoanNhap::soTien).sum();
        if (rounding != 0) {
            HopDongCommandService.KhoanNhap last = payments.remove(payments.size() - 1);
            if (Math.abs(rounding) > 10L * lines.size() || last.soTien() + rounding <= 0) {
                throw new ProblemException(400, "Tổng hợp đồng sau VAT lệch DOANH SỐ " + rounding + "đ — kiểm lại dòng sheet.");
            }
            payments.add(new HopDongCommandService.KhoanNhap(last.soTien() + rounding, last.phuongThuc(), last.ngayThu(),
                    last.ghiChu() + " (làm tròn VAT " + (rounding > 0 ? "+" : "") + rounding + "đ)", last.khoa()));
        }
        contracts.hoanTatTuLenhNhap(contractId, first.contractNo, midday(first.row.soldOn()), payments, NOTE);
        if (!depositOnly) startOnSheetDate(contractId, startOfDay(lines.get(0).row.startOn()));

        List<String> notes = new ArrayList<>(endDateNotes(contractId, lines));
        if (depositOnly) notes.add("Mới thu tiền cọc — thu tiếp phần còn lại trên màn Hợp đồng.");
        /* 15/12/2026: a contract the sheet marks BẢO LƯU freezes its new package. */
        Draft fr = lines.stream().filter(d -> "freeze".equals(d.change)).findFirst().orElse(null);
        if (fr != null) {
            notes.add(freezeNew(contractId, fr, actions == null ? null : actions.get(String.valueOf(fr.row.rowNo())),
                    depositOnly, first.contractNo));
        }
        /* 15/12/2026: an UPGRADE contract closes the old package the person importing picked. */
        Draft up = lines.stream().filter(d -> "upgrade".equals(d.change)).findFirst().orElse(null);
        if (up != null && !depositOnly) {
            String old = chosenPackage(up, actions == null ? null : actions.get(String.valueOf(up.row.rowNo())));
            if (old == null) {
                notes.add("Chưa chọn gói cũ — gói cũ giữ nguyên.");
            } else {
                var line = firstLine(contractId);
                var fresh = memberships.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(
                        vn.vfl.crm.config.TenantContext.getCurrentTenantId(), line.getId()).getFirst();
                notes.add("Đã " + packageChanges.closeForUpgrade(Long.valueOf(old), fresh, line,
                        startOfDay(up.row.startOn()), NOTE + " — HĐ nâng cấp " + first.contractNo, key) + ".");
            }
        }
        return new GroupResult(first.groupKey, first.kind, first.contractNo, rowNos(group), "created", String.valueOf(contractId),
                notes.isEmpty() ? null : String.join(" ", notes));
    }

    private vn.vfl.crm.entity.sales.OrderItem firstLine(Long contractId) {
        @SuppressWarnings("unchecked")
        List<Number> itemIds = em.createNativeQuery("select i.id from order_items i join contracts c"
                        + " on c.order_id = i.order_id where c.id = :c order by i.line_no")
                .setParameter("c", contractId).getResultList();
        return em.find(vn.vfl.crm.entity.sales.OrderItem.class, itemIds.get(0).longValue());
    }

    /**
     * Freezes the package a BẢO LƯU contract just created, over the dates chosen on the screen (else the
     * suggestion: from the import day, 30 days). Anything that stops it becomes a note, never a failed group:
     * the contract and its money are already right.
     */
    private String freezeNew(Long contractId, Draft d,
                             vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction a, boolean depositOnly,
                             String contractNo) {
        if (a != null && Boolean.TRUE.equals(a.skip())) return "Sheet ghi BẢO LƯU — đã chọn không bảo lưu.";
        if (depositOnly) return "Sheet ghi BẢO LƯU — mới thu cọc, chưa bảo lưu gói.";
        var sug = d.suggestion;
        String from = pick(a == null ? null : a.freezeFrom(), sug == null ? null : sug.freezeFrom());
        String to = pick(a == null ? null : a.freezeTo(), sug == null ? null : sug.freezeTo());
        if (from == null || to == null) return "Sheet ghi BẢO LƯU — chưa có ngày, bảo lưu ở màn Đơn phí dịch vụ.";
        OffsetDateTime start = startOfDay(from), end = startOfDay(to);
        if (start == null || end == null || !end.isAfter(start)) {
            return "Sheet ghi BẢO LƯU — ngày bảo lưu không hợp lệ (" + from + " → " + to + "), chưa bảo lưu.";
        }
        var fresh = memberships.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(
                vn.vfl.crm.config.TenantContext.getCurrentTenantId(), firstLine(contractId).getId()).getFirst();
        if (!"active".equals(fresh.getStatus())) {
            return "Sheet ghi BẢO LƯU — gói " + fresh.getMembershipNo() + " đang " + fresh.getStatus()
                    + ", chưa bảo lưu được; bảo lưu ở màn Đơn phí dịch vụ.";
        }
        var f = freezes.recordFromImport(fresh.getId(), start, end, null, NOTE + " — HĐ " + contractNo + " ghi BẢO LƯU");
        return "Đã bảo lưu gói " + fresh.getMembershipNo() + " " + from + " → " + to + " (#" + f.getId() + ").";
    }

    /** "Use the file version" for an existing contract: the file's sellers replace the contract's. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public GroupResult applySellers(List<Draft> group, Map<String, String> sellerChoice) {
        Draft first = group.get(0);
        List<String> sellers = sellers(group, sellerChoice);
        if (sellers.isEmpty()) throw new ProblemException(400, "File không có người bán khớp nhân viên nào.");
        contracts.ganNguoiBan(Long.valueOf(first.duplicate.contractId()), new HopDongCommandService.GanNguoiBan(sellers));
        List<String> other = first.duplicate.fields().stream()
                .filter(f -> !f.same() && !"Người bán".equals(f.label())).map(f -> f.label()).toList();
        String msg = "Đã đổi người bán theo file."
                + (other.isEmpty() ? "" : " Chưa đổi " + String.join(", ", other).toLowerCase()
                + " — hợp đồng đã chốt không sửa từ file được.");
        return new GroupResult(first.groupKey, first.kind, first.contractNo, rowNos(group), "updated", first.duplicate.contractId(), msg);
    }

    // ---------------------------------------------------------------------------------------------------------

    /** Up to two sellers in sheet order (SALE1, SALE2, PT1, PT2), matched or chosen on the preview. */
    /**
     * Wave 2: a retail or fee row as one paid sale order (channel pos), dated on the sheet's sale date. The price
     * is the sheet's DOANH SỐ (VAT included), so the line's pre-tax unit price is worked back from it. The
     * receipt stays out of today's cash session (the money was counted that day). Nothing else happens: no
     * package, no transfer / upgrade / freeze — those are done on the member.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public GroupResult createSale(Long branchId, Draft d, Map<String, String> sellerChoice,
                                  vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction action) {
        Long tenantId = vn.vfl.crm.config.TenantContext.getCurrentTenantId();
        Long userId = vn.vfl.crm.config.TenantContext.getCurrentUserId();
        boolean fee = "fee".equals(d.kind);
        ImportRow r = d.row;
        var tenant = em.getReference(vn.vfl.crm.entity.tenant.Tenant.class, tenantId);
        var actor = em.getReference(vn.vfl.crm.entity.platform.User.class, userId);
        /* 15/12/2026: a fee row may carry its package change. An upgrade with old + new package chosen sells the
           new package at the row's price (the money paid for the upgrade) instead of the fee product. */
        String oldPackage = chosenPackage(d, action);
        var target = "upgrade".equals(d.change) && oldPackage != null && action != null
                && !ContractImportPreviewService.blank(action.targetVersionId())
                ? targetVersion(action.targetVersionId()) : null;
        var pv = target != null ? target
                : em.find(vn.vfl.crm.entity.product.ProductVersion.class, Long.valueOf(d.product.versionId()));
        OffsetDateTime at = midday(r.soldOn());

        StringBuilder note = new StringBuilder();
        if (d.customer == null && !ContractImportPreviewService.blank(r.fullName())
                && !Set.of("DAILY", "X").contains(ContractImportPreviewService.norm(r.fullName()))) {
            // Same format as the counter sale, so the receipt shows the walk-in's name (BienNhanService).
            note.append("Khách vãng lai: ").append(r.fullName().trim()).append(" · ")
                    .append(ContractImportPreviewService.blank(r.phone()) ? "" : r.phone().trim()).append('\n');
        }
        note.append(NOTE).append(" — dòng ").append(r.rowNo());
        if (!ContractImportPreviewService.blank(r.receiptNo())) note.append(", BN ").append(r.receiptNo().trim());
        if (!ContractImportPreviewService.blank(r.contractNo())) note.append(", HĐ ").append(r.contractNo().trim());
        if (!ContractImportPreviewService.blank(r.note())) note.append(". ").append(r.note().trim());

        Integer maxOrder = orderRepository.findMaxOrderNoSequence(tenantId);
        var order = vn.vfl.crm.entity.sales.Order.builder()
                .tenant(tenant)
                .orderNo(String.format("ORD-%05d", (maxOrder != null ? maxOrder : 0) + 1))
                .branch(em.getReference(vn.vfl.crm.entity.platform.Branch.class, branchId))
                .customer(d.customer == null ? null
                        : em.getReference(vn.vfl.crm.entity.customer.Customer.class, Long.valueOf(d.customer.id())))
                .createdBy(actor)
                .channel("pos")
                .orderKind(fee && target == null ? vn.vfl.crm.service.sales.DonKhongHopDongService.KIND_SERVICE_FEE
                        : vn.vfl.crm.service.sales.DonKhongHopDongService.KIND_SALE)
                .status("confirmed")
                .soldAt(at)
                .notes(note.toString())
                .build();
        order = orderRepository.save(order);

        BigDecimal taxRate = pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate();
        BigDecimal unit = r.revenue().divide(BigDecimal.ONE.add(taxRate), 2, RoundingMode.HALF_UP);
        var money = vn.vfl.crm.service.sales.pricing.ThueVat.dongDon(unit, 1, BigDecimal.ZERO, BigDecimal.ZERO, taxRate);
        var line = vn.vfl.crm.entity.sales.OrderItem.builder()
                .tenant(tenant).order(order).lineNo(1)
                .productVersion(pv)
                .saleType(target != null ? "upgrade" : "new")
                .descriptionSnapshot(pv.getProduct().getName() + " v" + pv.getVersionNo())
                .quantity(1)
                .unitPriceGross(unit)
                .discountRate(BigDecimal.ZERO)
                .discountAmount(BigDecimal.ZERO)
                .taxRate(taxRate)
                .grossAmount(money.gross())
                .taxAmount(money.tax())
                .netAmount(money.net())
                .priceIncludesTax(false)
                .isGift(false)
                .bonusSessions(0).bonusDays(0).bonusMonths(0)
                .build();
        em.persist(line);
        em.flush();

        Integer maxReceipt = paymentRepository.findMaxReceiptNoSequence(tenantId);
        var payment = paymentRepository.save(vn.vfl.crm.entity.sales.Payment.builder()
                .tenant(tenant)
                .receiptNo(String.format("RCP-%05d", (maxReceipt != null ? maxReceipt : 0) + 1))
                .order(order)
                .direction("receipt")
                .method(method(r.paymentMethod()))
                .status("confirmed")
                .amount(money.gross())
                .paidAt(at)
                .confirmedAt(at)
                .receivedBy(actor)
                .confirmedBy(actor)
                .idempotencyKey(ContractImportPreviewService.saleKey(branchId, d))
                .notes(NOTE + " — dòng " + r.rowNo()
                        + (ContractImportPreviewService.blank(r.receiptNo()) ? "" : ", BN " + r.receiptNo().trim()))
                .build());
        paymentRepository.flush();
        allocation.phanBo(payment, order);
        vn.vfl.crm.service.tien.SuKienTien.phat(moneyEvents,
                new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(tenantId, payment.getId(), order.getId()));

        List<String> ids = sellers(List.of(d), sellerChoice);
        if (!ids.isEmpty()) {
            saleSellers.ghi(tenantId, order.getId(), saleSellers.chuanHoa(tenantId, order, ids));
        }
        auditService.log("Order", order.getId(), "IMPORT_FROM_SHEET", null,
                Map.of("row", r.rowNo(), "kind", d.kind, "amount", money.gross().toPlainString()), branchId);

        String msg = order.getOrderNo() + " · " + payment.getReceiptNo() + " · "
                + (target != null ? target.getProduct().getCode() : d.product.code())
                + (d.customer == null ? "" : " · " + d.customer.name());
        if (money.gross().compareTo(r.revenue()) != 0) {
            msg += " (thu " + money.gross().toBigInteger() + "đ: làm tròn VAT)";
        }
        if (d.change != null && d.customer != null) {
            msg += " · " + applyChange(d, action, oldPackage, target != null ? line : null, order.getId(),
                    money.gross(), ContractImportPreviewService.saleKey(branchId, d));
        }
        return new GroupResult(d.groupKey, d.kind, null, List.of(r.rowNo()), "created", null, msg);
    }

    /**
     * The package change of a fee row, in the same transaction as its money (both or neither). Returns what
     * was done; with no package chosen (or "money only" ticked) the row stays a fee and says so.
     */
    private String applyChange(Draft d, vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction a, String oldPackage,
                               vn.vfl.crm.entity.sales.OrderItem upgradeLine, Long orderId, BigDecimal paid,
                               String key) {
        var sug = d.suggestion;
        if (oldPackage == null) return "chỉ ghi doanh thu (chưa chọn gói)";
        Long membershipId = Long.valueOf(oldPackage);
        String note = NOTE + " — dòng " + d.row.rowNo();
        switch (d.change) {
            case "freeze" -> {
                String from = pick(a == null ? null : a.freezeFrom(), sug == null ? null : sug.freezeFrom());
                String to = pick(a == null ? null : a.freezeTo(), sug == null ? null : sug.freezeTo());
                if (from == null || to == null) return "chỉ ghi doanh thu (chưa có ngày bảo lưu)";
                var f = freezes.recordFromImport(membershipId, startOfDay(from), startOfDay(to), orderId, note);
                return "bảo lưu " + from + " → " + to + " (#" + f.getId() + ")";
            }
            case "transfer" -> {
                String rid = a == null ? null : blankToNull(a.recipientCustomerId());
                String rname = a == null ? null : blankToNull(a.recipientName());
                if (rid == null && rname == null) return "chỉ ghi doanh thu (chưa chọn người nhận)";
                if (rid == null) rid = existingCustomer(rname, a.recipientPhone());
                return packageChanges.transfer(membershipId, Long.valueOf(d.customer.id()),
                        rid == null ? null : Long.valueOf(rid),
                        rid != null ? null : new vn.vfl.crm.service.membership.ImportedMembershipChanges.NewRecipient(
                                rname, a.recipientPhone()),
                        midday(d.row.soldOn()), paid, note, key);
            }
            default -> {
                if (upgradeLine == null) return "chỉ ghi doanh thu (chưa chọn gói mới)";
                String until = pick(a == null ? null : a.validUntil(), sug == null ? null : sug.validUntil());
                var fresh = packageChanges.grantUpgrade(membershipId, upgradeLine, startOfDay(d.row.soldOn()),
                        until == null ? null : startOfDay(until).plusDays(1).minusSeconds(1), note, key);
                return "nâng cấp lên " + fresh.getMembershipNo();
            }
        }
    }

    /** A customer with the same phone (last 9 digits) and the same name, to reuse instead of a new profile. */
    private String existingCustomer(String name, String phone) {
        String digits = phone == null ? "" : phone.replaceAll("\\D", "");
        if (digits.length() < 8) return null;
        String tail = digits.substring(Math.max(0, digits.length() - 9));
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("select id, full_name from customers where tenant_id = :t"
                        + " and right(regexp_replace(coalesce(phone, ''), '\\D', '', 'g'), 9) = :p order by id")
                .setParameter("t", vn.vfl.crm.config.TenantContext.getCurrentTenantId()).setParameter("p", tail)
                .getResultList();
        String n = ContractImportPreviewService.norm(name);
        return rows.stream().filter(r -> n.equals(ContractImportPreviewService.norm((String) r[1])))
                .map(r -> String.valueOf(r[0])).findFirst().orElse(null);
    }

    /** The old / affected package: the one chosen on the screen, else the suggestion; none when skipped. */
    static String chosenPackage(Draft d, vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction a) {
        if (a != null && Boolean.TRUE.equals(a.skip())) return null;
        return pick(a == null ? null : a.membershipId(), d.suggestion == null ? null : d.suggestion.membershipId());
    }

    /** The new package of an upgrade: a membership / PT version of this company. */
    private vn.vfl.crm.entity.product.ProductVersion targetVersion(String id) {
        vn.vfl.crm.entity.product.ProductVersion v;
        try {
            v = em.find(vn.vfl.crm.entity.product.ProductVersion.class, Long.valueOf(id.trim()));
        } catch (NumberFormatException e) {
            v = null;
        }
        if (v == null || !java.util.Set.of("membership", "pt_package").contains(v.getProduct().getProductType())) {
            throw new ProblemException(400, "Gói mới của nâng cấp không hợp lệ — chọn lại gói hội viên / PT.");
        }
        return v;
    }

    private static String pick(String chosen, String suggested) {
        return blankToNull(chosen) != null ? chosen.trim() : blankToNull(suggested);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static List<String> sellers(List<Draft> group, Map<String, String> choice) {
        Set<String> ids = new LinkedHashSet<>();
        for (Draft d : group) {
            for (Seller s : d.sellers) {
                String id = s.employeeId() != null ? s.employeeId()
                        : choice == null ? null : choice.get(ContractImportPreviewService.norm(s.name()));
                if (id != null && !id.isBlank()) ids.add(id.trim());
            }
        }
        return ids.stream().limit(2).toList();
    }

    private static CreateOrderRequest.KhachMoi newCustomer(ImportRow r, Long sourceId) {
        CreateOrderRequest.KhachMoi k = new CreateOrderRequest.KhachMoi();
        k.setFullName(r.fullName().trim());
        k.setPhone(r.phone().trim());
        k.setCccd(real(r.idNumber()));
        LocalDate dob = ContractImportPreviewService.date(r.dateOfBirth());
        k.setDateOfBirth(dob);
        k.setAddress(real(r.address()));
        k.setSourceId(String.valueOf(sourceId));
        return k;
    }

    private static String notes(List<Draft> group) {
        List<String> parts = new ArrayList<>();
        parts.add(NOTE);
        group.stream().map(d -> d.row.staffNote()).filter(Objects::nonNull).distinct().findFirst()
                .ifPresent(cs -> parts.add("CS nhập: " + cs));
        group.stream().map(d -> d.row.note()).filter(n -> n != null && !n.isBlank()).distinct()
                .forEach(n -> parts.add(n.trim()));
        return String.join(" · ", parts);
    }

    /**
     * The packages run from the sheet's start date, not from today. Activation under the "from activation time"
     * policy starts them now, so an already-running package is moved back, keeping its length. A package that
     * could not be activated (policy not configured, missing benefits…) fails the group: a sold contract with a
     * package that never runs is exactly what the import must not leave behind.
     */
    private void startOnSheetDate(Long contractId, OffsetDateTime start) {
        @SuppressWarnings("unchecked")
        List<Object[]> stuck = em.createNativeQuery("""
                        select m.membership_no, coalesce(m.activation_block_detail, m.activation_block_code, '')
                          from memberships m join order_items i on i.id = m.order_item_id
                          join contracts c on c.order_id = i.order_id
                         where c.id = :c and m.status = 'pending'""")
                .setParameter("c", contractId).getResultList();
        if (!stuck.isEmpty()) {
            throw new ProblemException(409, "Gói chưa kích hoạt được: " + stuck.stream()
                    .map(x -> x[0] + " " + x[1]).reduce((a, b) -> a + "; " + b).orElse("")
                    + " — kiểm cấu hình chính sách kích hoạt / quyền lợi gói rồi nhập lại.");
        }
        if (start == null) return;
        em.createNativeQuery("""
                        update memberships m set valid_until = m.valid_until - (m.valid_from - :s),
                               valid_from = :s
                          from order_items i, contracts c
                         where i.id = m.order_item_id and c.order_id = i.order_id and c.id = :c
                           and m.status = 'active' and m.valid_from > :s""")
                .setParameter("c", contractId).setParameter("s", start).executeUpdate();
    }

    /** Sheet end date vs the package's end date (Vietnam day); a difference is reported, not corrected. */
    private List<String> endDateNotes(Long contractId, List<Draft> lines) {
        @SuppressWarnings("unchecked")
        List<Object[]> ends = em.createNativeQuery("""
                        select p.code, to_char(m.valid_until at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD')
                          from memberships m join order_items i on i.id = m.order_item_id
                          join contracts c on c.order_id = i.order_id
                          join product_versions v on v.id = i.product_version_id join products p on p.id = v.product_id
                         where c.id = :c order by i.id""")
                .setParameter("c", contractId).getResultList();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(ends.size(), lines.size()); i++) {
            String sheet = ContractImportPreviewService.iso(lines.get(i).row.endOn());
            String sys = (String) ends.get(i)[1];
            if (sheet != null && sys != null && !sheet.equals(sys)) {
                out.add("Gói " + ends.get(i)[0] + " hết hạn " + vn(sys) + " (sheet ghi " + vn(sheet) + ").");
            }
        }
        return out;
    }

    /** Lead source for a new customer: same code or name as the sheet's NGUỒN KHÁCH, else the first active one. */
    private Long sourceId(String sheetSource) {
        @SuppressWarnings("unchecked")
        List<Object[]> all = em.createNativeQuery("select id, code, name from lead_sources "
                        + "where tenant_id = :t and is_active order by id")
                .setParameter("t", vn.vfl.crm.config.TenantContext.getCurrentTenantId()).getResultList();
        if (all.isEmpty()) return null;
        String n = ContractImportPreviewService.norm(sheetSource).replace(" ", "");
        for (Object[] x : all) {
            String code = ContractImportPreviewService.norm((String) x[1]).replace(" ", "").replace("_", "");
            String name = ContractImportPreviewService.norm((String) x[2]).replace(" ", "");
            if (!n.isEmpty() && (n.equals(code) || n.equals(name) || name.startsWith(n) || n.startsWith(name))) {
                return ((Number) x[0]).longValue();
            }
        }
        return ((Number) all.get(0)[0]).longValue();
    }

    /** Total of the contract after VAT, whole đồng. */
    private long contractTotal(Long contractId) {
        Object v = em.createNativeQuery("""
                        select coalesce(sum(i.gross_amount), 0)
                          from contracts c join order_items i on i.order_id = c.order_id
                         where c.id = :c
                        """).setParameter("c", contractId).getSingleResult();
        return new BigDecimal(v.toString()).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static List<Integer> rowNos(List<Draft> group) {
        return group.stream().map(d -> d.row.rowNo()).sorted().toList();
    }

    /** DB payment method; "TM + CK" (cash and transfer) is recorded as a transfer. */
    static String method(String sheet) {
        String m = ContractImportPreviewService.norm(sheet);
        if (m.contains("QUET THE") || m.equals("THE") || m.contains("POS")) return "card";
        if (m.equals("TIEN MAT") || m.equals("TM")) return "cash";
        return "bank_transfer";
    }

    private static OffsetDateTime startOfDay(String iso) {
        LocalDate d = ContractImportPreviewService.date(iso);
        return d == null ? null : d.atStartOfDay(VN).toOffsetDateTime();
    }

    private static OffsetDateTime midday(String iso) {
        LocalDate d = ContractImportPreviewService.date(iso);
        return (d == null ? LocalDate.now(VN) : d).atTime(LocalTime.NOON).atZone(VN).toOffsetDateTime();
    }

    private static Integer positive(Integer v) {
        return v == null || v <= 0 ? null : v;
    }

    private static String real(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() || t.equalsIgnoreCase("x") ? null : t;
    }

    private static String vn(String iso) {
        return iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
    }
}
