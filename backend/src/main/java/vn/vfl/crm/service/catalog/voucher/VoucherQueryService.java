package vn.vfl.crm.service.catalog.voucher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.voucher.VoucherCommands;
import vn.vfl.crm.dto.voucher.VoucherViews;
import vn.vfl.crm.entity.voucher.Voucher;
import vn.vfl.crm.entity.voucher.VoucherCampaign;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static vn.vfl.crm.service.catalog.voucher.VoucherFlow.*;

/**
 * Các API đọc của tab Voucher, và — quan trọng nhất — hàm chấm một mã.
 *
 * {@link #danhGia} là NƠI DUY NHẤT quyết định một mã có tiêu được không và giảm
 * bao nhiêu. Cả endpoint kiểm mã (chỉ đọc) lẫn endpoint tiêu mã (ghi) đều gọi
 * nó, nên màn xem trước thấy gì thì lúc bấm tiêu ra đúng thứ đó — không có hai
 * bộ luật song song lệch nhau.
 */
@Service
public class VoucherQueryService {

    static final String READ = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_VIEW')";
    /** Người bán hàng cũng phải kiểm được mã, không chỉ người quản lý danh mục. */
    static final String CHECK = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_VIEW') "
            + "or hasAuthority('ORDER_CREATE') or hasAuthority('POS_OPERATE')";

    @PersistenceContext
    private EntityManager em;

    /* ════════════════════════ Đợt phát hành ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<VoucherViews.DotVoucher> listDot(String search, String loai, String trangThai) {
        Long tenantId = TenantContext.getCurrentTenantId();
        List<VoucherCampaign> ds = em.createQuery(
                        "select c from VoucherCampaign c where c.tenant.id = :t order by c.startsOn desc, c.id desc",
                        VoucherCampaign.class)
                .setParameter("t", tenantId).getResultList();
        if (ds.isEmpty()) return List.of();

        Map<Long, List<String>> sanPham = sanPhamCuaDot(tenantId, ds.stream().map(VoucherCampaign::getId).toList());
        Map<Long, Long> daPhat = demTheoDot(tenantId, "select v.campaign.id, count(v) from Voucher v "
                + "where v.tenant.id = :t group by v.campaign.id");
        Map<Long, Long> daDung = demTheoDot(tenantId, "select r.campaign.id, count(r) from VoucherRedemption r "
                + "where r.tenant.id = :t group by r.campaign.id");

        String q = khongDau(trimToNull(search));
        String dbLoai = loaiVao(trimToNull(loai));
        String tt = trimToNull(trangThai);
        LocalDate homNay = homNay();

        List<VoucherViews.DotVoucher> ra = new ArrayList<>();
        for (VoucherCampaign c : ds) {
            if (dbLoai != null && !dbLoai.equals(c.getKind())) continue;
            if (tt != null && !tt.equals(trangThaiDot(c, homNay))) continue;
            if (!q.isEmpty() && !khongDau(c.getName()).contains(q) && !khongDau(c.getCode()).contains(q)) continue;
            ra.add(dotView(c, sanPham.getOrDefault(c.getId(), List.of()),
                    daPhat.getOrDefault(c.getId(), 0L), daDung.getOrDefault(c.getId(), 0L)));
        }
        return ra;
    }

    /** Trạng thái hiển thị của một đợt — cùng bộ mã với khuyến mãi. */
    static String trangThaiDot(VoucherCampaign c, LocalDate homNay) {
        if (!Boolean.TRUE.equals(c.getIsActive())) return "tam-dung";
        if (c.getEndsOn().isBefore(homNay)) return "het-han";
        if (c.getStartsOn().isAfter(homNay)) return "sap-toi";
        return "dang-chay";
    }

    VoucherViews.DotVoucher dotView(VoucherCampaign c, List<String> sanPhamIds, long daPhat, long daDung) {
        Integer gioiHanTong = c.getUsageLimitTotal();
        return new VoucherViews.DotVoucher(
                str(c.getId()), c.getCode(), c.getName(),
                loaiRa(c.getKind()), uuDaiRa(c.getBenefitKind()),
                c.getDiscountAmount() == null ? null : vnd(c.getDiscountAmount()),
                c.getDiscountRate() == null ? null : c.getDiscountRate().doubleValue(),
                c.getMaxDiscountAmount() == null ? null : vnd(c.getMaxDiscountAmount()),
                duong(c.getBonusSessions()), duong(c.getBonusMonths()), duong(c.getBonusDays()),
                ngay(c.getStartsOn()), ngay(c.getEndsOn()),
                c.getMinOrderAmount() == null ? null : vnd(c.getMinOrderAmount()),
                gioiHanTong, c.getUsageLimitPerCustomer(),
                Boolean.TRUE.equals(c.getAllowBelowFloor()),
                Boolean.TRUE.equals(c.getIsActive()),
                sanPhamIds.isEmpty() ? null : sanPhamIds,
                daPhat, daDung,
                gioiHanTong == null ? null : Math.max(0, gioiHanTong - daDung));
    }

    private Map<Long, List<String>> sanPhamCuaDot(Long tenantId, List<Long> dotIds) {
        Map<Long, List<String>> ra = new HashMap<>();
        if (dotIds.isEmpty()) return ra;
        List<Object[]> rows = em.createQuery(
                        "select p.campaign.id, p.product.id from VoucherCampaignProduct p "
                        + "where p.tenant.id = :t and p.campaign.id in :ids order by p.product.id", Object[].class)
                .setParameter("t", tenantId).setParameter("ids", dotIds).getResultList();
        for (Object[] r : rows) {
            ra.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(str((Long) r[1]));
        }
        return ra;
    }

    private Map<Long, Long> demTheoDot(Long tenantId, String jpql) {
        Map<Long, Long> ra = new HashMap<>();
        for (Object[] r : em.createQuery(jpql, Object[].class).setParameter("t", tenantId).getResultList()) {
            ra.put((Long) r[0], (Long) r[1]);
        }
        return ra;
    }

    /* ════════════════════════ Mã lẻ ════════════════════════ */

    public record MaParams(int page, int pageSize, String dotId, String trangThai,
                           String khachHangId, String search) {}

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public VoucherViews.Paged<VoucherViews.MaVoucher> listMa(MaParams p) {
        Long tenantId = TenantContext.getCurrentTenantId();
        int page = Math.max(1, p.page());
        int size = Math.min(Math.max(1, p.pageSize()), 200);

        StringBuilder where = new StringBuilder("where v.tenant.id = :t");
        Map<String, Object> args = new HashMap<>();
        args.put("t", tenantId);
        if (trimToNull(p.dotId()) != null) {
            where.append(" and v.campaign.id = :dot");
            args.put("dot", parseId(p.dotId(), "đợt phát hành"));
        }
        if (trimToNull(p.khachHangId()) != null) {
            where.append(" and v.customer.id = :kh");
            args.put("kh", parseId(p.khachHangId(), "khách hàng"));
        }
        if (trimToNull(p.search()) != null) {
            where.append(" and upper(v.code) like :q");
            args.put("q", "%" + p.search().trim().toUpperCase(Locale.ROOT) + "%");
        }
        /* "Hết hạn" suy từ ngày của đợt nên lọc ở tầng Java, không có cột để lọc SQL. */
        String tt = trimToNull(p.trangThai());
        if (DA_DUNG.equals(tt)) where.append(" and v.status = 'used'");
        else if (THU_HOI.equals(tt)) where.append(" and v.status = 'revoked'");
        else if (CHUA_DUNG.equals(tt) || HET_HAN.equals(tt)) where.append(" and v.status = 'active'");

        var q = em.createQuery("select v from Voucher v " + where + " order by v.id desc", Voucher.class);
        args.forEach(q::setParameter);
        List<Voucher> tatCa = q.getResultList();

        LocalDate homNay = homNay();
        List<Voucher> loc = new ArrayList<>();
        for (Voucher v : tatCa) {
            if (tt != null) {
                String hien = trangThaiRa(v.getStatus(), v.getCampaign().getEndsOn(), homNay);
                if (!tt.equals(hien)) continue;
            }
            loc.add(v);
        }

        long total = loc.size();
        int totalPages = (int) Math.max(1, (total + size - 1) / size);
        int from = Math.min((page - 1) * size, loc.size());
        int to = Math.min(from + size, loc.size());

        List<VoucherViews.MaVoucher> items = new ArrayList<>();
        for (Voucher v : loc.subList(from, to)) items.add(maView(v, homNay));
        return new VoucherViews.Paged<>(items, page, size, total, totalPages);
    }

    VoucherViews.MaVoucher maView(Voucher v, LocalDate homNay) {
        VoucherCampaign c = v.getCampaign();
        return new VoucherViews.MaVoucher(
                str(v.getId()), v.getCode(),
                str(c.getId()), c.getCode(), c.getName(),
                v.getCustomer() == null ? null : str(v.getCustomer().getId()),
                v.getCustomer() == null ? null : v.getCustomer().getFullName(),
                trangThaiRa(v.getStatus(), c.getEndsOn(), homNay),
                iso(v.getIssuedAt()), iso(v.getUsedAt()), iso(v.getRevokedAt()),
                trimToNull(v.getRevokeReason()));
    }

    /* ════════════════════════ Chấm một mã ════════════════════════ */

    /** Kết quả chấm, kèm luôn thực thể để lệnh tiêu khỏi tra lại. */
    public record DanhGia(
            boolean hopLe, String lyDo,
            VoucherCampaign dot, Voucher ma,
            long tienGiam, Integer buoi, Integer thang, Integer ngay,
            boolean duoiGiaSan, boolean canDuyet) {}

    @Transactional(readOnly = true)
    @PreAuthorize(CHECK)
    public VoucherViews.KetQuaKiemMa kiemMa(VoucherCommands.KiemMaInput in) {
        Long tenantId = TenantContext.getCurrentTenantId();
        DanhGia d = danhGia(tenantId,
                in == null ? null : in.ma(),
                in == null ? null : in.khachHangId(),
                in == null ? null : in.sanPhamId(),
                in == null || in.soTien() == null ? 0L : in.soTien());

        return new VoucherViews.KetQuaKiemMa(
                d.hopLe(), d.lyDo(),
                d.dot() == null ? null : dotView(d.dot(), List.of(), 0, 0),
                d.ma() == null ? null : str(d.ma().getId()),
                d.tienGiam(), d.buoi(), d.thang(), d.ngay(),
                d.duoiGiaSan(), d.canDuyet());
    }

    /**
     * Chấm một mã: tồn tại chưa, còn hiệu lực không, áp cho đơn này được không,
     * và giảm bao nhiêu.
     *
     * Trả về lý do bằng tiếng Việt để màn hiện thẳng — mọi lý do từ chối đều là
     * chuyện người bán cần nói lại với khách, không phải lỗi kỹ thuật.
     */
    public DanhGia danhGia(Long tenantId, String maStr, String khachHangIdStr, String sanPhamIdStr, long soTien) {
        String ma = trimToNull(maStr);
        if (ma == null) return tuChoi(null, null, "Nhập mã voucher.");
        ma = ma.toUpperCase(Locale.ROOT);

        Voucher voucher = em.createQuery(
                        "select v from Voucher v join fetch v.campaign "
                        + "where v.tenant.id = :t and upper(v.code) = :ma", Voucher.class)
                .setParameter("t", tenantId).setParameter("ma", ma)
                .setMaxResults(1).getResultStream().findFirst().orElse(null);

        VoucherCampaign dot = voucher != null ? voucher.getCampaign()
                : em.createQuery("select c from VoucherCampaign c "
                                + "where c.tenant.id = :t and upper(c.code) = :ma and c.kind = 'shared'",
                        VoucherCampaign.class)
                .setParameter("t", tenantId).setParameter("ma", ma)
                .setMaxResults(1).getResultStream().findFirst().orElse(null);

        if (dot == null) return tuChoi(null, null, "Mã không tồn tại.");

        LocalDate homNay = homNay();
        if (!Boolean.TRUE.equals(dot.getIsActive())) return tuChoi(dot, voucher, "Đợt phát hành đang tạm dừng.");
        if (dot.getStartsOn().isAfter(homNay)) {
            return tuChoi(dot, voucher, "Chưa tới ngày áp dụng (từ " + ngay(dot.getStartsOn()) + ").");
        }
        if (dot.getEndsOn().isBefore(homNay)) return tuChoi(dot, voucher, "Mã đã hết hạn.");

        Long khachHangId = trimToNull(khachHangIdStr) == null ? null : parseId(khachHangIdStr, "khách hàng");
        if (voucher != null) {
            if ("used".equals(voucher.getStatus())) return tuChoi(dot, voucher, "Mã này đã dùng rồi.");
            if ("revoked".equals(voucher.getStatus())) return tuChoi(dot, voucher, "Mã này đã bị thu hồi.");
            if (voucher.getCustomer() != null
                    && (khachHangId == null || !voucher.getCustomer().getId().equals(khachHangId))) {
                return tuChoi(dot, voucher, "Mã phát riêng cho khách khác.");
            }
        }

        Long sanPhamId = trimToNull(sanPhamIdStr) == null ? null : parseId(sanPhamIdStr, "sản phẩm");
        if (sanPhamId != null && !apChoSanPham(tenantId, dot.getId(), sanPhamId)) {
            return tuChoi(dot, voucher, "Mã không áp cho sản phẩm này.");
        }

        if (dot.getMinOrderAmount() != null && soTien < vnd(dot.getMinOrderAmount())) {
            return tuChoi(dot, voucher, "Đơn tối thiểu " + vnd(dot.getMinOrderAmount()) + " đ.");
        }

        if (dot.getUsageLimitTotal() != null && demLuot(tenantId, dot.getId(), null) >= dot.getUsageLimitTotal()) {
            return tuChoi(dot, voucher, "Đợt đã hết lượt.");
        }
        if (dot.getUsageLimitPerCustomer() != null && khachHangId != null
                && demLuot(tenantId, dot.getId(), khachHangId) >= dot.getUsageLimitPerCustomer()) {
            return tuChoi(dot, voucher, "Khách đã dùng hết lượt của đợt này.");
        }

        long giam = tienGiam(dot.getBenefitKind(), dot.getDiscountAmount(), dot.getDiscountRate(),
                dot.getMaxDiscountAmount(), soTien);

        boolean duoiSan = false;
        if (sanPhamId != null && giam > 0) {
            Long san = giaSanCua(tenantId, sanPhamId);
            duoiSan = san != null && (soTien - giam) < san;
        }
        if (duoiSan && !Boolean.TRUE.equals(dot.getAllowBelowFloor())) {
            return tuChoi(dot, voucher, "Mức sau giảm xuống dưới giá sàn.");
        }

        return new DanhGia(true, null, dot, voucher, giam,
                duong(dot.getBonusSessions()), duong(dot.getBonusMonths()), duong(dot.getBonusDays()),
                duoiSan, duoiSan);
    }

    private static DanhGia tuChoi(VoucherCampaign dot, Voucher ma, String lyDo) {
        return new DanhGia(false, lyDo, dot, ma, 0, null, null, null, false, false);
    }

    private boolean apChoSanPham(Long tenantId, Long dotId, Long sanPhamId) {
        Long soDong = em.createQuery("select count(p) from VoucherCampaignProduct p "
                        + "where p.tenant.id = :t and p.campaign.id = :d", Long.class)
                .setParameter("t", tenantId).setParameter("d", dotId).getSingleResult();
        /* Không khai sản phẩm nào = áp cho mọi sản phẩm. */
        if (soDong == 0) return true;
        return !em.createQuery("select p.id from VoucherCampaignProduct p "
                        + "where p.tenant.id = :t and p.campaign.id = :d and p.product.id = :sp", Long.class)
                .setParameter("t", tenantId).setParameter("d", dotId).setParameter("sp", sanPhamId)
                .setMaxResults(1).getResultList().isEmpty();
    }

    long demLuot(Long tenantId, Long dotId, Long khachHangId) {
        String jpql = "select count(r) from VoucherRedemption r where r.tenant.id = :t and r.campaign.id = :d"
                + (khachHangId == null ? "" : " and r.customer.id = :kh");
        var q = em.createQuery(jpql, Long.class).setParameter("t", tenantId).setParameter("d", dotId);
        if (khachHangId != null) q.setParameter("kh", khachHangId);
        return q.getSingleResult();
    }

    /** Giá sàn của version đang hiệu lực; null = sản phẩm chưa đặt ngưỡng. */
    private Long giaSanCua(Long tenantId, Long sanPhamId) {
        List<java.math.BigDecimal> ds = em.createQuery(
                        "select v.floorPriceGross from ProductVersion v "
                        + "where v.tenant.id = :t and v.product.id = :p "
                        + "order by case when v.validTo is null then 0 else 1 end, v.versionNo desc",
                        java.math.BigDecimal.class)
                .setParameter("t", tenantId).setParameter("p", sanPhamId)
                .setMaxResults(1).getResultList();
        if (ds.isEmpty() || ds.get(0) == null) return null;
        return vnd(ds.get(0));
    }

    /** Dùng chung cho lệnh ghi: tra đợt trong tenant. */
    VoucherCampaign dot(Long tenantId, Long id) {
        return em.createQuery("select c from VoucherCampaign c where c.id = :id and c.tenant.id = :t",
                        VoucherCampaign.class)
                .setParameter("id", id).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy đợt phát hành."));
    }
}
