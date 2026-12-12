package vn.vfl.crm.controller.crm;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.service.crm.lead.LeadCommandService;
import vn.vfl.crm.service.crm.lead.LeadHopDongService;
import vn.vfl.crm.service.crm.lead.LeadQueryService;

import java.util.List;

/**
 * API màn Khách tiềm năng cho frontend vfl-web — hợp đồng ở
 * {@code CRM-VFL/src/features/lead/api.ts}.

 * Frontend gọi {@code {DOTNET_API_URL}/lead/...}; đặt
 * {@code DOTNET_API_URL=http://<host>:8080/api/v1} và {@code NEXT_PUBLIC_LEAD_API=dotnet}.

 * Trả JSON trần (không bọc ApiResponse), lỗi dạng ProblemDetails
 * (xem {@link vn.vfl.crm.exception.ProblemDetailsHandler}).
 * Mỗi lệnh chuyển bước là một endpoint riêng, không có PATCH stage.
 */
@RestController
@RequestMapping("/api/v1/lead")
public class LeadFlowController {

    private final LeadQueryService queries;
    private final LeadCommandService commands;
    private final LeadHopDongService hopDong;

    public LeadFlowController(LeadQueryService queries, LeadCommandService commands,
                              LeadHopDongService hopDong) {
        this.queries = queries;
        this.commands = commands;
        this.hopDong = hopDong;
    }

    /* ───────────── Đọc ───────────── */

    @GetMapping
    public LeadViews.Paged<LeadViews.LeadTomTat> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String buoc,
            @RequestParam(required = false) String maNguon,
            @RequestParam(required = false) String saleId,
            @RequestParam(required = false) String locNhanh,
            @RequestParam(required = false) String locationId,
            /* khoảng ngày tạo lead, yyyy-MM-dd, hai đầu tính cả */
            @RequestParam(required = false) String tuNgay,
            @RequestParam(required = false) String denNgay) {
        return queries.list(new LeadQueryService.ListParams(
                page, pageSize, search, sort, buoc, maNguon, saleId, locNhanh, locationId, tuNgay, denNgay));
    }

    @GetMapping("/pheu")
    public LeadViews.PheuLead pheu(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String maNguon,
            @RequestParam(required = false) String saleId,
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String tuNgay,
            @RequestParam(required = false) String denNgay) {
        return queries.pheu(search, maNguon, saleId, locationId, tuNgay, denNgay);
    }

    @GetMapping("/danh-muc")
    public LeadViews.DanhMucLead danhMuc(@RequestParam(required = false) String locationId) {
        return queries.danhMuc(locationId);
    }

    /** Không tìm thấy trả JSON {@code null} (React Query không nhận dữ liệu undefined). */
    @GetMapping("/tim-khach")
    public ResponseEntity<?> timKhach(
            @RequestParam(required = false) String soDienThoai,
            @RequestParam(required = false) String facebookPsid,
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String dichVuQuanTamId) {
        LeadViews.KetQuaTimKhach kq = queries.timKhach(soDienThoai, facebookPsid, locationId, dichVuQuanTamId);
        if (kq == null) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("null");
        }
        return ResponseEntity.ok(kq);
    }

    @GetMapping("/{id}")
    public LeadViews.LeadChiTiet detail(@PathVariable String id) {
        return queries.detail(id);
    }

    @GetMapping("/{id}/hop-dong-cho-chot")
    public List<LeadViews.HopDongRutGon> hopDongChoChot(@PathVariable String id) {
        return queries.hopDongChoChot(id);
    }

    /** Sản phẩm đang bán + bản giá đang hiệu lực, để lập hợp đồng ngay tại màn Lead. */
    @GetMapping("/san-pham-ban-duoc")
    public List<LeadViews.SanPhamBan> sanPhamBanDuoc() {
        return hopDong.sanPhamBanDuoc();
    }

    /* ───────────── Ghi ───────────── */

    @PostMapping
    public LeadViews.LeadChiTiet create(@RequestBody LeadCommands.TaoLead input) {
        return commands.create(input);
    }

    @PutMapping("/{id}/ho-so")
    public LeadViews.LeadChiTiet capNhatHoSo(@PathVariable String id, @RequestBody LeadCommands.HoSo input) {
        return commands.capNhatHoSo(id, input);
    }

    @PostMapping("/giao-sale")
    public ResponseEntity<Void> giaoSale(@RequestBody LeadCommands.GiaoSale input) {
        commands.giaoSale(input);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/hoat-dong")
    public LeadViews.LeadChiTiet ghiHoatDong(@PathVariable String id, @RequestBody LeadCommands.HoatDong input) {
        return commands.ghiHoatDong(id, input);
    }

    @PostMapping("/{id}/lich-hen")
    public LeadViews.LeadChiTiet datLichHen(@PathVariable String id, @RequestBody LeadCommands.LichHen input) {
        return commands.datLichHen(id, input);
    }

    @PostMapping("/{id}/lich-hen/{lichHenId}/ket-qua")
    public LeadViews.LeadChiTiet capNhatLichHen(@PathVariable String id, @PathVariable String lichHenId,
                                                @RequestBody LeadCommands.CapNhatLichHen input) {
        return commands.capNhatLichHen(id, lichHenId, input);
    }

    @PostMapping("/{id}/den-clb")
    public LeadViews.LeadChiTiet ghiNhanDen(@PathVariable String id, @RequestBody LeadCommands.DenClb input) {
        return commands.ghiNhanDen(id, input);
    }

    @PostMapping("/{id}/tap-thu")
    public LeadViews.LeadChiTiet datTapThu(@PathVariable String id, @RequestBody LeadCommands.TapThu input) {
        return commands.datTapThu(id, input);
    }

    /** CRM-08: cấp vé trải nghiệm (0đ dùng ngay; có phí sinh đơn chờ thu). */
    @PostMapping("/{id}/ve-trai-nghiem")
    public LeadViews.LeadChiTiet capVeTraiNghiem(@PathVariable String id,
                                                 @RequestBody LeadCommands.CapVeTraiNghiem input) {
        return commands.capVeTraiNghiem(id, input);
    }

    @GetMapping("/{id}/ve-trai-nghiem")
    public List<vn.vfl.crm.dto.trial.VeTraiNghiemDtos.Ve> veTraiNghiem(@PathVariable String id) {
        return commands.veTraiNghiem(id);
    }

    @PostMapping("/{id}/tap-thu/{tapThuId}/ket-qua")
    public LeadViews.LeadChiTiet ketQuaTapThu(@PathVariable String id, @PathVariable String tapThuId,
                                              @RequestBody LeadCommands.KetQuaTapThu input) {
        return commands.ketQuaTapThu(id, tapThuId, input);
    }

    /** Lập hợp đồng cho khách của lead (ghi orders + order_items + contracts,
        kèm phiếu thu nếu có). Chưa đổi stage — bấm "Chốt Done" mới chuyển won. */
    @PostMapping("/{id}/hop-dong")
    public LeadHopDongService.KetQua lapHopDong(@PathVariable String id,
                                                @RequestBody LeadCommands.LapHopDong input) {
        return hopDong.lapHopDong(id, input);
    }

    /** Thu thêm một phiếu cho hợp đồng đã lập. */
    @PostMapping("/{id}/hop-dong/{hopDongId}/thu-tien")
    public LeadHopDongService.KetQua thuTien(@PathVariable String id, @PathVariable String hopDongId,
                                             @RequestBody LeadCommands.ThuTien input) {
        return hopDong.thuTien(id, hopDongId, input);
    }

    @PostMapping("/{id}/chot")
    public LeadViews.LeadChiTiet chotDangKy(@PathVariable String id, @RequestBody LeadCommands.ChotDangKy input) {
        return commands.chotDangKy(id, input);
    }

    /** CRM-10: Sale chuyển giai đoạn (chỉ tiến; Thành công do hệ thống). */
    @PostMapping("/{id}/giai-doan")
    public LeadViews.LeadChiTiet chuyenGiaiDoan(@PathVariable String id,
                                                @RequestBody LeadCommands.ChuyenGiaiDoan input) {
        return commands.chuyenGiaiDoan(id, input);
    }

    @PostMapping("/{id}/quay-lai")
    public LeadViews.LeadChiTiet quayLai(@PathVariable String id, @RequestBody LeadCommands.QuayLai input) {
        return commands.quayLai(id, input);
    }

    @PostMapping("/{id}/dong")
    public LeadViews.LeadChiTiet dongLead(@PathVariable String id, @RequestBody LeadCommands.DongLead input) {
        return commands.dongLead(id, input);
    }

    @PostMapping("/{id}/do-mbs")
    public LeadViews.LeadChiTiet doVeMbs(@PathVariable String id) {
        return commands.doVeMbs(id);
    }

    @PostMapping("/{id}/co-hoi-moi")
    public LeadViews.LeadChiTiet moCoHoiMoi(@PathVariable String id) {
        return commands.moCoHoiMoi(id);
    }
}
