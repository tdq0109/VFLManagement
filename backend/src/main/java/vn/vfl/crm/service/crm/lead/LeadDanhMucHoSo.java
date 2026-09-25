package vn.vfl.crm.service.crm.lead;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Danh mục "Quan tâm" và "Mục tiêu" của hồ sơ lead, cùng các phép đọc/ghi mảng mã
 * vào cột jsonb {@code leads.interests} / {@code leads.goals}.
 *
 * Nội dung mặc định lấy nguyên từ CRM v14 (alpha-management-crm.html, "đã duyệt nội
 * dung"). Tenant ghi đè được qua {@code tenants.settings → lead.quanTam / lead.mucTieu}
 * dạng [{ma, ten}]. Mã là thứ lưu trong DB; đổi tên hiển thị không làm hỏng dữ liệu cũ.
 */
@Component
public class LeadDanhMucHoSo {

    static final List<LeadViews.MucDanhMuc> QUAN_TAM_MAC_DINH = List.of(
            new LeadViews.MucDanhMuc("gym", "Thẻ hội viên Gym / Fitness"),
            new LeadViews.MucDanhMuc("pt", "Huấn luyện cá nhân (PT)"),
            new LeadViews.MucDanhMuc("pilates", "Pilates"),
            new LeadViews.MucDanhMuc("wellness-recovery", "Wellness & Recovery"),
            new LeadViews.MucDanhMuc("dinh-duong", "Dinh dưỡng"),
            new LeadViews.MucDanhMuc("biohacking-longevity", "Biohacking & Longevity"),
            new LeadViews.MucDanhMuc("alpha-scan", "Đo & đánh giá cơ thể (Alpha Scan)"),
            new LeadViews.MucDanhMuc("a-kid-lab", "Chương trình trẻ em (The A Kid Lab)"),
            new LeadViews.MucDanhMuc("corporate-wellness", "Sức khỏe doanh nghiệp (Corporate Wellness)"));

    static final List<LeadViews.MucDanhMuc> MUC_TIEU_MAC_DINH = List.of(
            new LeadViews.MucDanhMuc("giam-can", "Giảm cân / giảm mỡ"),
            new LeadViews.MucDanhMuc("tang-co", "Tăng cơ / cải thiện vóc dáng"),
            new LeadViews.MucDanhMuc("tu-the", "Cải thiện tư thế (đau lưng, cổ vai gáy)"),
            new LeadViews.MucDanhMuc("suc-khoe-tong-quat", "Sức khỏe tổng quát / giảm stress"),
            new LeadViews.MucDanhMuc("hieu-suat-the-thao", "Tăng hiệu suất thể thao"),
            new LeadViews.MucDanhMuc("longevity", "Sống khỏe dài lâu (Longevity)"),
            new LeadViews.MucDanhMuc("phuc-hoi", "Phục hồi (chấn thương / sau sinh)"),
            new LeadViews.MucDanhMuc("the-chat-tre-em", "Phát triển thể chất cho con"),
            new LeadViews.MucDanhMuc("suc-khoe-doi-ngu", "Nâng sức khỏe đội ngũ nhân viên"));

    /** Tối đa số mục chọn cho mỗi ô — chặn dữ liệu rác, không phải luật nghiệp vụ. */
    private static final int TOI_DA_MUC = 20;

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper objectMapper;

    public LeadDanhMucHoSo(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<LeadViews.MucDanhMuc> quanTam(Long tenantId) {
        return tuCauHinh(tenantId, "quanTam", QUAN_TAM_MAC_DINH);
    }

    public List<LeadViews.MucDanhMuc> mucTieu(Long tenantId) {
        return tuCauHinh(tenantId, "mucTieu", MUC_TIEU_MAC_DINH);
    }

    private List<LeadViews.MucDanhMuc> tuCauHinh(Long tenantId, String khoa, List<LeadViews.MucDanhMuc> macDinh) {
        Tenant tenant = em.find(Tenant.class, tenantId);
        if (tenant == null || tenant.getSettings() == null) return macDinh;
        try {
            JsonNode node = objectMapper.readTree(tenant.getSettings()).path("lead").path(khoa);
            if (!node.isArray() || node.isEmpty()) return macDinh;
            List<LeadViews.MucDanhMuc> out = new ArrayList<>();
            node.forEach(n -> {
                String ma = n.path("ma").asText(null);
                String ten = n.path("ten").asText(null);
                if (ma != null && !ma.isBlank()) out.add(new LeadViews.MucDanhMuc(ma, ten == null ? ma : ten));
            });
            return out.isEmpty() ? macDinh : out;
        } catch (Exception e) {
            return macDinh; // settings sai định dạng → dùng mặc định
        }
    }

    /**
     * Kiểm mã gửi lên: bỏ trùng, giữ thứ tự, mọi mã phải có trong danh mục. Mã lạ →
     * 400 gắn vào đúng ô. Mã cũ đã lưu nhưng nay bị xoá khỏi danh mục vẫn được giữ lại.
     */
    public List<String> kiemMa(List<String> ma, List<LeadViews.MucDanhMuc> danhMuc,
                               List<String> daLuu, String field) {
        if (ma == null) return daLuu;
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String m : ma) {
            String v = LeadFlow.trimToNull(m);
            if (v == null) continue;
            boolean co = danhMuc.stream().anyMatch(d -> d.ma().equals(v)) || daLuu.contains(v);
            if (!co) throw ProblemException.field(400, "Thông tin chưa hợp lệ.", field, "Giá trị không có trong danh mục: " + v);
            out.add(v);
        }
        if (out.size() > TOI_DA_MUC) {
            throw ProblemException.field(400, "Thông tin chưa hợp lệ.", field, "Chọn tối đa " + TOI_DA_MUC + " mục.");
        }
        return List.copyOf(out);
    }

    /** jsonb mảng → danh sách mã. Dữ liệu hỏng → rỗng. */
    public List<String> doc(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> v = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return v == null ? List.of() : v.stream().filter(Objects::nonNull).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public String ghi(List<String> ma) {
        try {
            return objectMapper.writeValueAsString(ma == null ? List.of() : ma);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được danh sách mã", e);
        }
    }

    /** Danh sách mã → tên hiển thị, nối bằng dấu phẩy (dùng cho lịch sử thay đổi). */
    public String tenCua(List<String> ma, List<LeadViews.MucDanhMuc> danhMuc) {
        if (ma == null || ma.isEmpty()) return null;
        Map<String, String> ten = danhMuc.stream()
                .collect(Collectors.toMap(LeadViews.MucDanhMuc::ma, LeadViews.MucDanhMuc::ten, (a, b) -> a));
        return ma.stream().map(m -> ten.getOrDefault(m, m)).collect(Collectors.joining(", "));
    }
}
