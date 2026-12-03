package vn.vfl.crm.service.thamso;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.TenantRepository;

import java.math.BigDecimal;

/**
 * Tham số tiền của đợt C (SRS mục 9), đọc từ {@code tenants.settings.thamSo}.
 *
 * <h2>Vì sao ở settings của công ty, không phải bảng riêng</h2>
 *
 * RV-T25 ghi cấp áp dụng "Vai trò / Công ty", RV-T26b ghi "Công ty": một bộ giá trị cho cả công ty,
 * phân theo vai trò Sale / Quản lý CLB. {@code tenants.settings} đã là nơi chứa cấu hình công ty
 * ({@code settings.contract} cho mẫu in hợp đồng, {@code settings.productReadiness}), và màn quản
 * trị đã sửa được nó qua {@code TenantSettingsService}. Một bảng tham số riêng là thêm một nguồn
 * sự thật mà chưa có màn nào quản.
 *
 * <p>Thiếu khoá hoặc giá trị hỏng thì dùng mặc định SRS — KHÔNG ném lỗi: tham số thiếu không được
 * làm đứng việc thu tiền. Mỗi lần dùng mặc định vì giá trị hỏng thì ghi cảnh báo.
 *
 * <pre>
 * tenants.settings = {
 *   "thamSo": {
 *     "giamGiaTay": { "tuApToiDa": 0.30, "tranTong": 0.30 },   // see {@link #hanMucGiam}
 *     "hoanTien":   { "nguongBanDieuHanh": 2000000 }                                // RV-T26b
 *   }
 * }
 * </pre>
 *
 * Do giám sát đợt C sở hữu (file dùng chung): tác nhân chỉ ĐỌC, không sửa.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ThamSoTien {

    /** Default self-apply limit: total discount (line + promotions + voucher + manual) anyone may apply without approval. */
    public static final BigDecimal MAC_DINH_TU_AP = new BigDecimal("0.30");
    /**
     * Default hard ceiling of the total discount; above the self-apply limit and up to here needs
     * approval. Equal to the self-apply default, so nothing goes past 30% until the company raises it.
     */
    public static final BigDecimal MAC_DINH_TRAN = new BigDecimal("0.30");
    /** RV-T26 (b) Hoàn tiền TRÊN mức này cần thêm Ban điều hành duyệt (PAY-09: "trên 2.000.000đ"). */
    public static final BigDecimal MAC_DINH_NGUONG_HOAN = new BigDecimal("2000000");

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    /**
     * Discount limits of the company, as ratios 0..1 of the list-price total.
     *
     * @param tuApToiDa total discount anyone (Sale included) applies without approval
     * @param tranTong  hard ceiling of the total discount; nobody exceeds it, even with approval
     */
    public record HanMucGiam(BigDecimal tuApToiDa, BigDecimal tranTong) {
    }

    /** Limits for the tenant; a missing or broken key falls back to the default. tuApToiDa never exceeds tranTong. */
    @Transactional(readOnly = true)
    public HanMucGiam hanMucGiam(Long tenantId) {
        JsonNode n = thamSo(tenantId).path("giamGiaTay");
        BigDecimal tran = tyLe(n, "tranTong", MAC_DINH_TRAN, tenantId);
        BigDecimal tuAp = tyLe(n, "tuApToiDa", MAC_DINH_TU_AP, tenantId).min(tran);
        return new HanMucGiam(tuAp, tran);
    }

    /**
     * Writes both limits into {@code settings.thamSo.giamGiaTay}, keeping every other setting. The
     * caller validates the values and checks permission.
     */
    @Transactional
    public HanMucGiam saveDiscountLimits(Long tenantId, BigDecimal tuApToiDa, BigDecimal tranTong) {
        var tenant = tenantRepository.findById(tenantId).orElseThrow();
        com.fasterxml.jackson.databind.node.ObjectNode root;
        try {
            String s = tenant.getSettings();
            JsonNode doc = s == null || s.isBlank() ? null : objectMapper.readTree(s);
            root = doc instanceof com.fasterxml.jackson.databind.node.ObjectNode o ? o : objectMapper.createObjectNode();
        } catch (Exception e) {
            throw new IllegalStateException("Tenant " + tenantId + ": settings is not valid JSON", e);
        }
        var limits = child(child(root, "thamSo"), "giamGiaTay");
        limits.put("tuApToiDa", tuApToiDa);
        limits.put("tranTong", tranTong);
        // Per-role keys of the old rule (RV-T25) are no longer read.
        limits.remove("saleToiDa");
        limits.remove("quanLyToiDa");
        tenant.setSettings(root.toString());
        tenantRepository.save(tenant);
        return new HanMucGiam(tuApToiDa, tranTong);
    }

    /** Số tiền hoàn lớn hơn giá trị này thì cần Ban điều hành duyệt sau Kế toán trưởng. */
    @Transactional(readOnly = true)
    public BigDecimal nguongHoanCanBanDieuHanh(Long tenantId) {
        JsonNode v = thamSo(tenantId).path("hoanTien").path("nguongBanDieuHanh");
        if (v.isNumber() && v.decimalValue().signum() >= 0) return v.decimalValue();
        if (!v.isMissingNode() && !v.isNull()) {
            log.warn("Tenant {}: thamSo.hoanTien.nguongBanDieuHanh không hợp lệ ({}), dùng mặc định {}",
                    tenantId, v, MAC_DINH_NGUONG_HOAN);
        }
        return MAC_DINH_NGUONG_HOAN;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode child(
            com.fasterxml.jackson.databind.node.ObjectNode parent, String key) {
        if (parent.get(key) instanceof com.fasterxml.jackson.databind.node.ObjectNode o) return o;
        return parent.putObject(key);
    }

    private JsonNode thamSo(Long tenantId) {
        if (tenantId == null) return objectMapper.createObjectNode();
        String s = tenantRepository.findById(tenantId).map(t -> t.getSettings()).orElse(null);
        if (s == null || s.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(s).path("thamSo");
        } catch (Exception e) {
            log.warn("Tenant {}: settings không đọc được, dùng tham số mặc định SRS", tenantId);
            return objectMapper.createObjectNode();
        }
    }

    private static BigDecimal tyLe(JsonNode n, String khoa, BigDecimal macDinh, Long tenantId) {
        JsonNode v = n.path(khoa);
        if (v.isNumber()) {
            BigDecimal d = v.decimalValue();
            if (d.signum() >= 0 && d.compareTo(BigDecimal.ONE) <= 0) return d;
        }
        if (!v.isMissingNode() && !v.isNull()) {
            log.warn("Tenant {}: thamSo.giamGiaTay.{} không hợp lệ ({}), dùng mặc định {}", tenantId, khoa, v, macDinh);
        }
        return macDinh;
    }
}
