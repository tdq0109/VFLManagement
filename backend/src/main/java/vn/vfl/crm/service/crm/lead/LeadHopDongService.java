package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.catalog.sanpham.SanPhamFlow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vn.vfl.crm.service.crm.lead.LeadFlow.dangMo;
import static vn.vfl.crm.service.crm.lead.LeadFlow.now;
import static vn.vfl.crm.service.crm.lead.LeadFlow.str;
import static vn.vfl.crm.service.crm.lead.LeadFlow.trimToNull;

/**
 * Lập hợp đồng và thu tiền NGAY TRONG luồng lead (bước "Chốt đăng ký").
 *
 * Vì sao không dùng màn Hợp đồng: màn đó chọn người mua từ danh sách HỘI VIÊN,
 * mà khách của một lead new_sale chưa phải hội viên — hội viên chỉ được tạo SAU
 * khi chốt (đổ MBS). Nên chỗ duy nhất lập được hợp đồng cho khách chưa là hội
 * viên là chính màn Lead.
 *
 * Ghi vào đúng các bảng mà {@link LeadQueryService#hopDongChoChot(String)} và
 * {@link LeadCommandService#chotDangKy} đang đọc, không thêm bảng/cột mới:
 * <ul>
 *   <li>{@code orders} — xương sống của hợp đồng, gắn luôn customer + lead;</li>
 *   <li>{@code order_items} — mỗi dòng chụp lại giá niêm yết, giá bán, VAT;</li>
 *   <li>{@code contracts} — số hợp đồng HD-xxxxx, để mã hiện trên màn là số hợp
 *       đồng chứ không phải số đơn hàng;</li>
 *   <li>{@code payments} — phiếu thu; {@code chotDangKy} đòi ít nhất một phiếu
 *       {@code inbound}/{@code confirmed} thì lead mới chuyển won.</li>
 * </ul>
 *
 * GIÁ Ở ĐÂY LUÔN CHƯA VAT (giống toàn hệ thống). VAT chỉ cộng vào lúc hiển thị
 * và lưu riêng ở {@code order_items.tax_amount}.
 */
@Service
public class LeadHopDongService {

    private static final String READ = LeadQueryService.READ;
    private static final String WRITE = LeadCommandService.WRITE;

    /** Kênh bán: lead chốt tại CLB. */
    private static final String KENH = "in_store";

    /** FE dùng tên tiếng Việt, DB dùng ck_payments_method. */
    private static final Map<String, String> PHUONG_THUC = Map.of(
            "tien-mat", "cash",
            "chuyen-khoan", "bank_transfer",
            "the", "card");

    private static final Pattern SO_CUOI = Pattern.compile("(\\d+)$");

    private static final String SO_DON_HANG = "select o.orderNo from Order o where o.tenant.id = :t";
    private static final String SO_HOP_DONG = "select k.contractNo from Contract k where k.tenant.id = :t";
    private static final String SO_PHIEU_THU = "select p.receiptNo from Payment p where p.tenant.id = :t";

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadEventLog events;

    public LeadHopDongService(LeadActorResolver actors, LeadQueryService query, LeadEventLog events) {
        this.actors = actors;
        this.query = query;
        this.events = events;
    }

    /** Hợp đồng vừa ghi + lead đã cập nhật, để màn vừa chọn được hợp đồng mới vừa
        vẽ lại dòng thời gian mà không phải gọi thêm lượt nào. */
    public record KetQua(LeadViews.HopDongRutGon hopDong, LeadViews.LeadChiTiet lead) {}

    /* ════════════════════════ Sản phẩm bán được ════════════════════════ */

    /**
     * Danh mục để chọn khi lập hợp đồng: sản phẩm đang bán + bản giá đang hiệu lực.
     *
     * Cố ý là endpoint của nhóm Lead chứ không dùng lại {@code /san-pham}: màn Lead
     * phải chốt được kể cả khi nhóm Sản phẩm còn chạy dữ liệu mẫu (xem
     * {@code CRM-VFL/src/lib/manHinh.ts}).
     */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<LeadViews.SanPhamBan> sanPhamBanDuoc() {
        Long tenantId = TenantContext.getCurrentTenantId();
        OffsetDateTime luc = now();
        List<Object[]> rows = em.createQuery(
                        "select p, v from Product p, ProductVersion v "
                                + "where v.product.id = p.id and p.tenant.id = :t and p.isActive = true "
                                + "and v.validFrom <= :luc and (v.validTo is null or v.validTo > :luc) "
                                + "order by p.name, v.versionNo", Object[].class)
                .setParameter("t", tenantId)
                .setParameter("luc", luc)
                .getResultList();

        /* Cùng một sản phẩm có thể có nhiều bản còn hiệu lực (đổi giá trong ngày);
           bản version_no lớn nhất là bản đang bán. LinkedHashMap giữ thứ tự tên. */
        Map<Long, Object[]> moiNhat = new LinkedHashMap<>();
        for (Object[] r : rows) {
            Product p = (Product) r[0];
            Object[] cu = moiNhat.get(p.getId());
            if (cu == null || ((ProductVersion) cu[1]).getVersionNo() <= ((ProductVersion) r[1]).getVersionNo()) {
                moiNhat.put(p.getId(), r);
            }
        }

        List<LeadViews.SanPhamBan> out = new ArrayList<>(moiNhat.size());
        for (Object[] r : moiNhat.values()) {
            Product p = (Product) r[0];
            ProductVersion v = (ProductVersion) r[1];
            out.add(new LeadViews.SanPhamBan(
                    str(p.getId()),
                    str(v.getId()),
                    p.getCode(),
                    p.getName(),
                    SanPhamFlow.loaiCuaProductType(p.getProductType()),
                    vnd(v.getListPriceGross()),
                    v.getFloorPriceGross() == null ? null : vnd(v.getFloorPriceGross()),
                    v.getTaxRate() == null ? 0d : v.getTaxRate().doubleValue(),
                    v.getDurationMonths() == null ? 0 : v.getDurationMonths(),
                    v.getDurationDays() == null ? 0 : v.getDurationDays()));
        }
        return out;
    }

    /* ════════════════════════ Lập hợp đồng ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public KetQua lapHopDong(String leadId, LeadCommands.LapHopDong in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, leadId);
        if (!dangMo(lead.getStage())) {
            throw ProblemException.conflict("Lead đã đóng, không lập hợp đồng được nữa.");
        }

        List<LeadCommands.DongHopDong> dong = in == null || in.dong() == null ? List.of() : in.dong();
        if (dong.isEmpty()) {
            throw ProblemException.field(400, "Hợp đồng chưa có sản phẩm.", "dong", "Chọn ít nhất một sản phẩm.");
        }
        Branch branch = clbChot(actor, lead, in == null ? null : in.locationId());
        boolean duyetPhaSan = in != null && Boolean.TRUE.equals(in.duyetPhaSan());
        boolean laGiamDoc = TenantContext.hasRole("ADMIN") || TenantContext.hasRole("DIRECTOR");
        /* Khách đã là hội viên thì đây là hợp đồng gia hạn, không phải bán mới. */
        boolean giaHan = laHoiVien(actor.tenantId(), lead);

        Order order = Order.builder()
                .tenant(actor.tenant())
                .orderNo(soMoi(SO_DON_HANG, actor.tenantId(), "ORD-%05d"))
                .branch(branch)
                .customer(lead.getCustomer())
                /* Gắn lead ngay: hợp đồng này lập RA TỪ lead, không phải đơn rời. */
                .lead(lead)
                .channel(KENH)
                .status("confirmed")
                .currency("VND")
                .soldAt(now())
                .createdBy(actor.user())
                .notes(trimToNull(in == null ? null : in.ghiChu()))
                .build();
        em.persist(order);

        ProblemException.Errors errors = new ProblemException.Errors();
        long tong = 0;
        int lineNo = 0;
        for (LeadCommands.DongHopDong d : dong) {
            lineNo++;
            String oDong = "dong[" + (lineNo - 1) + "]";
            ProductVersion v = phienBanDangBan(actor.tenantId(), d.sanPhamId());
            if (v == null) {
                errors.add(oDong, "Sản phẩm không còn bán.");
                continue;
            }
            int soLuong = d.soLuong() == null ? 1 : d.soLuong();
            if (soLuong < 1) {
                errors.add(oDong, "Số lượng phải từ 1.");
                continue;
            }
            long niemYet = vnd(v.getListPriceGross());
            long donGia = d.donGia() == null ? niemYet : d.donGia();
            if (donGia <= 0) {
                errors.add(oDong, "Đơn giá phải lớn hơn 0.");
                continue;
            }
            Long san = v.getFloorPriceGross() == null ? null : vnd(v.getFloorPriceGross());
            String lyDoGiam = null;
            if (san != null && donGia < san) {
                /* Cùng luật với lượt tiêu voucher: phá sàn phải có người chịu trách nhiệm. */
                if (!duyetPhaSan) {
                    errors.add(oDong, "Giá này dưới giá sàn " + san + ", cần Giám đốc duyệt.");
                    continue;
                }
                if (!laGiamDoc) {
                    throw new ProblemException(403, "Chỉ Giám đốc trở lên duyệt được mức bán dưới giá sàn.");
                }
                lyDoGiam = "Bán dưới giá sàn (" + san + "), duyệt bởi " + actor.displayName() + ".";
            }

            /* Bán trên giá niêm yết thì chính đơn giá là giá gốc của dòng — để
               discount_amount âm là cách nhanh nhất làm hỏng mọi báo cáo doanh thu. */
            long goc = Math.max(niemYet, donGia);
            BigDecimal donGiaGoc = BigDecimal.valueOf(goc).setScale(2, RoundingMode.UNNECESSARY);
            BigDecimal giamTien = BigDecimal.valueOf((goc - donGia) * (long) soLuong).setScale(2, RoundingMode.UNNECESSARY);
            BigDecimal giamTyLe = goc == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(goc - donGia).divide(BigDecimal.valueOf(goc), 6, RoundingMode.HALF_UP);
            BigDecimal thanhTien = BigDecimal.valueOf(donGia * (long) soLuong).setScale(2, RoundingMode.UNNECESSARY);
            BigDecimal thueSuat = v.getTaxRate() == null ? BigDecimal.ZERO : v.getTaxRate();
            BigDecimal thue = thanhTien.multiply(thueSuat).setScale(2, RoundingMode.HALF_UP);

            em.persist(OrderItem.builder()
                    .tenant(actor.tenant())
                    .order(order)
                    .lineNo(lineNo)
                    .productVersion(v)
                    .saleType(giaHan ? "renew" : "new")
                    .descriptionSnapshot(catNgan(v.getProduct().getName(), 255))
                    .quantity(soLuong)
                    .unitPriceGross(donGiaGoc)
                    .discountRate(giamTyLe)
                    .discountAmount(giamTien)
                    .discountReason(lyDoGiam)
                    .taxRate(thueSuat)
                    .grossAmount(thanhTien)
                    .taxAmount(thue)
                    .netAmount(thanhTien.add(thue))
                    .isGift(false)
                    .bonusSessions(0).bonusDays(0).bonusMonths(0)
                    .build());
            tong += donGia * (long) soLuong;
        }
        errors.throwIfAny("Hợp đồng chưa hợp lệ.");

        Contract contract = Contract.builder()
                .tenant(actor.tenant())
                .contractNo(soMoi(SO_HOP_DONG, actor.tenantId(), "HD-%05d"))
                .order(order)
                .contractType(giaHan ? "renewal" : "new")
                .status("active")
                .signedAt(now())
                .signedByCustomer(lead.getCustomer())
                .signedByEmployee(actor.employee())
                .build();
        em.persist(contract);

        events.write(actor, lead, "hop-dong", "lead.sk.lapHopDong",
                Map.<String, Object>of("ma", contract.getContractNo(), "tien", tienChu(tong),
                        "clb", branch.getName()), null);

        LeadCommands.ThuTien thu = in == null ? null : in.thuTien();
        if (thu != null && thu.soTien() != null && thu.soTien() > 0) {
            ghiPhieuThu(actor, lead, order, thu, tong);
        }
        lead.setUpdatedAt(now());
        return xong(actor, lead, order.getId());
    }

    /* ════════════════════════ Thu tiền bổ sung ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public KetQua thuTien(String leadId, String hopDongId, LeadCommands.ThuTien in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, leadId);
        Order order = em.createQuery("select o from Order o join fetch o.branch left join fetch o.customer "
                        + "where o.id = :id and o.tenant.id = :t", Order.class)
                .setParameter("id", LeadFlow.parseId(hopDongId, "hợp đồng"))
                .setParameter("t", actor.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (order == null || order.getCustomer() == null
                || !order.getCustomer().getId().equals(lead.getCustomer().getId())) {
            throw ProblemException.notFound("Không tìm thấy hợp đồng của khách này.");
        }
        if ("cancelled".equals(order.getStatus())) {
            throw ProblemException.conflict("Hợp đồng đã huỷ, không thu tiền được.");
        }
        if (in == null || in.soTien() == null || in.soTien() <= 0) {
            throw ProblemException.field(400, "Số tiền chưa hợp lệ.", "soTien", "Nhập số tiền lớn hơn 0.");
        }
        ghiPhieuThu(actor, lead, order, in, tongHopDong(order.getId()));
        lead.setUpdatedAt(now());
        return xong(actor, lead, order.getId());
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private void ghiPhieuThu(LeadActorResolver.Actor actor, Lead lead, Order order,
                             LeadCommands.ThuTien in, long tongHopDong) {
        String phuongThuc = PHUONG_THUC.get(trimToNull(in.phuongThuc()));
        if (phuongThuc == null) {
            throw ProblemException.field(400, "Chưa chọn hình thức thanh toán.",
                    "phuongThuc", "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        long daThu = daThu(order.getId());
        long con = Math.max(0, tongHopDong - daThu);
        if (in.soTien() > con) {
            /* Thu thừa chưa có bút toán hoàn, nên chặn ngay tại cửa. */
            throw ProblemException.field(400, "Thu vượt quá số còn phải thu.",
                    "soTien", "Còn phải thu " + con + ".");
        }
        OffsetDateTime luc = now();
        Payment p = Payment.builder()
                .tenant(actor.tenant())
                .receiptNo(soMoi(SO_PHIEU_THU, actor.tenantId(), "PT-%05d"))
                .order(order)
                .direction("inbound")
                .method(phuongThuc)
                .status("confirmed")
                .amount(BigDecimal.valueOf(in.soTien()).setScale(2, RoundingMode.UNNECESSARY))
                .posFee(BigDecimal.ZERO)
                .paidAt(luc)
                .confirmedAt(luc)
                .receivedBy(actor.user())
                .confirmedBy(actor.user())
                .idempotencyKey(UUID.randomUUID().toString())
                .notes(trimToNull(in.ghiChu()))
                .build();
        em.persist(p);
        events.write(actor, lead, "hop-dong", "lead.sk.thuTien",
                Map.<String, Object>of("phieu", p.getReceiptNo(), "tien", tienChu(in.soTien())), null);
    }

    /** Tổng hợp đồng = tổng thành tiền các dòng (đã trừ giảm giá, CHƯA VAT) —
        đúng công thức {@code LeadQueryService.hopDongViews} đang dùng. */
    private long tongHopDong(Long orderId) {
        /* Không dùng coalesce() trong HQL: kiểu trả về của literal 0 do Hibernate
           tự suy, đọc ra Integer là ClassCastException lúc chạy. Để null về Java. */
        BigDecimal v = em.createQuery("select sum(i.grossAmount) from OrderItem i where i.order.id = :o",
                        BigDecimal.class)
                .setParameter("o", orderId)
                .getSingleResult();
        return vnd(v);
    }

    private long daThu(Long orderId) {
        BigDecimal v = em.createQuery("select sum(case when p.direction = 'inbound' "
                        + "then p.amount else -p.amount end) from Payment p "
                        + "where p.order.id = :o and p.status = 'confirmed'", BigDecimal.class)
                .setParameter("o", orderId)
                .getSingleResult();
        return vnd(v);
    }

    private ProductVersion phienBanDangBan(Long tenantId, String sanPhamId) {
        Long pid = LeadFlow.parseIdOrNull(sanPhamId);
        if (pid == null) return null;
        return em.createQuery("select v from ProductVersion v join fetch v.product p "
                        + "where p.id = :p and p.tenant.id = :t and p.isActive = true "
                        + "and v.validFrom <= :luc and (v.validTo is null or v.validTo > :luc) "
                        + "order by v.versionNo desc", ProductVersion.class)
                .setParameter("p", pid)
                .setParameter("t", tenantId)
                .setParameter("luc", now())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    private boolean laHoiVien(Long tenantId, Lead lead) {
        return em.createQuery("select count(m) from Member m where m.tenant.id = :t and m.customer.id = :c",
                        Long.class)
                .setParameter("t", tenantId)
                .setParameter("c", lead.getCustomer().getId())
                .getSingleResult() > 0;
    }

    /**
     * Số chứng từ kế tiếp của tenant (ORD-00001, HD-00001, PT-00001).
     *
     * Đếm theo số lớn nhất đang có thay vì sequence DB vì ba bảng này đều là
     * unique theo (tenant_id, số) — mỗi tenant một dãy riêng. Hai người lập cùng
     * một phần nghìn giây thì unique index chặn và lượt sau nhận 409; chấp nhận
     * được ở quy mô CLB, muốn chắc hơn thì làm sequence riêng cho từng tenant.
     */
    private String soMoi(String jpql, Long tenantId, String mau) {
        List<String> cu = em.createQuery(jpql, String.class)
                .setParameter("t", tenantId)
                .getResultList();
        long max = 0;
        for (String s : cu) {
            Matcher m = SO_CUOI.matcher(s == null ? "" : s);
            if (m.find()) {
                try {
                    max = Math.max(max, Long.parseLong(m.group(1)));
                } catch (NumberFormatException ignored) {
                    // bỏ qua số không theo mẫu
                }
            }
        }
        return String.format(mau, max + 1);
    }

    /**
     * CLB của hợp đồng — cũng là CLB lead sẽ thuộc về sau khi chốt.
     * Thứ tự giống {@code LeadCommandService.clbThaoTac}: người dùng chọn → CLB của
     * lead → CLB của lượt gần nhất → CLB duy nhất người dùng phụ trách.
     */
    private Branch clbChot(LeadActorResolver.Actor actor, Lead lead, String locationId) {
        if (trimToNull(locationId) != null) {
            Long bid = LeadFlow.parseIdOrNull(locationId);
            Branch b = bid == null ? null : em.find(Branch.class, bid);
            if (b == null || !b.getTenant().getId().equals(actor.tenantId()) || !actor.canSee(b.getId())) {
                throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "Chọn CLB.");
            }
            return b;
        }
        if (lead.getBranch() != null) return lead.getBranch();
        Long ganNhat = query.clbGanNhat(lead.getId());
        if (ganNhat != null) return em.find(Branch.class, ganNhat);
        if (!actor.allLocations() && actor.branchIds().size() == 1) {
            return em.find(Branch.class, actor.branchIds().iterator().next());
        }
        throw ProblemException.field(400, "Chọn CLB ký hợp đồng.", "locationId", "Chọn CLB.");
    }

    private Lead khoaLead(LeadActorResolver.Actor actor, String id) {
        Lead lead = query.loadLead(actor, id);
        em.lock(lead, LockModeType.PESSIMISTIC_WRITE);
        return lead;
    }

    /** Đọc lại từ DB sau khi ghi (giống {@code LeadCommandService.xong}). */
    private KetQua xong(LeadActorResolver.Actor actor, Lead lead, Long orderId) {
        Long leadId = lead.getId();
        em.flush();
        em.clear();
        Order order = em.find(Order.class, orderId);
        LeadViews.HopDongRutGon view = query.hopDongViews(List.of(order), Map.of()).get(orderId);
        return new KetQua(view, query.chiTiet(actor, leadId));
    }

    /** Tiền để ghép vào câu trên dòng thời gian. Định dạng ở đây chứ không ở màn:
        moTaThamSo chỉ là thay chuỗi, gửi số trần lên thì hiện "8000000". */
    private static String tienChu(long v) {
        return String.format("%,d", v).replace(',', '.') + " ₫";
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static String catNgan(String s, int max) {
        return s == null ? "" : (s.length() <= max ? s : s.substring(0, max));
    }
}
