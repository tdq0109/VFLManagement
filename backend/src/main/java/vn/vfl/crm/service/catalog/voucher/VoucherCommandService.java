package vn.vfl.crm.service.catalog.voucher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.voucher.VoucherCommands;
import vn.vfl.crm.dto.voucher.VoucherViews;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.voucher.Voucher;
import vn.vfl.crm.entity.voucher.VoucherCampaign;
import vn.vfl.crm.entity.voucher.VoucherCampaignProduct;
import vn.vfl.crm.entity.voucher.VoucherRedemption;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static vn.vfl.crm.service.catalog.voucher.VoucherFlow.*;

/**
 * Các lệnh ghi của tính năng voucher.
 *
 * Việc tiêu mã ({@link #suDung}) đi qua đúng hàm chấm của
 * {@link VoucherQueryService#danhGia} mà màn đã dùng để xem trước, rồi mới ghi
 * sổ. Giới hạn lượt vì thế luôn đếm trên {@code voucher_redemptions} chứ không
 * dựa vào cờ nào — hai người bấm cùng lúc thì người sau bị chặn bởi chỉ mục
 * {@code ux_vr_mot_ma_mot_lan}, không phải bởi một cờ đã đọc từ trước.
 */
@Service
public class VoucherCommandService {

    static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_MANAGE')";
    /** Tiêu mã là việc của người bán, không phải người quản danh mục. */
    static final String REDEEM = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('ORDER_CREATE') "
            + "or hasAuthority('POS_OPERATE')";

    private static final String MSG_KHONG_HOP_LE = "Dữ liệu chưa hợp lệ.";
    private static final int MAX_MOT_LAN = 1000;

    @PersistenceContext
    private EntityManager em;

    private final VoucherQueryService queries;

    public VoucherCommandService(VoucherQueryService queries) {
        this.queries = queries;
    }

    /* ════════════════════════ Đợt phát hành ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public VoucherViews.DotVoucher taoDot(VoucherCommands.DotInput in) {
        Tenant tenant = tenant();
        Kiem k = kiem(tenant.getId(), in, null);

        VoucherCampaign c = VoucherCampaign.builder()
                .tenant(tenant)
                .code(k.ma).name(k.ten)
                .kind(k.loai).benefitKind(k.loaiUuDai)
                .discountAmount(k.soTienGiam).discountRate(k.phanTramGiam).maxDiscountAmount(k.giamToiDa)
                .bonusSessions(k.tangBuoi).bonusMonths(k.tangThang).bonusDays(k.tangNgay)
                .startsOn(k.tuNgay).endsOn(k.denNgay)
                .minOrderAmount(k.donToiThieu)
                .usageLimitTotal(k.gioiHanTong).usageLimitPerCustomer(k.gioiHanMoiKhach)
                .allowBelowFloor(k.choPhaSan).isActive(k.kichHoat)
                .build();
        em.persist(c);
        ganSanPham(tenant, c, k.sanPhamIds);
        em.flush();
        return xemDot(c.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public VoucherViews.DotVoucher suaDot(String id, VoucherCommands.DotInput in) {
        Tenant tenant = tenant();
        VoucherCampaign c = queries.dot(tenant.getId(), parseId(id, "đợt phát hành"));
        Kiem k = kiem(tenant.getId(), in, c.getId());

        /* Đã phát mã lẻ rồi thì không đổi được sang kiểu mã dùng chung: đống mã
           đã in ra sẽ mồ côi. */
        if (!k.loai.equals(c.getKind()) && daPhat(tenant.getId(), c.getId()) > 0) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE, "loai",
                    "Đợt đã phát mã lẻ, không đổi được kiểu.");
        }

        c.setCode(k.ma);
        c.setName(k.ten);
        c.setKind(k.loai);
        c.setBenefitKind(k.loaiUuDai);
        c.setDiscountAmount(k.soTienGiam);
        c.setDiscountRate(k.phanTramGiam);
        c.setMaxDiscountAmount(k.giamToiDa);
        c.setBonusSessions(k.tangBuoi);
        c.setBonusMonths(k.tangThang);
        c.setBonusDays(k.tangNgay);
        c.setStartsOn(k.tuNgay);
        c.setEndsOn(k.denNgay);
        c.setMinOrderAmount(k.donToiThieu);
        c.setUsageLimitTotal(k.gioiHanTong);
        c.setUsageLimitPerCustomer(k.gioiHanMoiKhach);
        c.setAllowBelowFloor(k.choPhaSan);
        c.setIsActive(k.kichHoat);

        em.createQuery("delete from VoucherCampaignProduct p where p.tenant.id = :t and p.campaign.id = :d")
                .setParameter("t", tenant.getId()).setParameter("d", c.getId())
                .executeUpdate();
        ganSanPham(tenant, c, k.sanPhamIds);
        em.flush();
        return xemDot(c.getId());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public VoucherViews.DotVoucher doiKichHoat(String id, VoucherCommands.DoiKichHoat in) {
        Tenant tenant = tenant();
        VoucherCampaign c = queries.dot(tenant.getId(), parseId(id, "đợt phát hành"));
        c.setIsActive(in != null && Boolean.TRUE.equals(in.kichHoat()));
        em.flush();
        return xemDot(c.getId());
    }

    /* ════════════════════════ Phát hành mã lẻ ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public List<VoucherViews.MaVoucher> phatHanh(String id, VoucherCommands.PhatHanhInput in) {
        Tenant tenant = tenant();
        VoucherCampaign c = queries.dot(tenant.getId(), parseId(id, "đợt phát hành"));

        if (!"unique".equals(c.getKind())) {
            throw ProblemException.badRequest("Đợt mã dùng chung không phát mã lẻ — khách dùng thẳng mã của đợt.");
        }

        List<Customer> khach = new ArrayList<>();
        if (in != null && in.khachHangIds() != null && !in.khachHangIds().isEmpty()) {
            for (String kid : new LinkedHashSet<>(in.khachHangIds())) {
                khach.add(khachHang(tenant.getId(), parseId(kid, "khách hàng")));
            }
        }
        int soLuong = !khach.isEmpty() ? khach.size()
                : (in == null || in.soLuong() == null ? 0 : in.soLuong());
        if (soLuong <= 0) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE, "soLuong", "Nhập số lượng mã cần phát.");
        }
        if (soLuong > MAX_MOT_LAN) {
            throw ProblemException.field(400, MSG_KHONG_HOP_LE, "soLuong",
                    "Mỗi lần phát tối đa " + MAX_MOT_LAN + " mã.");
        }

        User nguoiPhat = em.getReference(User.class, TenantContext.getCurrentUserId());
        Set<String> daCo = new HashSet<>(em.createQuery(
                        "select upper(v.code) from Voucher v where v.tenant.id = :t", String.class)
                .setParameter("t", tenant.getId()).getResultList());

        List<Voucher> moi = new ArrayList<>(soLuong);
        for (int i = 0; i < soLuong; i++) {
            String ma = maChuaDung(c.getCode(), daCo);
            daCo.add(ma);
            Voucher v = Voucher.builder()
                    .tenant(tenant).campaign(c).code(ma)
                    .customer(khach.isEmpty() ? null : khach.get(i))
                    .status("active").issuedAt(now()).issuedBy(nguoiPhat)
                    .build();
            em.persist(v);
            moi.add(v);
        }
        em.flush();

        LocalDate homNay = homNay();
        List<VoucherViews.MaVoucher> ra = new ArrayList<>(moi.size());
        for (Voucher v : moi) ra.add(queries.maView(v, homNay));
        return ra;
    }

    /** Sinh cho tới khi được mã chưa ai dùng. Bảng mã 25 ký tự × 6 chỗ nên vòng lặp này gần như không chạy quá một lượt. */
    private String maChuaDung(String maDot, Set<String> daCo) {
        for (int lan = 0; lan < 50; lan++) {
            String ma = sinhMa(maDot).toUpperCase(Locale.ROOT);
            if (!daCo.contains(ma)) return ma;
        }
        throw ProblemException.conflict("Không sinh được mã mới, thử lại giúp.");
    }

    @Transactional
    @PreAuthorize(WRITE)
    public VoucherViews.MaVoucher thuHoi(String id, VoucherCommands.ThuHoiInput in) {
        Tenant tenant = tenant();
        Voucher v = ma(tenant.getId(), parseId(id, "mã voucher"));
        if ("used".equals(v.getStatus())) {
            throw ProblemException.badRequest("Mã đã dùng rồi, không thu hồi được.");
        }
        if ("revoked".equals(v.getStatus())) {
            throw ProblemException.badRequest("Mã đã bị thu hồi trước đó.");
        }
        v.setStatus("revoked");
        v.setRevokedAt(now());
        v.setRevokedBy(em.getReference(User.class, TenantContext.getCurrentUserId()));
        v.setRevokeReason(trimToNull(in == null ? null : in.lyDo()));
        em.flush();
        return queries.maView(v, homNay());
    }

    /* ════════════════════════ Tiêu mã ════════════════════════ */

    @Transactional
    @PreAuthorize(REDEEM)
    public VoucherViews.KetQuaKiemMa suDung(VoucherCommands.SuDungInput in) {
        Tenant tenant = tenant();
        long soTien = in == null || in.soTien() == null ? 0L : in.soTien();

        VoucherQueryService.DanhGia d = queries.danhGia(tenant.getId(),
                in == null ? null : in.ma(),
                in == null ? null : in.khachHangId(),
                in == null ? null : in.sanPhamId(),
                soTien);

        if (!d.hopLe()) {
            throw ProblemException.field(400, d.lyDo(), "ma", d.lyDo());
        }

        User nguoiTieu = em.getReference(User.class, TenantContext.getCurrentUserId());
        User nguoiDuyet = null;
        if (d.canDuyet()) {
            /* Đợt cho phép phá sàn, nhưng từng lượt vẫn phải có người chịu trách nhiệm. */
            if (in == null || !Boolean.TRUE.equals(in.duyetPhaSan())) {
                throw ProblemException.field(400, "Mức này phá giá sàn, cần Giám đốc duyệt.",
                        "duyetPhaSan", "Cần Giám đốc duyệt.");
            }
            if (!TenantContext.hasRole("ADMIN") && !TenantContext.hasRole("DIRECTOR")) {
                throw new ProblemException(403, "Chỉ Giám đốc trở lên duyệt được lượt phá giá sàn.");
            }
            nguoiDuyet = nguoiTieu;
        }

        Customer khach = trimToNull(in == null ? null : in.khachHangId()) == null ? null
                : khachHang(tenant.getId(), parseId(in.khachHangId(), "khách hàng"));
        Order hopDong = trimToNull(in == null ? null : in.hopDongId()) == null ? null
                : hopDong(tenant.getId(), parseId(in.hopDongId(), "hợp đồng"));

        VoucherRedemption r = VoucherRedemption.builder()
                .tenant(tenant)
                .campaign(d.dot())
                .voucher(d.ma())
                .customer(khach)
                .order(hopDong)
                .discountAmount(BigDecimal.valueOf(d.tienGiam()).setScale(2, RoundingMode.HALF_UP))
                .bonusSessions(d.buoi()).bonusMonths(d.thang()).bonusDays(d.ngay())
                .belowFloor(d.duoiGiaSan())
                .approvedBy(nguoiDuyet)
                .redeemedAt(now())
                .redeemedBy(nguoiTieu)
                .build();
        em.persist(r);

        if (d.ma() != null) {
            d.ma().setStatus("used");
            d.ma().setUsedAt(r.getRedeemedAt());
        }
        em.flush();

        return new VoucherViews.KetQuaKiemMa(
                true, null,
                queries.dotView(d.dot(), List.of(), 0, 0),
                d.ma() == null ? null : str(d.ma().getId()),
                d.tienGiam(), d.buoi(), d.thang(), d.ngay(),
                d.duoiGiaSan(), false);
    }

    /* ════════════════════════ Kiểm tra dữ liệu ════════════════════════ */

    private static final class Kiem {
        String ma;
        String ten;
        String loai;
        String loaiUuDai;
        BigDecimal soTienGiam;
        BigDecimal phanTramGiam;
        BigDecimal giamToiDa;
        Integer tangBuoi;
        Integer tangThang;
        Integer tangNgay;
        LocalDate tuNgay;
        LocalDate denNgay;
        BigDecimal donToiThieu;
        Integer gioiHanTong;
        Integer gioiHanMoiKhach;
        boolean choPhaSan;
        boolean kichHoat;
        List<Long> sanPhamIds = List.of();
    }

    private Kiem kiem(Long tenantId, VoucherCommands.DotInput in, Long boQuaId) {
        if (in == null) throw ProblemException.badRequest(MSG_KHONG_HOP_LE);
        Kiem k = new Kiem();
        ProblemException.Errors errors = new ProblemException.Errors();

        String ma = trimToNull(in.ma());
        k.ma = ma == null ? null : ma.toUpperCase(Locale.ROOT);
        if (k.ma == null) errors.add("ma", "Nhập mã đợt.");
        else if (k.ma.length() > 32) errors.add("ma", "Mã tối đa 32 ký tự (còn chỗ cho phần đuôi của mã lẻ).");
        else if (trungMa(tenantId, k.ma, boQuaId)) errors.add("ma", "Mã này đã có đợt khác dùng.");

        k.ten = trimToNull(in.ten());
        if (k.ten == null) errors.add("ten", "Nhập tên đợt.");
        else if (k.ten.length() > 150) errors.add("ten", "Tên tối đa 150 ký tự.");

        k.loai = loaiVao(trimToNull(in.loai()));
        if (k.loai == null) errors.add("loai", "Chọn kiểu phát hành.");

        k.loaiUuDai = uuDaiVao(trimToNull(in.loaiUuDai()));
        if (k.loaiUuDai == null) errors.add("loaiUuDai", "Chọn kiểu ưu đãi.");

        /* Ba kiểu ưu đãi loại trừ nhau — DB cũng chặn bằng ck_voucher_campaigns_benefit,
           kiểm ở đây chỉ để câu lỗi về đúng ô người dùng đang nhập. */
        if ("amount".equals(k.loaiUuDai)) {
            long v = in.soTienGiam() == null ? 0 : in.soTienGiam();
            if (v <= 0) errors.add("soTienGiam", "Phải lớn hơn 0.");
            else k.soTienGiam = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
        } else if ("percent".equals(k.loaiUuDai)) {
            double v = in.phanTramGiam() == null ? 0 : in.phanTramGiam();
            if (v <= 0 || v > 1) errors.add("phanTramGiam", "Phải trong khoảng 0–1 (0.1 là 10%).");
            else k.phanTramGiam = BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
            if (in.giamToiDa() != null) {
                if (in.giamToiDa() <= 0) errors.add("giamToiDa", "Phải lớn hơn 0.");
                else k.giamToiDa = BigDecimal.valueOf(in.giamToiDa()).setScale(2, RoundingMode.HALF_UP);
            }
        } else if ("bonus".equals(k.loaiUuDai)) {
            k.tangBuoi = duong(in.tangBuoi());
            k.tangThang = duong(in.tangThang());
            k.tangNgay = duong(in.tangNgay());
            if (k.tangBuoi == null && k.tangThang == null && k.tangNgay == null) {
                errors.add("tangBuoi", "Nhập số buổi, tháng hoặc ngày được tặng.");
            }
        }

        k.tuNgay = parseNgay(in.tuNgay(), "tuNgay");
        k.denNgay = parseNgay(in.denNgay(), "denNgay");
        if (k.tuNgay == null) errors.add("tuNgay", "Chọn ngày bắt đầu.");
        if (k.denNgay == null) errors.add("denNgay", "Chọn ngày kết thúc.");
        if (k.tuNgay != null && k.denNgay != null && k.denNgay.isBefore(k.tuNgay)) {
            errors.add("denNgay", "Ngày kết thúc phải sau ngày bắt đầu.");
        }

        if (in.donToiThieu() != null) {
            if (in.donToiThieu() < 0) errors.add("donToiThieu", "Không được âm.");
            else if (in.donToiThieu() > 0) {
                k.donToiThieu = BigDecimal.valueOf(in.donToiThieu()).setScale(2, RoundingMode.HALF_UP);
            }
        }
        k.gioiHanTong = duong(in.gioiHanTong());
        k.gioiHanMoiKhach = duong(in.gioiHanMoiKhach());
        k.choPhaSan = Boolean.TRUE.equals(in.choPhaSan());
        k.kichHoat = in.kichHoat() == null || in.kichHoat();

        errors.throwIfAny(MSG_KHONG_HOP_LE);

        if (in.sanPhamIds() != null && !in.sanPhamIds().isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (String sid : new LinkedHashSet<>(in.sanPhamIds())) {
                Long pid = parseId(sid, "sản phẩm");
                sanPham(tenantId, pid);
                ids.add(pid);
            }
            k.sanPhamIds = ids;
        }
        return k;
    }

    private boolean trungMa(Long tenantId, String ma, Long boQuaId) {
        String jpql = "select c.id from VoucherCampaign c where c.tenant.id = :t and upper(c.code) = :ma"
                + (boQuaId == null ? "" : " and c.id <> :bo");
        var q = em.createQuery(jpql, Long.class).setParameter("t", tenantId).setParameter("ma", ma);
        if (boQuaId != null) q.setParameter("bo", boQuaId);
        return !q.setMaxResults(1).getResultList().isEmpty();
    }

    /* ════════════════════════ Tra cứu ════════════════════════ */

    private VoucherViews.DotVoucher xemDot(Long dotId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        VoucherCampaign c = queries.dot(tenantId, dotId);
        List<String> sanPhamIds = em.createQuery(
                        "select p.product.id from VoucherCampaignProduct p "
                        + "where p.tenant.id = :t and p.campaign.id = :d order by p.product.id", Long.class)
                .setParameter("t", tenantId).setParameter("d", dotId)
                .getResultList().stream().map(VoucherFlow::str).toList();
        return queries.dotView(c, sanPhamIds, daPhat(tenantId, dotId), queries.demLuot(tenantId, dotId, null));
    }

    private long daPhat(Long tenantId, Long dotId) {
        return em.createQuery("select count(v) from Voucher v where v.tenant.id = :t and v.campaign.id = :d",
                        Long.class)
                .setParameter("t", tenantId).setParameter("d", dotId).getSingleResult();
    }

    private void ganSanPham(Tenant tenant, VoucherCampaign c, List<Long> sanPhamIds) {
        for (Long pid : sanPhamIds) {
            em.persist(VoucherCampaignProduct.builder()
                    .tenant(tenant).campaign(c).product(em.getReference(Product.class, pid)).build());
        }
    }

    private Tenant tenant() {
        return em.getReference(Tenant.class, TenantContext.getCurrentTenantId());
    }

    private Voucher ma(Long tenantId, Long id) {
        return em.createQuery("select v from Voucher v join fetch v.campaign "
                        + "where v.id = :id and v.tenant.id = :t", Voucher.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy mã voucher."));
    }

    private Customer khachHang(Long tenantId, Long id) {
        return em.createQuery("select c from Customer c where c.id = :id and c.tenant.id = :t", Customer.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, MSG_KHONG_HOP_LE,
                        "khachHangId", "Khách hàng không tồn tại."));
    }

    private Product sanPham(Long tenantId, Long id) {
        return em.createQuery("select p from Product p where p.id = :id and p.tenant.id = :t", Product.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, MSG_KHONG_HOP_LE,
                        "sanPhamIds", "Sản phẩm không tồn tại."));
    }

    private Order hopDong(Long tenantId, Long id) {
        return em.createQuery("select o from Order o where o.id = :id and o.tenant.id = :t", Order.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, MSG_KHONG_HOP_LE,
                        "hopDongId", "Hợp đồng không tồn tại."));
    }
}
