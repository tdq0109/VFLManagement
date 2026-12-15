package vn.vfl.crm.service.catalog.sanpham;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sanpham.SanPhamCommands;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.product.PlanBenefit;
import vn.vfl.crm.entity.product.PlanBranchAccess;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.product.Promotion;
import vn.vfl.crm.entity.product.PromotionProduct;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import static vn.vfl.crm.service.catalog.sanpham.SanPhamFlow.*;

/**
 * Các lệnh ghi của màn Sản phẩm.
 *
 * ĐỔI GIÁ LÀ SINH VERSION MỚI. {@code order_items.product_version_id} trỏ thẳng
 * vào một version, nên sửa giá tại chỗ sẽ làm hợp đồng đã ký đọc ra giá mới và
 * báo cáo doanh thu lịch sử sai theo. Vì vậy khi bất kỳ trường THUỘC VỀ GIÁ đổi
 * (giá niêm yết, thuế, kỳ hạn, số buổi, số người, giới hạn mua), version đang
 * hiệu lực được đóng lại (valid_to = now) và một version_no mới ra đời, chép
 * sang mọi thiết lập còn lại.
 *
 * Hệ thống chỉ bán MỘT mức giá niêm yết (từ 26/09/2026): không còn giá sàn hay
 * trần ưu đãi — version mới để trống hai cột floor_price_gross /
 * max_discount_rate, và không còn lệnh đặt ngưỡng bán thấp nhất.
 *
 * Tên, mô tả, phân loại và phạm vi CLB không thuộc về giá nên sửa tại chỗ.
 */
@Service
public class SanPhamCommandService {

    static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_MANAGE')";

    private static final String MSG_KHONG_HOP_LE = "Dữ liệu chưa hợp lệ.";
    private static final String ACTIVATION_AMOUNT = "amount";
    private static final String ACTIVATION_PERCENT = "percent";
    private static final int MAX_BULK_PRODUCTS = 500;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final SanPhamQueryService queries;

    public SanPhamCommandService(SanPhamQueryService queries) {
        this.queries = queries;
    }

    /* ════════════════════════ Sản phẩm ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.SanPham create(SanPhamCommands.SanPhamInput in) {
        Tenant tenant = tenant();
        Kiem k = kiem(in, null);

        Product p = Product.builder()
                .tenant(tenant)
                .code(maMoi(tenant.getId()))
                .name(k.ten)
                .description(k.moTa)
                .productType(productTypeCuaLoai(k.loai))
                .revenueCategory(revenueCategoryCuaLoai(k.loai))
                .trainingMode(k.trainingMode)
                .ptGroup(k.ptGroup)
                .isActive(true)
                .requiresContract(k.canHopDong)
                .serviceFeeKind(k.phiDung)
                .build();
        em.persist(p);

        ProductVersion v = ProductVersion.builder()
                .tenant(tenant)
                .product(p)
                .versionNo(1)
                .validFrom(now())
                .listPriceGross(BigDecimal.valueOf(k.giaNiemYet))
                .taxRate(k.thueSuat)
                .durationMonths(k.soThang)
                .durationDays(k.thoiHanNgay)
                .maxParticipants(k.soNguoi)
                .quotaPolicy(chinhSachQuota(k))
                .purchaseLimitPerCustomer(k.gioiHanMoiNguoi)
                .activationPaymentRatio(k.tiLeKichHoat != null ? k.tiLeKichHoat : BigDecimal.ONE)
                .activationMinAmount(activationAmountFor(k, null))
                .cancelCutoffMinutes(0)
                .deductLateCancel(false)
                .deductNoShow(false)
                .status("active")
                .build();
        ganCauHinhVe(v, k);
        em.persist(v);

        ganClb(tenant, v, k.branches);
        ganQuyenLoi(tenant, v, k);
        em.flush();
        return queries.chiTiet(p.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.SanPham update(String id, SanPhamCommands.SanPhamInput in) {
        Tenant tenant = tenant();
        Product p = san(tenant.getId(), parseId(id, "sản phẩm"));
        ProductVersion v = versionHieuLuc(tenant.getId(), p.getId());
        Kiem k = kiem(in, p);

        p.setName(k.ten);
        p.setDescription(k.moTa);
        p.setProductType(productTypeCuaLoai(k.loai));
        p.setRevenueCategory(revenueCategoryCuaLoai(k.loai));
        p.setTrainingMode(k.trainingMode);
        p.setPtGroup(k.ptGroup);
        p.setRequiresContract(k.canHopDong);
        p.setServiceFeeKind(k.phiDung);

        if (doiGia(v, k)) {
            /* PRD-02: giá mới áp dụng ngay, hoặc lên lịch thành phiên bản Nháp từ 00:00 ngày
               đã chọn (giờ VN). Một sản phẩm chỉ có một bản Nháp: đổi giá lần nữa thay bản cũ. */
            xoaBanNhap(tenant.getId(), p.getId(), v);
            OffsetDateTime tu = k.hieuLucTu == null ? now()
                    : k.hieuLucTu.atStartOfDay(VN).toOffsetDateTime();
            boolean nhap = tu.isAfter(now());
            ProductVersion moi = ProductVersion.builder()
                    .tenant(tenant)
                    .product(p)
                    .versionNo(versionKeTiep(tenant.getId(), p.getId()))
                    .validFrom(tu)
                    .status(nhap ? "draft" : "active")
                    .listPriceGross(BigDecimal.valueOf(k.giaNiemYet))
                    .taxRate(k.thueSuat)
                    .durationMonths(k.soThang)
                    .durationDays(k.thoiHanNgay)
                    .maxParticipants(k.soNguoi)
                    .quotaPolicy(chinhSachQuota(k))
                    .purchaseLimitPerCustomer(k.gioiHanMoiNguoi)
                    /* Chép nguyên phần thiết lập không nằm trên màn Sản phẩm. */
                    .activationPaymentRatio(k.tiLeKichHoat != null ? k.tiLeKichHoat : v.getActivationPaymentRatio())
                    .activationMinAmount(activationAmountFor(k, v))
                    .maxFreezeCount(v.getMaxFreezeCount())
                    .maxFreezeDays(v.getMaxFreezeDays())
                    .cancelCutoffMinutes(v.getCancelCutoffMinutes())
                    .deductLateCancel(v.getDeductLateCancel())
                    .deductNoShow(v.getDeductNoShow())
                    .terms(v.getTerms())
                    .sessionMinutes(v.getSessionMinutes())
                    .eligibilityNote(v.getEligibilityNote())
                    .build();
            ganCauHinhVe(moi, k);
            requireAmountFitsPrice(moi.getActivationMinAmount(), moi);
            em.persist(moi);
            v.setValidTo(moi.getValidFrom());
            if (!nhap) v.setStatus("expired");

            ganClb(tenant, moi, k.branches);
            ganQuyenLoi(tenant, moi, k);
        } else {
            /* Phiên bản đang bán thiếu chính sách quota (lập trước 02/11) thì bổ sung khi lưu lại. */
            if (v.getQuotaPolicy() == null) v.setQuotaPolicy(chinhSachQuota(k));
            /* 03/11: % thu tối thiểu không thuộc về giá — đổi tại chỗ (gói đã cấp giữ ngưỡng đã chụp). */
            if (k.tiLeKichHoat != null) {
                v.setActivationPaymentRatio(k.tiLeKichHoat);
                for (ProductVersion nhap : banNhap(tenant.getId(), p.getId())) nhap.setActivationPaymentRatio(k.tiLeKichHoat);
            }
            /* S-15: the minimum amount does not belong to the price either; set it in place, drafts included. */
            if (k.activationMode != null) {
                BigDecimal amount = activationAmountFor(k, v);
                List<ProductVersion> versions = new ArrayList<>(List.of(v));
                versions.addAll(banNhap(tenant.getId(), p.getId()));
                for (ProductVersion x : versions) requireAmountFitsPrice(amount, x);
                for (ProductVersion x : versions) x.setActivationMinAmount(amount);
            }
            xoaClb(tenant.getId(), v.getId());
            ganClb(tenant, v, k.branches);
            /* Phạm vi CLB không thuộc về giá: bản Nháp đang chờ cũng nhận phạm vi mới. */
            for (ProductVersion nhap : banNhap(tenant.getId(), p.getId())) {
                xoaClb(tenant.getId(), nhap.getId());
                ganClb(tenant, nhap, k.branches);
            }
        }

        em.flush();
        return queries.chiTiet(p.getId());
    }

    /**
     * PRD-02: bỏ phiên bản Nháp (giá đã lên lịch, chưa tới ngày). Phiên bản đang áp dụng mở lại
     * không thời hạn. Bản đã có hiệu lực hoặc đã có đơn thì không xoá được (BR-36).
     */
    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.SanPham xoaPhienBanNhap(String id, String versionId) {
        Tenant tenant = tenant();
        Product p = san(tenant.getId(), parseId(id, "sản phẩm"));
        Long vid = parseId(versionId, "phiên bản giá");
        boolean laNhap = banNhap(tenant.getId(), p.getId()).stream().anyMatch(x -> x.getId().equals(vid));
        if (!laNhap) {
            throw new ProblemException(409,
                    "Chỉ xoá được phiên bản Nháp (chưa tới ngày hiệu lực).", null, "VERSION_NOT_DRAFT");
        }
        xoaBanNhap(tenant.getId(), p.getId(), versionHieuLuc(tenant.getId(), p.getId()));
        em.flush();
        return queries.chiTiet(p.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.SanPham doiTrangThai(String id, SanPhamCommands.DoiTrangThai in) {
        Tenant tenant = tenant();
        Product p = san(tenant.getId(), parseId(id, "sản phẩm"));
        String tt = trimToNull(in == null ? null : in.trangThai());
        if (!DANG_BAN.equals(tt) && !NGUNG_BAN.equals(tt)) {
            throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai", "Giá trị lạ.");
        }
        p.setIsActive(DANG_BAN.equals(tt));
        em.flush();
        return queries.chiTiet(p.getId());
    }

    /* ════════════════════════ Bổ sung hạn dùng cho gói vướng ════════════════════════ */

    /** Field, không qua constructor: unit test tự dựng service với một tham số. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.AuditService auditService;

    /**
     * Gói vướng {@code DURATION_DEFINED}: phiên bản giá nó mua chưa khai thời hạn (0 tháng, 0 ngày), nên không
     * tính được hạn dùng và không kích hoạt được (phản hồi 29/10: thẻ "Gói chưa kích hoạt được" báo lỗi mà
     * không có chỗ sửa).
     *
     * <p>Sửa TẠI CHỖ phiên bản đó, khác luật thường "đổi thời hạn = phiên bản mới": phiên bản 0/0 là dữ liệu
     * lỗi (ProductReadinessService xếp DURATION_MISSING), chưa gói nào sinh ra từ nó dùng được, nên điền thời
     * hạn không làm đổi điều kiện của ai đã có gói. Tạo phiên bản mới thì gói đã bán vẫn trỏ bản 0/0 và vẫn
     * vướng. Chỉ nhận khi phiên bản đang 0/0 — đã có thời hạn thì đổi ở màn Sản phẩm (sinh phiên bản mới).
     *
     * <p>Không tự kích hoạt: bên gọi bấm "Thử kích hoạt lại" (quyền MEMBERSHIP_ACTIVATION_RETRY riêng) — mọi
     * điều kiện khác vẫn được kiểm lại ở đó.
     */
    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.KetQuaBoSungThoiHan boSungThoiHanChoGoi(SanPhamCommands.BoSungThoiHan in) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long goiId = parseId(in == null ? null : in.goiId(), "gói");
        Integer soThang = in == null ? null : in.soThang();
        if (soThang == null || soThang < 1 || soThang > 120) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE, "soThang", "Nhập hạn dùng từ 1 đến 120 tháng.");
        }
        vn.vfl.crm.entity.membership.Membership goi = em.find(vn.vfl.crm.entity.membership.Membership.class, goiId);
        if (goi == null || goi.getTenant() == null || !tenantId.equals(goi.getTenant().getId())) {
            throw ProblemException.notFound("Không tìm thấy gói.");
        }
        ProductVersion pv = goi.getOrderItem() == null ? null : goi.getOrderItem().getProductVersion();
        if (pv == null) {
            throw new ProblemException(409, "Gói không đọc được phiên bản sản phẩm.", null, "PRODUCT_VERSION_MISSING");
        }
        if (vn.vfl.crm.service.membership.HanDungGoi.laGoiPt(pv)) {
            throw new ProblemException(409, "Gói PT tính hạn dùng theo số buổi (mỗi buổi "
                    + vn.vfl.crm.service.membership.HanDungGoi.NGAY_MOI_BUOI_PT
                    + " ngày), không điền theo tháng. Khai số buổi của gói ở màn Sản phẩm.", null,
                    "PT_DURATION_FROM_SESSIONS");
        }
        int thang = pv.getDurationMonths() == null ? 0 : pv.getDurationMonths();
        int ngay = pv.getDurationDays() == null ? 0 : pv.getDurationDays();
        if (thang + ngay > 0) {
            throw new ProblemException(409, "Phiên bản giá của gói đã có thời hạn (" + thang + " tháng, " + ngay
                    + " ngày). Đổi thời hạn ở màn Sản phẩm — thay đổi đó tạo phiên bản giá mới.", null,
                    "DURATION_ALREADY_DEFINED");
        }
        pv.setDurationMonths(soThang);
        pv.setDurationDays(0);
        em.flush();

        Number soGoiCho = (Number) em.createNativeQuery("""
                        select count(*) from memberships m join order_items oi on oi.id = m.order_item_id
                         where m.tenant_id = :t and oi.product_version_id = :v and m.status = 'pending'""")
                .setParameter("t", tenantId).setParameter("v", pv.getId()).getSingleResult();
        if (auditService != null) {
            auditService.log("ProductVersion", pv.getId(), "DURATION_BACKFILL",
                    java.util.Map.of("durationMonths", thang, "durationDays", ngay),
                    java.util.Map.of("durationMonths", soThang, "durationDays", 0, "tuGoi", goiId));
        }
        return new SanPhamViews.KetQuaBoSungThoiHan(String.valueOf(pv.getId()),
                pv.getProduct() == null ? null : pv.getProduct().getName(), soThang, soGoiCho.intValue());
    }

    /* ════════════════════════ S-15: activation threshold in bulk ════════════════════════ */

    /**
     * Sets the activation threshold (minimum amount or percentage) of many products at once, on the version in
     * force and on scheduled draft versions, without creating a new price version. Packages already sold keep the
     * threshold captured at sale time. Products that cannot take it are skipped with a reason, the rest are saved.
     */
    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.ActivationThresholdResult setActivationThreshold(SanPhamCommands.ActivationThresholdInput in) {
        Tenant tenant = tenant();
        if (in == null) throw ProblemException.badRequest(MSG_KHONG_HOP_LE);
        List<String> ids = in.productIds() == null ? List.of()
                : in.productIds().stream().filter(Objects::nonNull).map(String::trim).distinct().toList();
        ProblemException.Errors errors = new ProblemException.Errors();
        if (ids.isEmpty()) errors.add("productIds", "Chọn ít nhất một sản phẩm.");
        else if (ids.size() > MAX_BULK_PRODUCTS) errors.add("productIds", "Tối đa " + MAX_BULK_PRODUCTS + " sản phẩm một lần.");
        String mode = trimToNull(in.mode());
        BigDecimal amount = null;
        BigDecimal ratio = null;
        if (ACTIVATION_AMOUNT.equals(mode)) {
            if (in.amount() == null) errors.add("amount", "Nhập số tiền tối thiểu phải thu.");
            else if (in.amount() < 0) errors.add("amount", "Không được âm.");
            else amount = BigDecimal.valueOf(in.amount());
        } else if (ACTIVATION_PERCENT.equals(mode)) {
            if (in.percent() == null || in.percent() < 0 || in.percent() > 100) errors.add("percent", "Nhập từ 0 đến 100%.");
            else ratio = BigDecimal.valueOf(in.percent()).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        } else {
            errors.add("mode", "Chọn giá sàn hoặc phần trăm.");
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);

        List<Long> updated = new ArrayList<>();
        List<SanPhamViews.SkippedProduct> skipped = new ArrayList<>();
        for (String id : ids) {
            Product p = productOrNull(tenant.getId(), id);
            if (p == null) {
                skipped.add(new SanPhamViews.SkippedProduct(id, null, "Không tìm thấy sản phẩm."));
                continue;
            }
            if (khongBaoGioCanHopDong(loaiCuaProductType(p.getProductType()))) {
                skipped.add(new SanPhamViews.SkippedProduct(id, p.getName(),
                        "Phí dịch vụ và vé trải nghiệm không sinh gói nên không có ngưỡng kích hoạt."));
                continue;
            }
            List<ProductVersion> versions = new ArrayList<>(
                    versionHieuLucOrEmpty(tenant.getId(), p.getId()).stream().toList());
            if (versions.isEmpty()) {
                skipped.add(new SanPhamViews.SkippedProduct(id, p.getName(), "Sản phẩm chưa có bảng giá."));
                continue;
            }
            versions.addAll(banNhap(tenant.getId(), p.getId()));
            BigDecimal amountToSet = amount;
            ProductVersion tooCheap = amountToSet == null ? null : versions.stream()
                    .filter(x -> x.getListPriceGross() != null && amountToSet.compareTo(x.getListPriceGross()) > 0)
                    .findFirst().orElse(null);
            if (tooCheap != null) {
                skipped.add(new SanPhamViews.SkippedProduct(id, p.getName(),
                        "Giá sàn lớn hơn giá niêm yết (chưa VAT) " + vndText(tooCheap.getListPriceGross()) + "."));
                continue;
            }
            for (ProductVersion x : versions) {
                if (ratio != null) x.setActivationPaymentRatio(ratio);
                x.setActivationMinAmount(amount);
            }
            updated.add(p.getId());
        }
        em.flush();
        /* audit_logs.entity_id is NOT NULL: one row per product, never a single row without an id. */
        if (auditService != null) {
            for (Long productId : updated) {
                auditService.log("Product", productId, "ACTIVATION_THRESHOLD_BULK", null, java.util.Map.of(
                        "mode", mode, "value", amount != null ? amount : in.percent()));
            }
        }
        return new SanPhamViews.ActivationThresholdResult(updated.size(), skipped);
    }

    /** S-15: the minimum amount a version gets from the form; no mode keeps what {@code current} has. */
    private static BigDecimal activationAmountFor(Kiem k, ProductVersion current) {
        if (ACTIVATION_AMOUNT.equals(k.activationMode)) return k.activationMinAmount;
        if (ACTIVATION_PERCENT.equals(k.activationMode)) return null;
        return current == null ? null : current.getActivationMinAmount();
    }

    /** ck_product_versions_activation_min: the minimum amount cannot exceed the version's list price (before VAT). */
    private static void requireAmountFitsPrice(BigDecimal amount, ProductVersion v) {
        if (amount != null && v.getListPriceGross() != null && amount.compareTo(v.getListPriceGross()) > 0) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE, "activationMinAmount",
                    "Giá sàn kích hoạt lớn hơn giá niêm yết (chưa VAT) " + vndText(v.getListPriceGross())
                            + ". Hạ giá sàn hoặc chuyển sang phần trăm.");
        }
    }

    private static String vndText(BigDecimal value) {
        return String.format("%,d", value.setScale(0, RoundingMode.HALF_UP).longValue()).replace(',', '.') + "đ";
    }

    private Product productOrNull(Long tenantId, String id) {
        try {
            return san(tenantId, parseId(id, "sản phẩm"));
        } catch (ProblemException e) {
            return null;
        }
    }

    private java.util.Optional<ProductVersion> versionHieuLucOrEmpty(Long tenantId, Long productId) {
        try {
            return java.util.Optional.of(versionHieuLuc(tenantId, productId));
        } catch (ProblemException e) {
            return java.util.Optional.empty();
        }
    }

    /* ════════════════════════ Khuyến mãi ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.KhuyenMai taoKhuyenMai(SanPhamCommands.KhuyenMaiInput in) {
        Tenant tenant = tenant();
        KiemKm k = kiemKm(tenant.getId(), in, null);

        Promotion km = Promotion.builder()
                .tenant(tenant)
                .code(k.ma)
                .name(k.ten)
                .discountKind(k.kind)
                .discountValue(k.giaTri)
                .giftMonths(k.tangThang)
                .giftSessions(k.tangBuoi)
                .giftDays(k.tangNgay)
                .giftItem(k.quaTang)
                .startsOn(k.tuNgay)
                .endsOn(k.denNgay)
                .isActive(k.kichHoat)
                .build();
        em.persist(km);
        ganSanPham(tenant, km, k.productIds);
        em.flush();
        return motKhuyenMai(km.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.KhuyenMai suaKhuyenMai(String id, SanPhamCommands.KhuyenMaiInput in) {
        Tenant tenant = tenant();
        Promotion km = khuyenMai(tenant.getId(), parseId(id, "khuyến mãi"));
        KiemKm k = kiemKm(tenant.getId(), in, km.getId());

        km.setCode(k.ma);
        km.setName(k.ten);
        km.setDiscountKind(k.kind);
        km.setDiscountValue(k.giaTri);
        km.setGiftMonths(k.tangThang);
        km.setGiftSessions(k.tangBuoi);
        km.setGiftDays(k.tangNgay);
        km.setGiftItem(k.quaTang);
        km.setStartsOn(k.tuNgay);
        km.setEndsOn(k.denNgay);
        km.setIsActive(k.kichHoat);

        em.createQuery("delete from PromotionProduct pp where pp.tenant.id = :t and pp.promotion.id = :k")
                .setParameter("t", tenant.getId())
                .setParameter("k", km.getId())
                .executeUpdate();
        ganSanPham(tenant, km, k.productIds);
        em.flush();
        return motKhuyenMai(km.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public SanPhamViews.KhuyenMai doiKichHoat(String id, SanPhamCommands.DoiKichHoat in) {
        Tenant tenant = tenant();
        Promotion km = khuyenMai(tenant.getId(), parseId(id, "khuyến mãi"));
        km.setIsActive(in != null && Boolean.TRUE.equals(in.kichHoat()));
        em.flush();
        return motKhuyenMai(km.getId());
    }

    private SanPhamViews.KhuyenMai motKhuyenMai(Long id) {
        List<SanPhamViews.KhuyenMai> ra = queries.khuyenMaiViews(id);
        if (ra.isEmpty()) throw ProblemException.notFound("Không tìm thấy khuyến mãi.");
        return ra.get(0);
    }

    /* ════════════════════════ Kiểm tra dữ liệu ════════════════════════ */

    /** Dữ liệu đã kiểm và quy về kiểu của DB. */
    private static final class Kiem {
        String ten;
        String moTa;
        String loai;
        String trainingMode;
        String ptGroup;
        long giaNiemYet;
        BigDecimal thueSuat;
        int soThang;
        int thoiHanNgay;
        Integer soBuoi;
        int soNguoi;
        Integer gioiHanMoiNguoi;
        List<Branch> branches = List.of();
        boolean canHopDong;
        LocalDate hieuLucTu;
        /* Vé trải nghiệm — null với loại khác. */
        String veDichVu;
        String veMode;
        Integer veSoBuoi;
        Integer veSoNgay;
        String veBasis;
        Integer veHanDung;
        String phiDung;
        /* 03/11 — tỉ lệ thu tối thiểu (0..1); null = giữ nguyên / gói mới 100%. */
        BigDecimal tiLeKichHoat;
        /* S-15: "amount" | "percent" | null (keep). */
        String activationMode;
        BigDecimal activationMinAmount;
    }

    private Kiem kiem(SanPhamCommands.SanPhamInput in, Product dangCo) {
        if (in == null) throw ProblemException.badRequest(MSG_KHONG_HOP_LE);
        Kiem k = new Kiem();
        ProblemException.Errors errors = new ProblemException.Errors();

        k.ten = trimToNull(in.ten());
        if (k.ten == null) errors.add("ten", "Nhập tên sản phẩm.");
        else if (k.ten.length() > 150) errors.add("ten", "Tên tối đa 150 ký tự.");

        k.moTa = trimToNull(in.moTa());

        k.loai = trimToNull(in.loai());
        if (k.loai == null && dangCo != null) k.loai = loaiCuaProductType(dangCo.getProductType());
        if (productTypeCuaLoai(k.loai) == null) errors.add("loai", "Chọn loại thẻ.");

        k.giaNiemYet = in.giaNiemYet() == null ? 0L : in.giaNiemYet();
        /* Vé trải nghiệm được tặng 0đ (CRM-08); mọi loại khác phải có giá. */
        if (VE_TRAI_NGHIEM.equals(k.loai)) {
            if (k.giaNiemYet < 0) errors.add("giaNiemYet", "Không được âm.");
        } else if (k.giaNiemYet <= 0) {
            errors.add("giaNiemYet", "Phải lớn hơn 0.");
        }

        k.thueSuat = tyLeVao(in.thueSuat(), "thueSuat", errors, BigDecimal.ZERO);

        /* Hai trục phân loại chỉ có nghĩa với đúng loại thẻ của nó — DB cũng
           chặn bằng ck_products_phan_loai_dung_loai. */
        if (MBS.equals(k.loai)) {
            k.trainingMode = loaiHinhVao(trimToNull(in.loaiHinh()));
            if (in.loaiHinh() != null && k.trainingMode == null) {
                errors.add("loaiHinh", "Loại hình tập không hợp lệ.");
            }
        } else if (trimToNull(in.loaiHinh()) != null) {
            errors.add("loaiHinh", "Chỉ thẻ hội viên mới có loại hình tập.");
        }
        if (PT.equals(k.loai)) {
            k.ptGroup = nhomPtVao(trimToNull(in.nhomPt()));
            if (in.nhomPt() != null && k.ptGroup == null) {
                errors.add("nhomPt", "Nhóm gói PT không hợp lệ.");
            }
        } else if (trimToNull(in.nhomPt()) != null) {
            errors.add("nhomPt", "Chỉ gói PT mới có nhóm gói.");
        }

        k.soThang = khongAm(in.soThang(), "soThang", errors);
        k.thoiHanNgay = khongAm(in.thoiHanNgay(), "thoiHanNgay", errors);
        k.soBuoi = duong(khongAm(in.soBuoi(), "soBuoi", errors));
        k.soNguoi = Math.max(1, khongAm(in.soNguoi(), "soNguoi", errors));
        k.gioiHanMoiNguoi = duong(khongAm(in.gioiHanMoiNguoi(), "gioiHanMoiNguoi", errors));
        if (in.thuToiThieuPhanTram() != null) {
            int pt = in.thuToiThieuPhanTram();
            if (pt < 0 || pt > 100) {
                errors.add("thuToiThieuPhanTram", "Nhập từ 0 đến 100%.");
            } else {
                k.tiLeKichHoat = BigDecimal.valueOf(pt).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            }
        }
        k.activationMode = trimToNull(in.activationMode());
        if (ACTIVATION_AMOUNT.equals(k.activationMode)) {
            Long amount = in.activationMinAmount();
            if (amount == null) errors.add("activationMinAmount", "Nhập số tiền tối thiểu phải thu.");
            else if (amount < 0) errors.add("activationMinAmount", "Không được âm.");
            else if (amount > k.giaNiemYet) errors.add("activationMinAmount", "Không lớn hơn giá niêm yết (chưa VAT).");
            else k.activationMinAmount = BigDecimal.valueOf(amount);
        } else if (ACTIVATION_PERCENT.equals(k.activationMode)) {
            if (in.thuToiThieuPhanTram() == null) errors.add("thuToiThieuPhanTram", "Nhập từ 0 đến 100%.");
        } else if (k.activationMode != null) {
            errors.add("activationMode", "Chọn giá sàn hoặc phần trăm.");
        }

        /* PRD-01 "có cần hợp đồng" — BR-51. */
        if (khongBaoGioCanHopDong(k.loai)) {
            if (Boolean.TRUE.equals(in.canHopDong())) {
                errors.add("canHopDong", "Phí dịch vụ và vé trải nghiệm không dùng hợp đồng.");
            }
            k.canHopDong = false;
        } else if (in.canHopDong() != null) {
            k.canHopDong = in.canHopDong();
        } else if (dangCo != null && dangCo.getRequiresContract() != null
                && k.loai.equals(loaiCuaProductType(dangCo.getProductType()))) {
            k.canHopDong = dangCo.getRequiresContract();
        } else {
            k.canHopDong = canHopDongMacDinh(k.loai);
        }

        k.hieuLucTu = parseNgay(in.hieuLucTu(), "hieuLucTu");
        if (k.hieuLucTu != null) {
            LocalDate homNay = LocalDate.now(VN);
            if (k.hieuLucTu.isBefore(homNay)) errors.add("hieuLucTu", "Không chọn ngày đã qua.");
            if (!k.hieuLucTu.isAfter(homNay)) k.hieuLucTu = null; // hôm nay = áp dụng ngay
        }

        if (PHI_DICH_VU.equals(k.loai) || VE_TRAI_NGHIEM.equals(k.loai)) {
            /* Không sinh gói: kỳ hạn, số buổi, số người của gói không áp dụng. */
            k.soThang = 0;
            k.thoiHanNgay = 0;
            k.soBuoi = null;
            k.soNguoi = 1;
        }
        if (PT.equals(k.loai)) {
            /* Gói PT: hạn dùng tính theo số buổi — mỗi buổi 4 ngày (HanDungGoi). Không nhận tháng/ngày
               nhập tay, để hạn trên phiên bản giá luôn khớp số buổi bán ra. */
            if (k.soBuoi == null) {
                errors.add("soBuoi", "Nhập số buổi của gói PT — hạn dùng tính theo số buổi × "
                        + vn.vfl.crm.service.membership.HanDungGoi.NGAY_MOI_BUOI_PT + " ngày.");
            }
            k.soThang = 0;
            k.thoiHanNgay = vn.vfl.crm.service.membership.HanDungGoi.ngayTheoBuoi(k.soBuoi);
        }
        if (VE_TRAI_NGHIEM.equals(k.loai)) kiemVe(in, k, errors);
        if (PHI_DICH_VU.equals(k.loai) && trimToNull(in.phiDung()) != null) {
            k.phiDung = phiDungVao(trimToNull(in.phiDung()));
            if (k.phiDung == null) {
                errors.add("phiDung", "Chọn: phí tạm khoá, phí chuyển nhượng, phí gia hạn hoặc phí nâng cấp.");
            } else {
                var q = em.createQuery("select p.name from Product p where p.tenant.id = :t "
                                + "and p.serviceFeeKind = :k and p.isActive = true"
                                + (dangCo == null ? "" : " and p.id <> :id"), String.class)
                        .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("k", k.phiDung);
                if (dangCo != null) q.setParameter("id", dangCo.getId());
                List<String> trung = q.getResultList();
                if (!trung.isEmpty()) {
                    errors.add("phiDung", "\"" + trung.get(0) + "\" đang dùng cho loại phí này — ngừng bán sản phẩm đó trước.");
                }
            }
        }

        errors.throwIfAny(MSG_KHONG_HOP_LE);
        k.branches = branches(in.locationIds());
        return k;
    }

    /** Cấu hình vé trải nghiệm (CRM-08, RV-T21/T22). */
    private static void kiemVe(SanPhamCommands.SanPhamInput in, Kiem k, ProblemException.Errors errors) {
        k.veDichVu = trimToNull(in.veDichVu());
        if (k.veDichVu == null || !DICH_VU_VE.contains(k.veDichVu)) {
            errors.add("veDichVu", "Chọn dịch vụ của vé: MBS, PT hoặc lớp.");
        }
        k.veMode = cachTinhVao(trimToNull(in.veCachTinh()));
        if (k.veMode == null) {
            errors.add("veCachTinh", "Chọn cách tính: theo buổi hoặc theo ngày.");
        } else if ("sessions".equals(k.veMode)) {
            k.veSoBuoi = duong(khongAm(in.veSoBuoi(), "veSoBuoi", errors));
            if (k.veSoBuoi == null) errors.add("veSoBuoi", "Nhập số buổi của vé.");
        } else {
            k.veSoNgay = duong(khongAm(in.veSoNgay(), "veSoNgay", errors));
            if (k.veSoNgay == null) errors.add("veSoNgay", "Nhập số ngày của vé.");
            String tu = trimToNull(in.veTinhTu());
            k.veBasis = tu == null ? "issue" : tinhTuVao(tu);
            if (k.veBasis == null) errors.add("veTinhTu", "Chọn tính từ ngày cấp hoặc từ lần dùng đầu.");
        }
        k.veHanDung = duong(khongAm(in.veHanDung(), "veHanDung", errors));
        /* Vé theo buổi và vé "từ lần dùng đầu" cần một hạn để không treo mãi; mặc định 30 ngày. */
        boolean canHan = "sessions".equals(k.veMode) || "first_use".equals(k.veBasis);
        if (k.veHanDung == null && canHan) k.veHanDung = 30;
        if (!canHan) k.veHanDung = null;
        /* RV-T21: mặc định mỗi khách nhận 1 lần mỗi loại vé. */
        if (k.gioiHanMoiNguoi == null) k.gioiHanMoiNguoi = 1;
    }

    private static void ganCauHinhVe(ProductVersion v, Kiem k) {
        v.setTrialService(k.veDichVu);
        v.setTrialMode(k.veMode);
        v.setTrialUnits(k.veSoBuoi);
        v.setTrialDays(k.veSoNgay);
        v.setTrialDayBasis(k.veBasis);
        v.setTrialValidDays(k.veHanDung);
    }

    /** Phiên bản chưa tới ngày hiệu lực của sản phẩm (PRD-02: Nháp). */
    private List<ProductVersion> banNhap(Long tenantId, Long productId) {
        return em.createQuery(
                        "select v from ProductVersion v where v.tenant.id = :t and v.product.id = :p "
                        + "and v.validFrom > :now order by v.versionNo desc", ProductVersion.class)
                .setParameter("t", tenantId).setParameter("p", productId).setParameter("now", now())
                .getResultList();
    }

    /** Xoá bản Nháp và mở lại phiên bản đang áp dụng {@code hienTai} (nếu nó đang đóng theo bản Nháp). */
    private void xoaBanNhap(Long tenantId, Long productId, ProductVersion hienTai) {
        for (ProductVersion nhap : banNhap(tenantId, productId)) {
            Long daBan = em.createQuery(
                            "select count(i) from OrderItem i where i.tenant.id = :t and i.productVersion.id = :v",
                            Long.class)
                    .setParameter("t", tenantId).setParameter("v", nhap.getId()).getSingleResult();
            if (daBan > 0) {
                throw new ProblemException(409, "Phiên bản " + nhap.getVersionNo()
                        + " đã có đơn dùng, không xoá được.", null, "VERSION_IN_USE");
            }
            if (hienTai != null && hienTai.getValidTo() != null
                    && nhap.getValidFrom().isEqual(hienTai.getValidTo())) {
                hienTai.setValidTo(null);
                hienTai.setStatus("active");
            }
            xoaClb(tenantId, nhap.getId());
            em.createQuery("delete from PlanBenefit b where b.tenant.id = :t and b.productVersion.id = :v")
                    .setParameter("t", tenantId).setParameter("v", nhap.getId()).executeUpdate();
            em.remove(nhap);
        }
        em.flush();
    }

    private static int khongAm(Integer v, String field, ProblemException.Errors errors) {
        if (v == null) return 0;
        if (v < 0) {
            errors.add(field, "Không được âm.");
            return 0;
        }
        return v;
    }

    private static BigDecimal tyLeVao(Double v, String field, ProblemException.Errors errors, BigDecimal macDinh) {
        if (v == null) return macDinh;
        if (v < 0 || v > 1) {
            errors.add(field, "Phải trong khoảng 0–1 (0.08 là 8%).");
            return macDinh;
        }
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }

    private List<Branch> branches(List<String> locationIds) {
        if (locationIds == null || locationIds.isEmpty()) return List.of();
        Long tenantId = TenantContext.getCurrentTenantId();
        List<Branch> ra = new ArrayList<>();
        for (String id : new LinkedHashSet<>(locationIds)) {
            Long bid = parseId(id, "CLB");
            Branch b = em.createQuery(
                            "select b from Branch b where b.id = :id and b.tenant.id = :t", Branch.class)
                    .setParameter("id", bid).setParameter("t", tenantId)
                    .getResultStream().findFirst()
                    .orElseThrow(() -> ProblemException.field(
                            400, MSG_KHONG_HOP_LE, "locationIds", "CLB không tồn tại."));
            ra.add(b);
        }
        return ra;
    }

    private static final class KiemKm {
        String ma;
        String ten;
        String kind;
        BigDecimal giaTri;
        LocalDate tuNgay;
        LocalDate denNgay;
        boolean kichHoat;
        int tangThang;
        int tangBuoi;
        int tangNgay;
        String quaTang;
        List<Long> productIds = List.of();
    }

    private KiemKm kiemKm(Long tenantId, SanPhamCommands.KhuyenMaiInput in, Long boQuaId) {
        if (in == null) throw ProblemException.badRequest(MSG_KHONG_HOP_LE);
        KiemKm k = new KiemKm();
        ProblemException.Errors errors = new ProblemException.Errors();

        String ma = trimToNull(in.ma());
        k.ma = ma == null ? null : ma.toUpperCase(java.util.Locale.ROOT);
        if (k.ma == null) errors.add("ma", "Nhập mã chương trình.");
        else if (k.ma.length() > 40) errors.add("ma", "Mã tối đa 40 ký tự.");
        else if (trungMa(tenantId, k.ma, boQuaId)) errors.add("ma", "Mã này đã có chương trình khác dùng.");

        k.ten = trimToNull(in.ten());
        if (k.ten == null) errors.add("ten", "Nhập tên chương trình.");
        else if (k.ten.length() > 150) errors.add("ten", "Tên tối đa 150 ký tự.");

        String loaiGiam = trimToNull(in.loaiGiam());
        k.kind = "so-tien".equals(loaiGiam) ? "amount"
                : "phan-tram".equals(loaiGiam) ? "percent"
                : "tang-kem".equals(loaiGiam) ? "gift" : null;
        if (k.kind == null) errors.add("loaiGiam", "Chọn hình thức khuyến mãi.");

        /* V48 — quà tặng kèm. Kiểu nào cũng kèm được; "chỉ tặng kèm" thì bắt buộc tặng ít nhất một thứ. */
        k.tangThang = in.tangThang() == null ? 0 : in.tangThang();
        k.tangBuoi = in.tangBuoi() == null ? 0 : in.tangBuoi();
        k.tangNgay = in.tangNgay() == null ? 0 : in.tangNgay();
        k.quaTang = trimToNull(in.quaTang());
        if (k.tangThang < 0 || k.tangThang > 60) errors.add("tangThang", "Tặng từ 0 đến 60 tháng.");
        if (k.tangBuoi < 0 || k.tangBuoi > 200) errors.add("tangBuoi", "Tặng từ 0 đến 200 buổi.");
        if (k.tangNgay < 0 || k.tangNgay > 366) errors.add("tangNgay", "Tặng từ 0 đến 366 ngày.");
        if (k.quaTang != null && k.quaTang.length() > 200) errors.add("quaTang", "Vật phẩm tối đa 200 ký tự.");
        boolean coQua = k.tangThang > 0 || k.tangNgay > 0 || k.tangBuoi > 0 || k.quaTang != null;
        if ("gift".equals(k.kind) && !coQua) {
            errors.add("tangThang", "Chọn ít nhất một quà: tháng, ngày, buổi hoặc vật phẩm.");
        }

        /* So sánh bằng BigDecimal, không qua double. Với `giaTri = 100.00000000000001` do một
           phép tính dấu phẩy động ở client, `giaTri > 100` kiểu double vẫn có thể cho false
           tuỳ cách làm tròn — và một chương trình giảm hơn 100% sẽ lọt xuống DB. */
        BigDecimal giaTri = in.giaTri();
        if ("gift".equals(k.kind)) {
            // Chỉ tặng kèm: không giảm tiền (ck_promotions_value của V48 đòi đúng 0).
            giaTri = BigDecimal.ZERO;
        } else if (giaTri == null || giaTri.signum() <= 0) {
            errors.add("giaTri", "Phải lớn hơn 0.");
            giaTri = BigDecimal.ZERO;
        } else if ("percent".equals(k.kind) && giaTri.compareTo(new BigDecimal("100")) > 0) {
            errors.add("giaTri", "Phần trăm giảm tối đa là 100.");
        }
        k.giaTri = giaTri.max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);

        k.tuNgay = parseNgay(in.tuNgay(), "tuNgay");
        k.denNgay = parseNgay(in.denNgay(), "denNgay");
        if (k.tuNgay == null) errors.add("tuNgay", "Chọn ngày bắt đầu.");
        if (k.denNgay == null) errors.add("denNgay", "Chọn ngày kết thúc.");
        if (k.tuNgay != null && k.denNgay != null && k.denNgay.isBefore(k.tuNgay)) {
            errors.add("denNgay", "Ngày kết thúc phải sau ngày bắt đầu.");
        }

        k.kichHoat = in.kichHoat() == null || in.kichHoat();

        errors.throwIfAny(MSG_KHONG_HOP_LE);

        if (in.sanPhamIds() != null && !in.sanPhamIds().isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (String id : new LinkedHashSet<>(in.sanPhamIds())) {
                Long pid = parseId(id, "sản phẩm");
                san(tenantId, pid);
                ids.add(pid);
            }
            k.productIds = ids;
        }
        return k;
    }

    private boolean trungMa(Long tenantId, String ma, Long boQuaId) {
        String jpql = "select p.id from Promotion p where p.tenant.id = :t and upper(p.code) = :ma"
                + (boQuaId == null ? "" : " and p.id <> :bo");
        var q = em.createQuery(jpql, Long.class)
                .setParameter("t", tenantId).setParameter("ma", ma);
        if (boQuaId != null) q.setParameter("bo", boQuaId);
        return !q.setMaxResults(1).getResultList().isEmpty();
    }

    /* ════════════════════════ Ghi phụ trợ ════════════════════════ */

    private void ganClb(Tenant tenant, ProductVersion v, List<Branch> branches) {
        for (Branch b : branches) {
            em.persist(PlanBranchAccess.builder()
                    .tenant(tenant).productVersion(v).branch(b).build());
        }
    }

    private void xoaClb(Long tenantId, Long versionId) {
        em.createQuery("delete from PlanBranchAccess a where a.tenant.id = :t and a.productVersion.id = :v")
                .setParameter("t", tenantId).setParameter("v", versionId)
                .executeUpdate();
    }

    /**
     * Quyền lợi của version mới, suy từ đúng những gì màn Sản phẩm nhập.
     *
     * Không sinh quyền lợi thì thẻ bán ra không mở được cửa nào: membership và
     * booking đọc plan_benefits chứ không đọc training_mode. Thiết lập chi tiết
     * (khung giờ, giới hạn ngày) là việc của màn Thiết lập gói, không phải màn này.
     */
    private void ganQuyenLoi(Tenant tenant, ProductVersion v, Kiem k) {
        /* Phí dịch vụ và vé trải nghiệm không sinh gói nên không có quyền lợi gói; vé dùng cấu
           hình riêng trên phiên bản (trial_*). */
        if (PHI_DICH_VU.equals(k.loai) || VE_TRAI_NGHIEM.equals(k.loai)) return;
        /* usage_kind là LOẠI dùng (ck_plan_benefits: access | class | pt) — vào cửa đọc 'access', Lịch PT
           đọc 'pt'. Không giới hạn hay theo buổi thể hiện bằng total_units (null = không giới hạn); cấp
           gói chép cả hai sang membership_entitlements (is_unlimited = total_units is null). Trước
           23/10 nơi này ghi 'unlimited' / 'sessions' — DB không có CHECK nhận vào, gói bán ra không vào
           cửa được (V43 sửa dữ liệu cũ). */
        if (MBS.equals(k.loai)) {
            String mode = k.trainingMode == null ? "gym_class" : k.trainingMode;
            /* ck_plan_benefits_2 chỉ nhận shared | per_person — "per_participant" làm hỏng mọi lần tạo gói Family từ màn này. */
            String scope = k.soNguoi > 1 ? "per_person" : "shared";
            if (!"class".equals(mode)) quyenLoi(tenant, v, "GYM", "Gym", "access", scope, null);
            if (!"gym".equals(mode)) quyenLoi(tenant, v, "CLASS", "Lớp nhóm", "class", scope, null);
        } else if (PT.equals(k.loai)) {
            if (k.soBuoi != null) {
                quyenLoi(tenant, v, "PT", "Personal Training", "pt", "shared", k.soBuoi);
            }
        } else if (k.soBuoi != null) {
            /* Bán lẻ có số buổi là combo vé vào tập (COMBO DAILY 10B…). */
            quyenLoi(tenant, v, "GYM", "Gym", "access", "shared", k.soBuoi);
        }
    }

    private void quyenLoi(Tenant tenant, ProductVersion v, String code, String ten,
                          String usageKind, String scope, Integer totalUnits) {
        em.persist(PlanBenefit.builder()
                .tenant(tenant)
                .productVersion(v)
                .serviceType(serviceType(tenant, code, ten))
                .usageKind(usageKind)
                .allocationScope(scope)
                .unitsPerUse(1)
                .totalUnits(totalUnits)
                .build());
    }

    /** Tenant chưa khai dịch vụ thì tạo — cùng cách màn Lead xử lý trial_outcomes. */
    private ServiceType serviceType(Tenant tenant, String code, String ten) {
        return em.createQuery(
                        "select s from ServiceType s where s.tenant.id = :t and s.code = :c", ServiceType.class)
                .setParameter("t", tenant.getId()).setParameter("c", code)
                .getResultStream().findFirst()
                .orElseGet(() -> {
                    ServiceType s = ServiceType.builder()
                            .tenant(tenant).code(code).name(ten).isActive(true).build();
                    em.persist(s);
                    return s;
                });
    }

    private void ganSanPham(Tenant tenant, Promotion km, List<Long> productIds) {
        for (Long pid : productIds) {
            em.persist(PromotionProduct.builder()
                    .tenant(tenant)
                    .promotion(km)
                    .product(em.getReference(Product.class, pid))
                    .build());
        }
    }

    /* ════════════════════════ Tra cứu ════════════════════════ */

    private Tenant tenant() {
        return em.getReference(Tenant.class, TenantContext.getCurrentTenantId());
    }

    private Product san(Long tenantId, Long id) {
        return em.createQuery("select p from Product p where p.id = :id and p.tenant.id = :t", Product.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy sản phẩm."));
    }

    private Promotion khuyenMai(Long tenantId, Long id) {
        return em.createQuery("select k from Promotion k where k.id = :id and k.tenant.id = :t", Promotion.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy khuyến mãi."));
    }

    private ProductVersion versionHieuLuc(Long tenantId, Long productId) {
        return em.createQuery(
                        "select v from ProductVersion v where v.tenant.id = :t and v.product.id = :p "
                        + "and v.validFrom <= :now "
                        + "order by case when v.validTo is null or v.validTo > :now then 0 else 1 end, v.versionNo desc",
                        ProductVersion.class)
                .setParameter("t", tenantId).setParameter("p", productId).setParameter("now", now())
                .setMaxResults(1).getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Sản phẩm chưa có bảng giá."));
    }

    private int versionKeTiep(Long tenantId, Long productId) {
        Integer max = em.createQuery(
                        "select max(v.versionNo) from ProductVersion v "
                        + "where v.tenant.id = :t and v.product.id = :p", Integer.class)
                .setParameter("t", tenantId).setParameter("p", productId)
                .getSingleResult();
        return max == null ? 1 : max + 1;
    }

    /** Mã sản phẩm do hệ sinh: SP0001, SP0002… Mã nhập tay là việc của import bảng giá. */
    private String maMoi(Long tenantId) {
        List<String> ma = em.createQuery(
                        "select p.code from Product p where p.tenant.id = :t and p.code like 'SP%'", String.class)
                .setParameter("t", tenantId).getResultList();
        int max = 0;
        for (String m : ma) {
            try {
                max = Math.max(max, Integer.parseInt(m.substring(2)));
            } catch (RuntimeException ignored) {
                // mã không theo dạng SP#### thì bỏ qua
            }
        }
        return String.format("SP%04d", max + 1);
    }

    /**
     * D13 — gói nhiều người phải nói rõ quỹ quyền lợi dùng chung hay riêng (MembershipGrantService từ chối cấp
     * gói nếu thiếu — lỗi thu tiền gói Family 02/11/2026). Màn Sản phẩm không có ô riêng cho việc này nên suy
     * cùng quy tắc với {@link #ganQuyenLoi}: hội viên nhiều người → mỗi người một quyền lợi ({@code per_person});
     * PT 1 kèm N và hàng khác → dùng chung số buổi ({@code shared}). Gói một người: không cần (null).
     */
    private static String chinhSachQuota(Kiem k) {
        if (k.soNguoi <= 1) return null;
        return MBS.equals(k.loai) ? "per_person" : "shared";
    }

    /** Các trường thuộc về giá — đổi một trong số này là sinh version mới. */
    private boolean doiGia(ProductVersion v, Kiem k) {
        return vnd(v.getListPriceGross()) != k.giaNiemYet
                || !bang(v.getTaxRate(), k.thueSuat)
                || !Objects.equals(soSanh(v.getDurationMonths()), k.soThang)
                || !Objects.equals(soSanh(v.getDurationDays()), k.thoiHanNgay)
                || !Objects.equals(soSanh(v.getMaxParticipants()), k.soNguoi)
                || !Objects.equals(v.getPurchaseLimitPerCustomer(), k.gioiHanMoiNguoi)
                || !Objects.equals(soBuoiHienTai(v.getId()), k.soBuoi)
                || !Objects.equals(v.getTrialService(), k.veDichVu)
                || !Objects.equals(v.getTrialMode(), k.veMode)
                || !Objects.equals(v.getTrialUnits(), k.veSoBuoi)
                || !Objects.equals(v.getTrialDays(), k.veSoNgay)
                || !Objects.equals(v.getTrialDayBasis(), k.veBasis)
                || !Objects.equals(v.getTrialValidDays(), k.veHanDung)
                /* Lên lịch một giá cho ngày sau là sinh phiên bản Nháp dù số không đổi. */
                || k.hieuLucTu != null;
    }

    private static int soSanh(Integer v) {
        return v == null ? 0 : v;
    }

    private static boolean bang(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return a == null && b == null;
        return a.compareTo(b) == 0;
    }

    private Integer soBuoiHienTai(Long versionId) {
        Long tong = em.createQuery(
                        "select sum(b.totalUnits) from PlanBenefit b "
                        + "where b.productVersion.id = :v and b.usageKind in ('pt', 'access') and b.totalUnits is not null",
                        Long.class)
                .setParameter("v", versionId).getSingleResult();
        return tong == null || tong <= 0 ? null : tong.intValue();
    }
}
