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
 *     "giamGiaTay": { "saleToiDa": 0.05, "quanLyToiDa": 0.15, "tranTong": 0.30 },   // RV-T25 a/b/c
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

    /** RV-T25 (a) Sale tự giảm tối đa. */
    public static final BigDecimal MAC_DINH_SALE = new BigDecimal("0.05");
    /** RV-T25 (b) Quản lý CLB tự giảm / duyệt tối đa. */
    public static final BigDecimal MAC_DINH_QUAN_LY = new BigDecimal("0.15");
    /** RV-T25 (c) Trần tổng mọi khoản giảm (khuyến mại + voucher + giảm tay). */
    public static final BigDecimal MAC_DINH_TRAN = new BigDecimal("0.30");
    /** RV-T26 (b) Hoàn tiền TRÊN mức này cần thêm Ban điều hành duyệt (PAY-09: "trên 2.000.000đ"). */
    public static final BigDecimal MAC_DINH_NGUONG_HOAN = new BigDecimal("2000000");

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    /** Hạn mức giảm tay theo vai trò, dạng tỷ lệ 0..1 trên tổng giá niêm yết. */
    public record HanMucGiam(BigDecimal saleToiDa, BigDecimal quanLyToiDa, BigDecimal tranTong) {
    }

    @Transactional(readOnly = true)
    public HanMucGiam hanMucGiam(Long tenantId) {
        JsonNode n = thamSo(tenantId).path("giamGiaTay");
        BigDecimal tran = tyLe(n, "tranTong", MAC_DINH_TRAN, tenantId);
        BigDecimal ql = tyLe(n, "quanLyToiDa", MAC_DINH_QUAN_LY, tenantId).min(tran);
        BigDecimal sale = tyLe(n, "saleToiDa", MAC_DINH_SALE, tenantId).min(ql);
        return new HanMucGiam(sale, ql, tran);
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
