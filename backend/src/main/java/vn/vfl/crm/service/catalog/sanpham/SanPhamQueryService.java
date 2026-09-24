package vn.vfl.crm.service.catalog.sanpham;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static vn.vfl.crm.service.catalog.sanpham.SanPhamFlow.*;

/**
 * Các API đọc của màn Sản phẩm (GET /api/v1/san-pham/...).
 *
 * Một dòng màn hình = một {@code products} GỘP với version đang hiệu lực của
 * nó (valid_to NULL, version_no lớn nhất). Quyền lợi và phạm vi CLB nạp theo lô
 * cho các version của trang.
 *
 * Lọc/sắp xếp/phân trang làm trong bộ nhớ chứ không bằng SQL: danh mục là vài
 * chục tới vài trăm mã, và ba trong bốn bộ lọc ("cảnh báo") phải chấm điểm từng
 * dòng theo khuyến mãi đang chạy — viết bằng SQL sẽ nhân đôi luật với
 * {@link SanPhamFlow#canhBaoCua}. Nếu danh mục lớn lên hàng chục nghìn mã thì
 * đây là chỗ phải viết lại bằng SQL.
 *
 * Danh mục là dữ liệu chung của tenant: không cắt theo CLB của người dùng.
 * Tham số {@code locationId} là "CLB đang xem" trên thanh trên cùng, và sản
 * phẩm không gắn CLB nào (bán mọi CLB) luôn được giữ lại.
 */
@Service
public class SanPhamQueryService {

    static final String READ = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_VIEW')";

    @PersistenceContext
    private EntityManager em;

    public record ListParams(int page, int pageSize, String search, String loai, String trangThai,
                             String loaiHinh, String nhomPt, String locationId, String locationIds,
                             String canhBao, String sort) {}

    /* ════════════════════════ Danh sách ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public SanPhamViews.Paged<SanPhamViews.SanPham> list(ListParams p) {
        int page = Math.max(1, p.page());
        int size = Math.min(Math.max(1, p.pageSize()), 200);

        List<SanPhamViews.SanPham> all = tatCa(null);
        List<KmDangChay> km = kmDangChay();

        Set<String> loai = tach(p.loai());
        Set<String> trangThai = tach(p.trangThai());
        Set<String> loaiHinh = tach(p.loaiHinh());
        Set<String> nhomPt = tach(p.nhomPt());
        Set<String> clbChon = tach(p.locationIds());
        String loc = trimToNull(p.locationId());
        String q = khongDau(trimToNull(p.search()));
        String canhBao = trimToNull(p.canhBao());

        List<SanPhamViews.SanPham> loc2 = new ArrayList<>();
        for (SanPhamViews.SanPham sp : all) {
            if (!loai.isEmpty() && !loai.contains(sp.loai())) continue;
            if (!trangThai.isEmpty() && !trangThai.contains(sp.trangThai())) continue;
            if (!loaiHinh.isEmpty() && (sp.loaiHinh() == null || !loaiHinh.contains(sp.loaiHinh()))) continue;
            if (!nhomPt.isEmpty() && (sp.nhomPt() == null || !nhomPt.contains(sp.nhomPt()))) continue;
            if (!banTaiClb(sp, loc)) continue;
            if (!clbChon.isEmpty() && clbChon.stream().noneMatch(id -> banTaiClb(sp, id))) continue;
            if (canhBao != null && !canhBaoCua(sp, km).contains(canhBao)) continue;
            if (!q.isEmpty() && !khop(sp, q)) continue;
            loc2.add(sp);
        }

        loc2.sort(thuTu(p.sort()));

        long total = loc2.size();
        int totalPages = (int) Math.max(1, (total + size - 1) / size);
        int from = Math.min((page - 1) * size, loc2.size());
        int to = Math.min(from + size, loc2.size());
        return new SanPhamViews.Paged<>(List.copyOf(loc2.subList(from, to)), page, size, total, totalPages);
    }

    /* ════════════════════════ Tổng quan ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public SanPhamViews.TongQuanSanPham tongQuan(String locationId, String search) {
        List<KmDangChay> km = kmDangChay();
        String loc = trimToNull(locationId);
        String q = khongDau(trimToNull(search));

        Map<String, long[]> theoLoai = new LinkedHashMap<>();
        for (String l : LOAI_ORDER) theoLoai.put(l, new long[] {0, 0});
        Map<String, Long> canhBao = new LinkedHashMap<>();
        for (String c : CANH_BAO_ORDER) canhBao.put(c, 0L);

        long tong = 0;
        long dangBan = 0;
        for (SanPhamViews.SanPham sp : tatCa(null)) {
            if (!banTaiClb(sp, loc)) continue;
            if (!q.isEmpty() && !khop(sp, q)) continue;
            tong++;
            long[] o = theoLoai.computeIfAbsent(sp.loai(), k -> new long[] {0, 0});
            o[0]++;
            if (DANG_BAN.equals(sp.trangThai())) {
                o[1]++;
                dangBan++;
            }
            for (String c : canhBaoCua(sp, km)) canhBao.merge(c, 1L, Long::sum);
        }

        Map<String, SanPhamViews.TongQuanLoai> ra = new LinkedHashMap<>();
        theoLoai.forEach((k, v) -> ra.put(k, new SanPhamViews.TongQuanLoai(v[0], v[1])));
        return new SanPhamViews.TongQuanSanPham(tong, dangBan, ra, canhBao, km.size());
    }

    /* ════════════════════════ Chi tiết ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public SanPhamViews.SanPham detail(String id) {
        return chiTiet(parseId(id, "sản phẩm"));
    }

    /** Dùng lại cho các lệnh ghi: trả đúng hình dạng màn đang cầm. */
    public SanPhamViews.SanPham chiTiet(Long productId) {
        List<SanPhamViews.SanPham> ra = tatCa(productId);
        if (ra.isEmpty()) throw ProblemException.notFound("Không tìm thấy sản phẩm.");
        return ra.get(0);
    }

    /* ════════════════════════ Khuyến mãi ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<SanPhamViews.KhuyenMai> khuyenMai() {
        return khuyenMaiViews(null);
    }

    public List<SanPhamViews.KhuyenMai> khuyenMaiViews(Long chiMotId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        StringBuilder sql = new StringBuilder(
                "select k.id, k.code, k.name, k.discount_kind, k.discount_value, "
                + "to_char(k.starts_on,'YYYY-MM-DD'), to_char(k.ends_on,'YYYY-MM-DD'), k.is_active "
                + "from promotions k where k.tenant_id = :t");
        if (chiMotId != null) sql.append(" and k.id = :id");
        sql.append(" order by k.starts_on desc, k.id desc");

        Query qr = em.createNativeQuery(sql.toString()).setParameter("t", tenantId);
        if (chiMotId != null) qr.setParameter("id", chiMotId);

        List<Object[]> rows = rows(qr);
        List<Long> ids = rows.stream().map(r -> lng(r[0])).toList();
        Map<Long, List<String>> sanPham = sanPhamCuaKm(tenantId, ids);

        List<SanPhamViews.KhuyenMai> ra = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long id = lng(r[0]);
            List<String> sp = sanPham.getOrDefault(id, List.of());
            ra.add(new SanPhamViews.KhuyenMai(
                    str(id), s(r[1]), s(r[2]),
                    "percent".equals(s(r[3])) ? "phan-tram" : "so-tien",
                    dec(r[4]),
                    s(r[5]), s(r[6]),
                    sp.isEmpty() ? null : sp,
                    Boolean.TRUE.equals(r[7])));
        }
        return ra;
    }

    private Map<Long, List<String>> sanPhamCuaKm(Long tenantId, List<Long> kmIds) {
        Map<Long, List<String>> ra = new HashMap<>();
        if (kmIds.isEmpty()) return ra;
        Query qr = em.createNativeQuery(
                        "select pp.promotion_id, pp.product_id from promotion_products pp "
                        + "where pp.tenant_id = :t and pp.promotion_id in (:ids) order by pp.product_id")
                .setParameter("t", tenantId)
                .setParameter("ids", kmIds);
        for (Object[] r : rows(qr)) {
            ra.computeIfAbsent(lng(r[0]), k -> new ArrayList<>()).add(str(lng(r[1])));
        }
        return ra;
    }

    /** Khuyến mãi còn hiệu lực hôm nay (giờ Việt Nam) — dùng để chấm cảnh báo. */
    public List<KmDangChay> kmDangChay() {
        Long tenantId = TenantContext.getCurrentTenantId();
        Query qr = em.createNativeQuery(
                        "select k.id, k.discount_kind, k.discount_value from promotions k "
                        + "where k.tenant_id = :t and k.is_active "
                        + "and k.starts_on <= (now() at time zone 'Asia/Ho_Chi_Minh')::date "
                        + "and k.ends_on >= (now() at time zone 'Asia/Ho_Chi_Minh')::date")
                .setParameter("t", tenantId);
        List<Object[]> rows = rows(qr);
        List<Long> ids = rows.stream().map(r -> lng(r[0])).toList();

        Map<Long, Set<Long>> ap = new HashMap<>();
        if (!ids.isEmpty()) {
            Query q2 = em.createNativeQuery(
                            "select pp.promotion_id, pp.product_id from promotion_products pp "
                            + "where pp.tenant_id = :t and pp.promotion_id in (:ids)")
                    .setParameter("t", tenantId)
                    .setParameter("ids", ids);
            for (Object[] r : rows(q2)) {
                ap.computeIfAbsent(lng(r[0]), k -> new HashSet<>()).add(lng(r[1]));
            }
        }

        List<KmDangChay> ra = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long id = lng(r[0]);
            ra.add(new KmDangChay(id, s(r[1]), dec(r[2]), ap.getOrDefault(id, Set.of())));
        }
        return ra;
    }

    /* ════════════════════════ Nạp dữ liệu ════════════════════════ */

    /**
     * Sản phẩm + version đang hiệu lực. {@code chiMotId} null = cả danh mục.
     *
     * "Đang hiệu lực" = version chưa đóng (valid_to NULL) có version_no lớn
     * nhất; sản phẩm đã đóng hết version thì lấy version mới nhất, để hàng ngừng
     * bán vẫn hiện được giá cuối cùng của nó.
     */
    private List<SanPhamViews.SanPham> tatCa(Long chiMotId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        StringBuilder sql = new StringBuilder(
                "select p.id, p.code, p.name, p.product_type, p.description, p.training_mode, p.pt_group, "
                + "p.is_active, to_char(p.created_at at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD'), "
                + "v.id, v.list_price_gross, v.floor_price_gross, v.tax_rate, v.max_discount_rate, "
                + "v.duration_months, v.duration_days, v.max_participants, v.purchase_limit_per_customer, "
                + "(v.valid_from is null or v.valid_from <= now()) and (v.valid_to is null or v.valid_to > now()) as con_hieu_luc "
                + "from products p join lateral ("
                + "  select vv.* from product_versions vv "
                + "  where vv.tenant_id = p.tenant_id and vv.product_id = p.id "
                + "  order by (vv.valid_to is null) desc, vv.version_no desc limit 1) v on true "
                + "where p.tenant_id = :t");
        if (chiMotId != null) sql.append(" and p.id = :id");

        Query qr = em.createNativeQuery(sql.toString()).setParameter("t", tenantId);
        if (chiMotId != null) qr.setParameter("id", chiMotId);
        List<Object[]> rows = rows(qr);
        if (rows.isEmpty()) return List.of();

        List<Long> versionIds = rows.stream().map(r -> lng(r[9])).toList();
        Map<Long, List<String[]>> clb = clbCuaVersion(tenantId, versionIds);
        Map<Long, Integer> buoi = soBuoiCuaVersion(tenantId, versionIds);

        List<SanPhamViews.SanPham> ra = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long versionId = lng(r[9]);
            List<String[]> ds = clb.getOrDefault(versionId, List.of());
            ra.add(new SanPhamViews.SanPham(
                    str(lng(r[0])),
                    str(versionId),
                    s(r[1]),
                    s(r[2]),
                    loaiCuaProductType(s(r[3])),
                    s(r[4]),
                    vnd(dec(r[10])),
                    vnd(dec(r[11])),
                    tyLe(dec(r[12])),
                    tyLe(dec(r[13])),
                    loaiHinhRa(s(r[5])),
                    nhomPtRa(s(r[6])),
                    duong(intg(r[14])),
                    duong(intg(r[15])),
                    duong(buoi.get(versionId)),
                    duong(intg(r[16]) != null && intg(r[16]) > 1 ? intg(r[16]) : null),
                    duong(intg(r[17])),
                    /* So sánh làm TRONG SQL, không mang timestamp về Java rồi đoán kiểu.
                       Bản đầu kiểm `instanceof java.sql.Timestamp` và trả true khi không khớp
                       — fail-open, nên gói đã hết hạn vẫn báo còn hiệu lực. Hibernate trả
                       timestamptz của native query dưới kiểu nào là chuyện của nó; điều kiện
                       này thì không phụ thuộc vào đó. */
                    Boolean.TRUE.equals(r[18]),
                    ds.stream().map(x -> x[0]).toList(),
                    ds.stream().map(x -> x[1]).toList(),
                    Boolean.TRUE.equals(r[7]) ? DANG_BAN : NGUNG_BAN,
                    s(r[8])));
        }
        return ra;
    }

    private Map<Long, List<String[]>> clbCuaVersion(Long tenantId, List<Long> versionIds) {
        Map<Long, List<String[]>> ra = new HashMap<>();
        if (versionIds.isEmpty()) return ra;
        Query qr = em.createNativeQuery(
                        "select a.product_version_id, b.id, b.name from plan_branch_access a "
                        + "join branches b on b.id = a.branch_id "
                        + "where a.tenant_id = :t and a.product_version_id in (:ids) order by b.name")
                .setParameter("t", tenantId)
                .setParameter("ids", versionIds);
        for (Object[] r : rows(qr)) {
            ra.computeIfAbsent(lng(r[0]), k -> new ArrayList<>())
                    .add(new String[] {str(lng(r[1])), s(r[2])});
        }
        return ra;
    }

    /** Số buổi = tổng quyền lợi tính theo buổi (usage_kind = 'sessions'). */
    private Map<Long, Integer> soBuoiCuaVersion(Long tenantId, List<Long> versionIds) {
        Map<Long, Integer> ra = new HashMap<>();
        if (versionIds.isEmpty()) return ra;
        Query qr = em.createNativeQuery(
                        "select b.product_version_id, sum(b.total_units) from plan_benefits b "
                        + "where b.tenant_id = :t and b.usage_kind = 'sessions' "
                        + "and b.total_units is not null and b.product_version_id in (:ids) "
                        + "group by b.product_version_id")
                .setParameter("t", tenantId)
                .setParameter("ids", versionIds);
        for (Object[] r : rows(qr)) {
            ra.put(lng(r[0]), ((Number) r[1]).intValue());
        }
        return ra;
    }

    /* ════════════════════════ Lọc & sắp xếp ════════════════════════ */

    /** Sản phẩm không gắn CLB nào là hàng bán mọi CLB — lọc theo CLB vẫn giữ. */
    private static boolean banTaiClb(SanPhamViews.SanPham sp, String locationId) {
        return locationId == null || sp.locationIds() == null || sp.locationIds().isEmpty()
                || sp.locationIds().contains(locationId);
    }

    private static boolean khop(SanPhamViews.SanPham sp, String q) {
        return khongDau(sp.ten()).contains(q)
                || khongDau(sp.maSanPham()).contains(q)
                || khongDau(sp.moTa()).contains(q);
    }

    private static Set<String> tach(String csv) {
        String v = trimToNull(csv);
        if (v == null) return Set.of();
        Set<String> ra = new HashSet<>();
        for (String s : v.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) ra.add(t);
        }
        return ra;
    }

    private static Comparator<SanPhamViews.SanPham> thuTu(String sort) {
        Collator vi = Collator.getInstance(Locale.forLanguageTag("vi-VN"));
        Comparator<SanPhamViews.SanPham> theoTen = (a, b) -> vi.compare(a.ten(), b.ten());
        return switch (sort == null ? "" : sort) {
            case "ten" -> theoTen;
            case "-ten" -> theoTen.reversed();
            case "gia" -> Comparator.comparingLong(SanPhamViews.SanPham::giaNiemYet);
            case "-gia" -> Comparator.comparingLong(SanPhamViews.SanPham::giaNiemYet).reversed();
            case "-moi" -> Comparator.comparing(SanPhamViews.SanPham::ngayTao,
                    Comparator.nullsLast(Comparator.reverseOrder()));
            /* Mặc định: nhóm theo loại thẻ như bảng giá, trong nhóm thì rẻ trước. */
            default -> Comparator
                    .comparingInt((SanPhamViews.SanPham sp) -> {
                        int i = LOAI_ORDER.indexOf(sp.loai());
                        return i < 0 ? LOAI_ORDER.size() : i;
                    })
                    .thenComparingLong(SanPhamViews.SanPham::giaNiemYet);
        };
    }

    /* ════════════════════════ Đọc kiểu từ native query ════════════════════════ */

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query q) {
        return (List<Object[]>) q.getResultList();
    }

    static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    static Integer intg(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }

    static BigDecimal dec(Object o) {
        if (o == null) return null;
        return o instanceof BigDecimal b ? b : BigDecimal.valueOf(((Number) o).doubleValue());
    }

    static String s(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
