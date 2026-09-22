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
 * (giá niêm yết, thuế, trần ưu đãi, kỳ hạn, số buổi, số người, giới hạn mua),
 * version đang hiệu lực được đóng lại (valid_to = now) và một version_no mới
 * ra đời, chép sang mọi thiết lập còn lại kể cả giá sàn.
 *
 * Tên, mô tả, phân loại và phạm vi CLB không thuộc về giá nên sửa tại chỗ.
 */
@Service
public class SanPhamCommandService {

    static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_MANAGE')";
    /** Ngưỡng bán thấp nhất là chính sách thương mại, không còn là ranh giới tài
        chính riêng của Giám đốc → Quản lý CLB trở lên đặt được (quyết định 19/09). */
    static final String SET_FLOOR =
            "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_SET_FLOOR') "
            + "or hasAuthority('PRODUCT_MANAGE')";

    private static final String MSG_KHONG_HOP_LE = "Dữ liệu chưa hợp lệ.";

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
                .build();
        em.persist(p);

        ProductVersion v = ProductVersion.builder()
                .tenant(tenant)
                .product(p)
                .versionNo(1)
                .validFrom(now())
                .listPriceGross(BigDecimal.valueOf(k.giaNiemYet))
                .taxRate(k.thueSuat)
                .maxDiscountRate(k.uuDaiToiDa)
                /* Một ngưỡng hai đơn vị: nhập % thì tiền sinh theo, và ngược lại. */
                .floorPriceGross(giaSanTu(k.giaNiemYet, k.uuDaiToiDa))
                .durationMonths(k.soThang)
                .durationDays(k.thoiHanNgay)
                .maxParticipants(k.soNguoi)
                .purchaseLimitPerCustomer(k.gioiHanMoiNguoi)
                .activationPaymentRatio(BigDecimal.ONE)
                .cancelCutoffMinutes(0)
                .deductLateCancel(false)
                .deductNoShow(false)
                .build();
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

        if (doiGia(v, k)) {
            ProductVersion moi = ProductVersion.builder()
                    .tenant(tenant)
                    .product(p)
                    .versionNo(versionKeTiep(tenant.getId(), p.getId()))
                    .validFrom(now())
                    .listPriceGross(BigDecimal.valueOf(k.giaNiemYet))
                    .taxRate(k.thueSuat)
                    .maxDiscountRate(k.uuDaiToiDa)
                    .durationMonths(k.soThang)
                    .durationDays(k.thoiHanNgay)
                    .maxParticipants(k.soNguoi)
                    .purchaseLimitPerCustomer(k.gioiHanMoiNguoi)
                    /* Chép nguyên phần thiết lập không nằm trên màn Sản phẩm. */
                    .activationPaymentRatio(v.getActivationPaymentRatio())
                    .maxFreezeCount(v.getMaxFreezeCount())
                    .maxFreezeDays(v.getMaxFreezeDays())
                    .cancelCutoffMinutes(v.getCancelCutoffMinutes())
                    .deductLateCancel(v.getDeductLateCancel())
                    .deductNoShow(v.getDeductNoShow())
                    .terms(v.getTerms())
                    .sessionMinutes(v.getSessionMinutes())
                    .eligibilityNote(v.getEligibilityNote())
                    /* Có trần ưu đãi thì giá sàn trượt theo giá niêm yết mới; không có
                       thì giữ nguyên số cũ, trừ khi nó đã cao hơn giá mới. */
                    .floorPriceGross(k.uuDaiToiDa != null
                            ? giaSanTu(k.giaNiemYet, k.uuDaiToiDa)
                            : giaSanGiuLai(v.getFloorPriceGross(), k.giaNiemYet))
                    .build();
            em.persist(moi);
            v.setValidTo(moi.getValidFrom());

            ganClb(tenant, moi, k.branches);
            ganQuyenLoi(tenant, moi, k);
        } else {
            xoaClb(tenant.getId(), v.getId());
            ganClb(tenant, v, k.branches);
        }

        em.flush();
        return queries.chiTiet(p.getId());
    }

    @Transactional
    @PreAuthorize(SET_FLOOR)
    public SanPhamViews.SanPham datGiaSan(String id, SanPhamCommands.DatGiaSan in) {
        Tenant tenant = tenant();
        Product p = san(tenant.getId(), parseId(id, "sản phẩm"));
        ProductVersion v = versionHieuLuc(tenant.getId(), p.getId());

        long niemYet = vnd(v.getListPriceGross());
        Long tien = in == null ? null : in.giaSan();
        Double phanTram = in == null ? null : in.uuDaiToiDa();

        if (tien != null && tien < 0) {
            throw ProblemException.field(400, "Giá sàn không hợp lệ.", "giaSan", "Không được âm.");
        }
        if (tien != null && tien > niemYet) {
            throw ProblemException.field(400, "Giá sàn cao hơn giá niêm yết.",
                    "giaSan", "Không được cao hơn giá niêm yết.");
        }
        if (phanTram != null && (phanTram < 0 || phanTram > 1)) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE,
                    "uuDaiToiDa", "Phải trong khoảng 0–1 (0.3 là 30%).");
        }

        /* Tiền thắng khi gửi cả hai: phần trăm chỉ lưu được 4 chữ số thập phân
           nên nó là bản suy ra, không phải bản gốc. */
        BigDecimal san;
        if (tien != null && tien > 0) {
            san = BigDecimal.valueOf(tien);
        } else if (tien == null && phanTram != null && phanTram > 0) {
            san = giaSanTu(niemYet, BigDecimal.valueOf(phanTram));
        } else {
            /* Không gửi gì, hoặc gửi 0 = xoá ngưỡng, quay về "chưa đặt giá sàn". */
            san = null;
        }

        v.setFloorPriceGross(san);
        v.setMaxDiscountRate(san == null ? null : uuDaiTu(niemYet, san));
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
        BigDecimal uuDaiToiDa;
        int soThang;
        int thoiHanNgay;
        Integer soBuoi;
        int soNguoi;
        Integer gioiHanMoiNguoi;
        List<Branch> branches = List.of();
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
        if (k.giaNiemYet <= 0) errors.add("giaNiemYet", "Phải lớn hơn 0.");

        k.thueSuat = tyLeVao(in.thueSuat(), "thueSuat", errors, BigDecimal.ZERO);
        k.uuDaiToiDa = in.uuDaiToiDa() == null ? null : tyLeVao(in.uuDaiToiDa(), "uuDaiToiDa", errors, null);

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

        errors.throwIfAny(MSG_KHONG_HOP_LE);
        k.branches = branches(in.locationIds());
        return k;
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
        k.kind = "so-tien".equals(loaiGiam) ? "amount" : "phan-tram".equals(loaiGiam) ? "percent" : null;
        if (k.kind == null) errors.add("loaiGiam", "Chọn kiểu giảm.");

        /* So sánh bằng BigDecimal, không qua double. Với `giaTri = 100.00000000000001` do một
           phép tính dấu phẩy động ở client, `giaTri > 100` kiểu double vẫn có thể cho false
           tuỳ cách làm tròn — và một chương trình giảm hơn 100% sẽ lọt xuống DB. */
        BigDecimal giaTri = in.giaTri();
        if (giaTri == null || giaTri.signum() <= 0) {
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
        if (MBS.equals(k.loai)) {
            String mode = k.trainingMode == null ? "gym_class" : k.trainingMode;
            String scope = k.soNguoi > 1 ? "per_participant" : "shared";
            if (!"class".equals(mode)) quyenLoi(tenant, v, "GYM", "Gym", "unlimited", scope, null);
            if (!"gym".equals(mode)) quyenLoi(tenant, v, "CLASS", "Lớp nhóm", "unlimited", scope, null);
        } else if (PT.equals(k.loai)) {
            if (k.soBuoi != null) {
                quyenLoi(tenant, v, "PT", "Personal Training", "sessions", "shared", k.soBuoi);
            }
        } else if (k.soBuoi != null) {
            /* Bán lẻ có số buổi là combo vé vào tập (COMBO DAILY 10B…). */
            quyenLoi(tenant, v, "GYM", "Gym", "sessions", "shared", k.soBuoi);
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
                        + "order by case when v.validTo is null then 0 else 1 end, v.versionNo desc",
                        ProductVersion.class)
                .setParameter("t", tenantId).setParameter("p", productId)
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

    /** Các trường thuộc về giá — đổi một trong số này là sinh version mới. */
    private boolean doiGia(ProductVersion v, Kiem k) {
        return vnd(v.getListPriceGross()) != k.giaNiemYet
                || !bang(v.getTaxRate(), k.thueSuat)
                || !bang(v.getMaxDiscountRate(), k.uuDaiToiDa)
                || !Objects.equals(soSanh(v.getDurationMonths()), k.soThang)
                || !Objects.equals(soSanh(v.getDurationDays()), k.thoiHanNgay)
                || !Objects.equals(soSanh(v.getMaxParticipants()), k.soNguoi)
                || !Objects.equals(v.getPurchaseLimitPerCustomer(), k.gioiHanMoiNguoi)
                || !Objects.equals(soBuoiHienTai(v.getId()), k.soBuoi);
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
                        + "where b.productVersion.id = :v and b.usageKind = 'sessions' and b.totalUnits is not null",
                        Long.class)
                .setParameter("v", versionId).getSingleResult();
        return tong == null || tong <= 0 ? null : tong.intValue();
    }

    /** Giá sàn cũ cao hơn giá niêm yết mới thì bỏ — để Giám đốc đặt lại. */
    private static BigDecimal giaSanGiuLai(BigDecimal cu, long giaNiemYetMoi) {
        if (cu == null) return null;
        return cu.compareTo(BigDecimal.valueOf(giaNiemYetMoi)) > 0 ? null : cu;
    }
}
