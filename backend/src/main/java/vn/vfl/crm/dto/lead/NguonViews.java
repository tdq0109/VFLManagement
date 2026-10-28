package vn.vfl.crm.dto.lead;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Danh mục nguồn lead (lead_sources) và nguồn chi tiết (source_details) — màn
 * "Danh mục nguồn" của Quản lý. Khớp {@code features/lead/types.ts} (khối "Danh mục nguồn").
 *
 * Mã (ma) không đổi sau khi tạo: frontend và báo cáo bám theo mã (PAGE, DATA_REPORT…).
 * Không xoá, chỉ ẩn — lead cũ vẫn trỏ vào nguồn và vẫn lên báo cáo.
 */
public final class NguonViews {

    private NguonViews() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChiTietQuanLy(String id, String nguonId, String ma, String ten, boolean dangDung, long soLead) {}

    public record NguonQuanLy(String id, String ma, String ten, boolean dangDung,
                              /* PAGE, DATA_REPORT — Lead Flow cần, không ẩn được */
                              boolean coDinh,
                              long soLead, List<ChiTietQuanLy> chiTiet) {}

    /** GET /lead/nguon — cả nguồn đang ẩn; chiTietMoCoi = chi tiết chưa gắn nguồn cha. */
    public record DanhMucNguon(List<NguonQuanLy> nguon, List<ChiTietQuanLy> chiTietMoCoi) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoNguon(String ma, String ten) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuaNguon(String ten, Boolean dangDung) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoChiTiet(String ma, String ten) {}

    /** nguonId: chuyển chi tiết sang nguồn cha khác (bỏ trống = giữ nguyên). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuaChiTiet(String ten, String nguonId, Boolean dangDung) {}
}
