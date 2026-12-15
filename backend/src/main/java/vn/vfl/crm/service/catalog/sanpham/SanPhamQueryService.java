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
 * chục tới vài trăm mã. Nếu danh mục lớn lên hàng chục nghìn mã thì đây là chỗ
 * phải viết lại bằng SQL.
 *
 * Hệ thống chỉ bán một mức giá niêm yết (từ 26/09/2026): không còn giá sàn,
 * trần ưu đãi hay bộ lọc/đếm cảnh báo — ngừng bán lọc bằng {@code trangThai}.
 *
 * Danh mục là dữ liệu chung của tenant: không cắt theo CLB của người dùng.
 * Tham số {@code locationId} là "CLB đang xem" trên thanh trên cùng, và sản
 * phẩm không gắn CLB nào (bán mọi CLB) luôn được giữ lại.
 *
 * <p>{@code chiBanDuoc = true} (ô chọn gói khi lập hợp đồng): chỉ giữ sản phẩm có phiên bản khai được
 * dùng tại đúng CLB {@code locationId}. Sản phẩm chưa khai CLB nào chỉ còn khi tenant CHƯA bật chặn
 * sẵn sàng bán — lúc đó lưu vẫn được (vi phạm thành ghi chú); bật chặn thì lưu sẽ bị từ chối
 * (BRANCH_ACCESS_MISSING), nên không đưa ra cho chọn.
 */
@Service
public class SanPhamQueryService {

    /** Giá trị lọc {@code nhomPt=tat-ca}: mọi sản phẩm loại PT, có nhóm hay chưa. */
    static final String NHOM_PT_TAT_CA = "tat-ca";

    static final String READ = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_VIEW')";

    @PersistenceContext
    private EntityManager em;

    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.catalog.ProductReadinessService readiness;

    public record ListParams(int page, int pageSize, String search, String loai, String trangThai,
                             String loaiHinh, String nhomPt, String locationId, String locationIds,
                             String sort, boolean chiBanDuoc) {}

    /* ════════════════════════ Danh sách ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public SanPhamViews.Paged<SanPhamViews.SanPham> list(ListParams p) {
        int page = Math.max(1, p.page());
        int size = Math.min(Math.max(1, p.pageSize()), 200);

        List<SanPhamViews.SanPham> all = tatCa(null);

        Set<String> loai = tach(p.loai());
        Set<String> trangThai = tach(p.trangThai());
        Set<String> loaiHinh = tach(p.loaiHinh());
        Set<String> nhomPt = tach(p.nhomPt());
        Set<String> clbChon = tach(p.locationIds());
        String loc = trimToNull(p.locationId());
        String q = khongDau(trimToNull(p.search()));
        /* Gói chưa khai CLB nào: ô chọn hợp đồng chỉ đưa ra khi tenant chưa bật chặn. */
        boolean nhanChuaKhaiClb = !p.chiBanDuoc() || loc == null
                || TenantContext.getCurrentTenantId() == null
                || !readiness.dangChan(TenantContext.getCurrentTenantId());

        List<SanPhamViews.SanPham> loc2 = new ArrayList<>();
        for (SanPhamViews.SanPham sp : all) {
            if (!loai.isEmpty() && !loai.contains(sp.loai())) continue;
            if (!trangThai.isEmpty() && !trangThai.contains(sp.trangThai())) continue;
            /* Ô "Loại hình" của màn gom CẢ loại hình MBS lẫn nhóm gói PT (phản hồi 30/10: "mới lọc của MBS
               thôi") nên hai trục là HOẶC: chọn "Gym" + "PT 1 kèm 1" thì ra cả hai. Một sản phẩm không bao giờ
               vừa có loaiHinh vừa có nhomPt, nên VÀ sẽ luôn rỗng. `tat-ca` = mọi gói PT, kể cả gói chưa
               xếp nhóm. */
            if (!loaiHinh.isEmpty() || !nhomPt.isEmpty()) {
                boolean khopHinh = sp.loaiHinh() != null && loaiHinh.contains(sp.loaiHinh());
                boolean khopPt = "pt".equals(sp.loai())
                        && (nhomPt.contains(NHOM_PT_TAT_CA) || (sp.nhomPt() != null && nhomPt.contains(sp.nhomPt())));
                if (!khopHinh && !khopPt) continue;
            }
            if (!banTaiClb(sp, loc)) continue;
            if (!nhanChuaKhaiClb && (sp.locationIds() == null || sp.locationIds().isEmpty())) continue;
            if (!clbChon.isEmpty() && clbChon.stream().noneMatch(id -> banTaiClb(sp, id))) continue;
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
        }

        Map<String, SanPhamViews.TongQuanLoai> ra = new LinkedHashMap<>();
        theoLoai.forEach((k, v) -> ra.put(k, new SanPhamViews.TongQuanLoai(v[0], v[1])));
        return new SanPhamViews.TongQuanSanPham(tong, dangBan, ra, km.size());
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
                + "to_char(k.starts_on,'YYYY-MM-DD'), to_char(k.ends_on,'YYYY-MM-DD'), k.is_active, "
                + "k.gift_months, k.gift_sessions, k.gift_item, k.gift_days "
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
                    loaiGiamRa(s(r[3])),
                    dec(r[4]),
                    s(r[5]), s(r[6]),
                    sp.isEmpty() ? null : sp,
                    Boolean.TRUE.equals(r[7]),
                    r[8] == null ? 0 : ((Number) r[8]).intValue(),
                    r[9] == null ? 0 : ((Number) r[9]).intValue(),
                    s(r[10]),
                    r[11] == null ? 0 : ((Number) r[11]).intValue()));
        }
        return ra;
    }

    /** percent → phan-tram, amount → so-tien, gift → tang-kem (V48). */
    static String loaiGiamRa(String kind) {
        return "percent".equals(kind) ? "phan-tram" : "gift".equals(kind) ? "tang-kem" : "so-tien";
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

    /** Khuyến mãi còn hiệu lực hôm nay (giờ Việt Nam) — dùng để đếm số chương trình đang chạy. */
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
                + "v.id, v.list_price_gross, v.tax_rate, "
                + "v.duration_months, v.duration_days, v.max_participants, v.purchase_limit_per_customer, "
                + "(v.valid_from is null or v.valid_from <= now()) and (v.valid_to is null or v.valid_to > now()) as con_hieu_luc, "
                + "p.requires_contract, v.status, v.trial_service, v.trial_mode, v.trial_units, v.trial_days, "
                + "v.trial_day_basis, v.trial_valid_days, "
                + "d.id, d.version_no, d.list_price_gross, d.tax_rate, "
                + "to_char(d.valid_from at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD'), p.service_fee_kind, "
                + "v.activation_payment_ratio, v.activation_min_amount "
                + "from products p join lateral ("
                /* Phiên bản ĐANG ÁP DỤNG: cửa sổ chứa bây giờ trước, rồi bản chưa đóng, rồi mới
                   nhất. Bản Nháp (hiệu lực từ ngày sau, PRD-02) không bao giờ là bản đang áp dụng
                   — nó hiện riêng ở cột d.*. */
                + "  select vv.* from product_versions vv "
                /* Nháp = status 'draft' VÀ chưa tới ngày. Không dựa riêng vào valid_from <= now():
                   now() là giờ BẮT ĐẦU transaction, nên bản vừa tạo trong cùng lệnh (valid_from lấy
                   giờ Java) sẽ trông như ở tương lai. */
                + "  where vv.tenant_id = p.tenant_id and vv.product_id = p.id "
                + "    and (vv.status <> 'draft' or vv.valid_from <= now()) "
                + "  order by (vv.valid_to is null or vv.valid_to > now()) desc, vv.version_no desc limit 1) v on true "
                + "left join lateral ("
                + "  select dd.* from product_versions dd "
                + "  where dd.tenant_id = p.tenant_id and dd.product_id = p.id "
                + "    and dd.status = 'draft' and dd.valid_from > now() "
                + "  order by dd.version_no desc limit 1) d on true "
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
                    tyLe(dec(r[11])),
                    loaiHinhRa(s(r[5])),
                    nhomPtRa(s(r[6])),
                    duong(intg(r[12])),
                    duong(intg(r[13])),
                    duong(buoi.get(versionId)),
                    duong(intg(r[14]) != null && intg(r[14]) > 1 ? intg(r[14]) : null),
                    duong(intg(r[15])),
                    /* So sánh làm TRONG SQL, không mang timestamp về Java rồi đoán kiểu.
                       Bản đầu kiểm `instanceof java.sql.Timestamp` và trả true khi không khớp
                       — fail-open, nên gói đã hết hạn vẫn báo còn hiệu lực. Hibernate trả
                       timestamptz của native query dưới kiểu nào là chuyện của nó; điều kiện
                       này thì không phụ thuộc vào đó. */
                    Boolean.TRUE.equals(r[16]),
                    ds.stream().map(x -> x[0]).toList(),
                    ds.stream().map(x -> x[1]).toList(),
                    Boolean.TRUE.equals(r[7]) ? DANG_BAN : NGUNG_BAN,
                    s(r[8]),
                    Boolean.TRUE.equals(r[17]),
                    trangThaiPhienBanRa(s(r[18])),
                    ve(s(r[19]), s(r[20]), intg(r[21]), intg(r[22]), s(r[23]), intg(r[24])),
                    r[25] == null ? null : new SanPhamViews.PhienBanNhap(
                            str(lng(r[25])), intg(r[26]), vnd(dec(r[27])), tyLe(dec(r[28])), s(r[29])),
                    phiDungRa(s(r[30])),
                    r[31] == null ? 100 : dec(r[31]).multiply(java.math.BigDecimal.valueOf(100))
                            .setScale(0, java.math.RoundingMode.HALF_UP).intValue(),
                    r[32] == null ? null : vnd(dec(r[32]))));
        }
        return ra;
    }

    static SanPhamViews.VeTraiNghiem ve(String dichVu, String mode, Integer soBuoi, Integer soNgay,
                                        String basis, Integer hanDung) {
        if (dichVu == null) return null;
        return new SanPhamViews.VeTraiNghiem(dichVu, cachTinhRa(mode), soBuoi, soNgay, tinhTuRa(basis), hanDung);
    }

    /** PRD-02: lịch sử phiên bản giá của một sản phẩm, mới nhất trước. */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<SanPhamViews.PhienBan> lichSuPhienBan(String id) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long productId = parseId(id, "sản phẩm");
        chiTiet(productId);
        Query qr = em.createNativeQuery(
                        "select v.id, v.version_no, v.list_price_gross, v.tax_rate, v.duration_months, v.duration_days, "
                        + "to_char(v.valid_from at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD HH24:MI'), "
                        + "to_char(v.valid_to at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD HH24:MI'), "
                        + "case when v.status = 'draft' and v.valid_from > now() then 'draft' "
                        + "     when v.valid_to is not null and v.valid_to <= now() then 'expired' else 'active' end, "
                        + "(select count(*) from order_items oi where oi.tenant_id = v.tenant_id and oi.product_version_id = v.id), "
                        + "v.trial_service, v.trial_mode, v.trial_units, v.trial_days, v.trial_day_basis, v.trial_valid_days "
                        + "from product_versions v where v.tenant_id = :t and v.product_id = :p "
                        + "order by v.version_no desc")
                .setParameter("t", tenantId).setParameter("p", productId);
        List<SanPhamViews.PhienBan> ra = new ArrayList<>();
        for (Object[] r : rows(qr)) {
            ra.add(new SanPhamViews.PhienBan(
                    str(lng(r[0])), intg(r[1]), vnd(dec(r[2])), tyLe(dec(r[3])),
                    duong(intg(r[4])), duong(intg(r[5])), s(r[6]), s(r[7]),
                    trangThaiPhienBanRa(s(r[8])), ((Number) r[9]).longValue(),
                    ve(s(r[10]), s(r[11]), intg(r[12]), intg(r[13]), s(r[14]), intg(r[15]))));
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

    /** Số buổi = tổng quyền lợi có giới hạn của PT / lớp ('sessions' là giá trị cũ trước V43). */
    private Map<Long, Integer> soBuoiCuaVersion(Long tenantId, List<Long> versionIds) {
        Map<Long, Integer> ra = new HashMap<>();
        if (versionIds.isEmpty()) return ra;
        Query qr = em.createNativeQuery(
                        "select b.product_version_id, sum(b.total_units) from plan_benefits b "
                        + "where b.tenant_id = :t and b.usage_kind in ('pt', 'class', 'sessions') "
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
