package vn.vfl.crm.service.hr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cài đặt Nhân sự của tenant, lưu ở {@code tenants.settings → hr}:
 * <ul>
 *   <li>Mức đóng bảo hiểm (P1) theo cấp: nhân viên 5.350.000 · quản lý 6.500.000 (mặc định).</li>
 *   <li>% hoa hồng bán hàng theo chức vụ (mặc định 0 — Giám đốc/CEO đặt).</li>
 *   <li>Đơn giá dạy theo hạng HLV (Junior / Senior / Master).</li>
 *   <li>Danh mục loại HLV + thẻ chuyên sâu cho Pro Skill.</li>
 * </ul>
 * Tỉ lệ đóng BH theo luật: doanh nghiệp 21,5% (BHXH 17,5 + BHYT 3 + BHTN 1), người lao động
 * 10,5% (8 + 1,5 + 1) — cố định, không cho sửa.
 *
 * <h3>Cơ chế lương 3P</h3>
 * Lương tổng (P1+P2) lưu ở compensation_terms. P1 = mức đóng BH theo chức vụ (CTV = 0, không
 * đóng BH; Quản lý CLB / Giám đốc / CEO = mức quản lý; còn lại = mức nhân viên). P2 = lương
 * tổng − P1 (không âm). P3 = hoa hồng bán + lương dạy lớp — tính theo tháng ở bảng lương.
 */
@Service
public class HrCaiDatService {

    public static final double TY_LE_DN = 21.5;
    public static final double TY_LE_NLD = 10.5;
    static final long MUC_BH_NV = 5_350_000L;
    static final long MUC_BH_QL = 6_500_000L;
    static final Set<String> VAI_TRO_QUAN_LY = Set.of("manager", "director", "ceo");
    static final List<String> HANG = List.of("Junior", "Senior", "Master");
    static final List<String> VAI_TRO_HOA_HONG =
            List.of("ctv", "staff", "coach", "leader", "accountant", "manager", "director", "ceo");

    /** Danh mục loại HLV mặc định (sửa được ở Cài đặt). Mã lưu trong Pro Skill. */
    static final List<NhanSuViews.LoaiHlv> LOAI_HLV_MAC_DINH = List.of(
            new NhanSuViews.LoaiHlv("group_fitness", "Group Fitness Instructor",
                    List.of("Yoga", "Zumba", "Body Combat", "Body Pump", "Spinning", "HIIT", "Dance")),
            new NhanSuViews.LoaiHlv("personal_trainer", "Personal Trainer",
                    List.of("Giảm mỡ", "Tăng cơ", "Sức mạnh", "Phục hồi chức năng", "Dinh dưỡng thể thao")),
            new NhanSuViews.LoaiHlv("wellness_coach", "Wellness Coach",
                    List.of("Giảm stress", "Giấc ngủ", "Dinh dưỡng", "Thiền")),
            new NhanSuViews.LoaiHlv("pilates_instructor", "Pilates Instructor",
                    List.of("Mat Pilates", "Reformer", "Pilates trị liệu")),
            new NhanSuViews.LoaiHlv("fitness_instructor", "Fitness Instructor",
                    List.of("Hướng dẫn máy", "Cardio", "Kỹ thuật cơ bản")),
            new NhanSuViews.LoaiHlv("corporate_wellness", "Corporate Wellness Coach",
                    List.of("Workshop doanh nghiệp", "Đánh giá sức khoẻ đội ngũ")));

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper objectMapper;
    private final NhanVienService nhanVien;
    private final AuditService audit;

    public HrCaiDatService(ObjectMapper objectMapper, NhanVienService nhanVien, AuditService audit) {
        this.objectMapper = objectMapper;
        this.nhanVien = nhanVien;
        this.audit = audit;
    }

    /** Cài đặt đang dùng (đọc trong transaction của lời gọi). */
    public NhanSuViews.CaiDatHr doc(Long tenantId, boolean suaDuoc) {
        JsonNode hr = hrNode(tenantId);
        Map<String, Double> hh = new LinkedHashMap<>();
        for (String r : VAI_TRO_HOA_HONG) {
            JsonNode v = hr.path("hoaHongTheoVaiTro").path(r);
            hh.put(r, v.isNumber() ? v.asDouble() : 0d);
        }
        Map<String, NhanSuViews.GiaTheoHang> gia = new LinkedHashMap<>();
        for (String h : HANG) {
            JsonNode g = hr.path("giaTheoHang").path(h);
            gia.put(h, new NhanSuViews.GiaTheoHang(
                    g.path("lop60").isNumber() ? g.path("lop60").asLong() : null,
                    g.path("sgt").isNumber() ? g.path("sgt").asLong() : null));
        }
        List<NhanSuViews.LoaiHlv> loai = new ArrayList<>();
        if (hr.path("loaiHlv").isArray()) {
            for (JsonNode n : hr.path("loaiHlv")) {
                String ma = n.path("ma").asText("");
                if (ma.isBlank()) continue;
                List<String> cs = new ArrayList<>();
                n.path("chuyenSau").forEach(x -> {
                    if (!x.asText("").isBlank()) cs.add(x.asText());
                });
                loai.add(new NhanSuViews.LoaiHlv(ma, n.path("ten").asText(ma), cs));
            }
        }
        return new NhanSuViews.CaiDatHr(
                hr.path("mucDongBhNhanVien").isNumber() ? hr.path("mucDongBhNhanVien").asLong() : MUC_BH_NV,
                hr.path("mucDongBhQuanLy").isNumber() ? hr.path("mucDongBhQuanLy").asLong() : MUC_BH_QL,
                TY_LE_DN, TY_LE_NLD, hh, gia, loai.isEmpty() ? LOAI_HLV_MAC_DINH : loai, suaDuoc);
    }

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.CaiDatHr xem() {
        NhanVienService.Ctx c = nhanVien.ctx();
        return doc(c.tenantId(), suaDuoc(c));
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.CaiDatHr luu(NhanSuViews.CaiDatHrInput in) {
        NhanVienService.Ctx c = nhanVien.ctx();
        if (!suaDuoc(c)) throw new ProblemException(403, "Bạn chưa có quyền sửa cài đặt Nhân sự (HR_SETTINGS).");
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        ProblemException.Errors err = new ProblemException.Errors();
        if (in.mucDongBhNhanVien() != null && (in.mucDongBhNhanVien() < 0 || in.mucDongBhNhanVien() > 1_000_000_000L)) {
            err.add("mucDongBhNhanVien", "Mức không hợp lệ.");
        }
        if (in.mucDongBhQuanLy() != null && (in.mucDongBhQuanLy() < 0 || in.mucDongBhQuanLy() > 1_000_000_000L)) {
            err.add("mucDongBhQuanLy", "Mức không hợp lệ.");
        }
        if (in.hoaHongTheoVaiTro() != null) {
            in.hoaHongTheoVaiTro().forEach((k, v) -> {
                if (!VAI_TRO_HOA_HONG.contains(k)) err.add("hoaHongTheoVaiTro." + k, "Chức vụ lạ.");
                else if (v == null || v < 0 || v > 100) err.add("hoaHongTheoVaiTro." + k, "Tỷ lệ phải trong 0–100.");
            });
        }
        if (in.giaTheoHang() != null) {
            in.giaTheoHang().forEach((k, v) -> {
                if (!HANG.contains(k)) err.add("giaTheoHang." + k, "Hạng lạ.");
                else if (v != null && ((v.lop60() != null && v.lop60() < 0) || (v.sgt() != null && v.sgt() < 0))) {
                    err.add("giaTheoHang." + k, "Đơn giá không âm.");
                }
            });
        }
        if (in.loaiHlv() != null) {
            Set<String> ma = new LinkedHashSet<>();
            for (int i = 0; i < in.loaiHlv().size(); i++) {
                NhanSuViews.LoaiHlv l = in.loaiHlv().get(i);
                if (l == null || l.ma() == null || !l.ma().matches("[a-z0-9_]{2,40}")) {
                    err.add("loaiHlv." + i + ".ma", "Mã 2–40 ký tự a-z, 0-9, _.");
                } else if (!ma.add(l.ma())) {
                    err.add("loaiHlv." + i + ".ma", "Mã trùng.");
                }
                if (l != null && (l.ten() == null || l.ten().isBlank() || l.ten().length() > 100)) {
                    err.add("loaiHlv." + i + ".ten", "Nhập tên (tối đa 100 ký tự).");
                }
            }
        }
        err.throwIfAny("Cài đặt chưa hợp lệ.");

        Tenant t = em.find(Tenant.class, c.tenantId());
        ObjectNode root = goc(t);
        ObjectNode hr = root.has("hr") && root.get("hr").isObject() ? (ObjectNode) root.get("hr") : root.putObject("hr");
        if (in.mucDongBhNhanVien() != null) hr.put("mucDongBhNhanVien", in.mucDongBhNhanVien());
        if (in.mucDongBhQuanLy() != null) hr.put("mucDongBhQuanLy", in.mucDongBhQuanLy());
        if (in.hoaHongTheoVaiTro() != null) {
            ObjectNode hh = hr.putObject("hoaHongTheoVaiTro");
            NhanSuViews.CaiDatHr cu = doc(c.tenantId(), true);
            cu.hoaHongTheoVaiTro().forEach(hh::put);
            in.hoaHongTheoVaiTro().forEach(hh::put);
        }
        if (in.giaTheoHang() != null) {
            ObjectNode g = hr.putObject("giaTheoHang");
            for (String h : HANG) {
                NhanSuViews.GiaTheoHang v = in.giaTheoHang().get(h);
                ObjectNode o = g.putObject(h);
                if (v != null && v.lop60() != null) o.put("lop60", v.lop60());
                if (v != null && v.sgt() != null) o.put("sgt", v.sgt());
            }
        }
        if (in.loaiHlv() != null) hr.set("loaiHlv", objectMapper.valueToTree(in.loaiHlv()));
        try {
            t.setSettings(objectMapper.writeValueAsString(root));
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được cài đặt", e);
        }
        audit.log("TenantSettings", t.getId(), "UPDATE_HR", null, in, null);
        em.flush();
        return doc(c.tenantId(), true);
    }

    static boolean suaDuoc(NhanVienService.Ctx c) {
        return c.co(MaQuyenSrs.HR_SETTINGS);
    }

    /* ─────────── Tính P1 / P2 / BH ─────────── */

    /** P1 = mức đóng BH theo chức vụ. CTV không đóng BH. */
    public static long p1(NhanSuViews.CaiDatHr cd, String vaiTro) {
        if ("ctv".equals(vaiTro)) return 0;
        return VAI_TRO_QUAN_LY.contains(vaiTro) ? cd.mucDongBhQuanLy() : cd.mucDongBhNhanVien();
    }

    public static long p2(long luongTong, long p1) {
        return luongTong > 0 ? Math.max(0, luongTong - p1) : 0;
    }

    public static long dnDong(long p1) {
        return Math.round(p1 * TY_LE_DN / 100d);
    }

    public static long nldDong(long p1) {
        return Math.round(p1 * TY_LE_NLD / 100d);
    }

    /* ─────────── JSON ─────────── */

    private JsonNode hrNode(Long tenantId) {
        Tenant t = em.find(Tenant.class, tenantId);
        return goc(t).path("hr");
    }

    private ObjectNode goc(Tenant t) {
        try {
            JsonNode n = t == null || t.getSettings() == null ? null : objectMapper.readTree(t.getSettings());
            return n != null && n.isObject() ? (ObjectNode) n : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }
}
