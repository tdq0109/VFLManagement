package vn.vfl.crm.controller.crm;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lead.HieuSuatViews;
import vn.vfl.crm.dto.lead.NguonViews;
import vn.vfl.crm.service.crm.lead.LeadHieuSuatService;
import vn.vfl.crm.service.crm.lead.LeadNguonService;

/**
 * Báo cáo và danh mục của màn Khách tiềm năng — cùng tiền tố {@code /api/v1/lead}
 * với {@link LeadFlowController} nên proxy frontend đẩy thẳng sang backend thật.
 *
 * <ul>
 *   <li>{@code GET  /lead/hieu-suat}              hiệu suất bán hàng của đội (Quản lý trở lên)</li>
 *   <li>{@code GET  /lead/hieu-suat/cua-toi}      số của chính người gọi (Sale/PT)</li>
 *   <li>{@code GET  /lead/hieu-suat/quay-lai}     số lần quay lại bước trước theo người (Quản lý trở lên)</li>
 *   <li>{@code GET  /lead/hieu-suat/theo-nguon}   lead tạo trong kỳ theo nguồn → nguồn chi tiết</li>
 *   <li>{@code PUT  /lead/hieu-suat/chi-tieu}     đặt / xoá chỉ tiêu doanh số tháng của một người</li>
 *   <li>{@code GET  /lead/nguon}                  danh mục nguồn (cả nguồn đang ẩn)</li>
 *   <li>{@code POST /lead/nguon}, {@code PUT /lead/nguon/{id}}</li>
 *   <li>{@code POST /lead/nguon/{id}/chi-tiet}, {@code PUT /lead/nguon-chi-tiet/{id}}</li>
 * </ul>
 * Lệnh ghi danh mục trả lại cả danh mục để màn vẽ lại trong một lượt.
 */
@RestController
@RequestMapping("/api/v1/lead")
public class LeadBaoCaoController {

    private final LeadHieuSuatService hieuSuat;
    private final LeadNguonService nguon;

    public LeadBaoCaoController(LeadHieuSuatService hieuSuat, LeadNguonService nguon) {
        this.hieuSuat = hieuSuat;
        this.nguon = nguon;
    }

    /* ───────────── Hiệu suất ───────────── */

    @GetMapping("/hieu-suat")
    public HieuSuatViews.HieuSuatLead hieuSuat(
            @RequestParam(required = false) String ky,
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String vaiTro) {
        return hieuSuat.tongHop(ky, locationId, vaiTro);
    }

    @GetMapping("/hieu-suat/cua-toi")
    public HieuSuatViews.HieuSuatCuaToi cuaToi(
            @RequestParam(required = false) String ky,
            @RequestParam(required = false) String locationId) {
        return hieuSuat.cuaToi(ky, locationId);
    }

    @GetMapping("/hieu-suat/quay-lai")
    public HieuSuatViews.BaoCaoQuayLai quayLai(
            @RequestParam(required = false) String ky,
            @RequestParam(required = false) String locationId) {
        return hieuSuat.quayLaiTheoNguoi(ky, locationId);
    }

    @GetMapping("/hieu-suat/theo-nguon")
    public HieuSuatViews.HieuSuatTheoNguon theoNguon(
            @RequestParam(required = false) String ky,
            @RequestParam(required = false) String locationId) {
        return hieuSuat.theoNguon(ky, locationId);
    }

    @PutMapping("/hieu-suat/chi-tieu")
    public ResponseEntity<Void> datChiTieu(@RequestBody HieuSuatViews.DatChiTieu input) {
        hieuSuat.datChiTieu(input);
        return ResponseEntity.noContent().build();
    }

    /* ───────────── Danh mục nguồn ───────────── */

    @GetMapping("/nguon")
    public NguonViews.DanhMucNguon danhMucNguon() {
        return nguon.danhSach();
    }

    @PostMapping("/nguon")
    public NguonViews.DanhMucNguon taoNguon(@RequestBody NguonViews.TaoNguon input) {
        return nguon.taoNguon(input);
    }

    @PutMapping("/nguon/{id}")
    public NguonViews.DanhMucNguon suaNguon(@PathVariable String id, @RequestBody NguonViews.SuaNguon input) {
        return nguon.suaNguon(id, input);
    }

    @PostMapping("/nguon/{id}/chi-tiet")
    public NguonViews.DanhMucNguon taoChiTiet(@PathVariable String id, @RequestBody NguonViews.TaoChiTiet input) {
        return nguon.taoChiTiet(id, input);
    }

    @PutMapping("/nguon-chi-tiet/{id}")
    public NguonViews.DanhMucNguon suaChiTiet(@PathVariable String id, @RequestBody NguonViews.SuaChiTiet input) {
        return nguon.suaChiTiet(id, input);
    }
}
