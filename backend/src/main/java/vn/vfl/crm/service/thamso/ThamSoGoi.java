package vn.vfl.crm.service.thamso;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.TenantRepository;

/**
 * Tham số gói của đợt F (SRS mục 9), đọc từ {@code tenants.settings.thamSo} — cùng chỗ và cùng
 * cách với {@link ThamSoTien}: thiếu hoặc hỏng thì dùng mặc định SRS, không ném lỗi.
 *
 * <pre>
 * "thamSo": { "giaHan": { "tuDuyetToiDaNgay": 7 } }   // RV-T27
 * </pre>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ThamSoGoi {

    /** RV-T27: gia hạn miễn phí Quản lý CLB tự duyệt — tối đa mỗi lần 7 ngày. */
    public static final int MAC_DINH_GIA_HAN_TU_DUYET = 7;

    public static final int MAC_DINH_HET_HAN_TRONG_NGAY = 30;

    /** Gia hạn gói đã hết hạn: có cho không, và trong bao nhiêu ngày kể từ ngày hết hạn. */
    public record GiaHanHetHan(boolean cho, int trongNgay) {
        public static final GiaHanHetHan MAC_DINH = new GiaHanHetHan(true, MAC_DINH_HET_HAN_TRONG_NGAY);
    }

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public GiaHanHetHan giaHanHetHan(Long tenantId) {
        if (tenantId == null) return GiaHanHetHan.MAC_DINH;
        String s = tenantRepository.findById(tenantId).map(t -> t.getSettings()).orElse(null);
        if (s == null || s.isBlank()) return GiaHanHetHan.MAC_DINH;
        try {
            JsonNode g = objectMapper.readTree(s).path("thamSo").path("giaHan");
            int ngay = g.path("hetHanTrongNgay").asInt(MAC_DINH_HET_HAN_TRONG_NGAY);
            return new GiaHanHetHan(g.path("choGiaHanHetHan").asBoolean(true), Math.max(0, ngay));
        } catch (Exception e) {
            log.warn("Tenant {}: settings không đọc được, dùng mặc định gia hạn gói hết hạn", tenantId);
            return GiaHanHetHan.MAC_DINH;
        }
    }

    @Transactional(readOnly = true)
    public int giaHanTuDuyetToiDa(Long tenantId) {
        if (tenantId == null) return MAC_DINH_GIA_HAN_TU_DUYET;
        String s = tenantRepository.findById(tenantId).map(t -> t.getSettings()).orElse(null);
        if (s == null || s.isBlank()) return MAC_DINH_GIA_HAN_TU_DUYET;
        try {
            JsonNode v = objectMapper.readTree(s).path("thamSo").path("giaHan").path("tuDuyetToiDaNgay");
            if (v.isInt() && v.asInt() >= 0) return v.asInt();
            if (!v.isMissingNode() && !v.isNull()) {
                log.warn("Tenant {}: thamSo.giaHan.tuDuyetToiDaNgay không hợp lệ ({}), dùng mặc định {}",
                        tenantId, v, MAC_DINH_GIA_HAN_TU_DUYET);
            }
        } catch (Exception e) {
            log.warn("Tenant {}: settings không đọc được, dùng RV-T27 mặc định", tenantId);
        }
        return MAC_DINH_GIA_HAN_TU_DUYET;
    }
}
