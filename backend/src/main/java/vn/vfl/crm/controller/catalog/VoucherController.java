package vn.vfl.crm.controller.catalog;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.voucher.VoucherCommands;
import vn.vfl.crm.dto.voucher.VoucherViews;
import vn.vfl.crm.service.catalog.voucher.VoucherCommandService;
import vn.vfl.crm.service.catalog.voucher.VoucherQueryService;

import java.util.List;

/**
 * API voucher — tab thứ ba của màn Sản phẩm, cạnh Danh mục và Khuyến mãi.
 *
 * Khác khuyến mãi ở chỗ: khuyến mãi TỰ ĐỘNG áp cho mọi khách mua trong kỳ, còn
 * voucher phải xuất trình mã và mỗi lượt tiêu được ghi sổ
 * ({@code voucher_redemptions}) để đếm giới hạn và truy lại về sau.
 *
 * Hai đường dùng mã, cố ý tách đôi:
 * <ul>
 *   <li>{@code POST /voucher/kiem-ma} — chỉ đọc, dùng cho ô nhập mã xem trước.</li>
 *   <li>{@code POST /voucher/su-dung} — ghi sổ, khoá mã lẻ lại.</li>
 * </ul>
 * Cả hai chạy chung một hàm chấm nên không bao giờ lệch kết quả.
 */
@RestController
@RequestMapping("/api/v1/voucher")
public class VoucherController {

    private final VoucherQueryService queries;
    private final VoucherCommandService commands;

    public VoucherController(VoucherQueryService queries, VoucherCommandService commands) {
        this.queries = queries;
        this.commands = commands;
    }

    /* ───────────── Đợt phát hành ───────────── */

    @GetMapping("/dot")
    public List<VoucherViews.DotVoucher> listDot(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String loai,
            @RequestParam(required = false) String trangThai) {
        return queries.listDot(search, loai, trangThai);
    }

    @PostMapping("/dot")
    public VoucherViews.DotVoucher taoDot(@RequestBody VoucherCommands.DotInput input) {
        return commands.taoDot(input);
    }

    @PutMapping("/dot/{id}")
    public VoucherViews.DotVoucher suaDot(@PathVariable String id,
                                          @RequestBody VoucherCommands.DotInput input) {
        return commands.suaDot(id, input);
    }

    @PatchMapping("/dot/{id}/kich-hoat")
    public VoucherViews.DotVoucher doiKichHoat(@PathVariable String id,
                                               @RequestBody VoucherCommands.DoiKichHoat input) {
        return commands.doiKichHoat(id, input);
    }

    /** Sinh mã lẻ: gửi {@code soLuong} để phát vô danh, hoặc {@code khachHangIds} để phát đích danh. */
    @PostMapping("/dot/{id}/phat-hanh")
    public List<VoucherViews.MaVoucher> phatHanh(@PathVariable String id,
                                                 @RequestBody VoucherCommands.PhatHanhInput input) {
        return commands.phatHanh(id, input);
    }

    /* ───────────── Mã lẻ ───────────── */

    @GetMapping
    public VoucherViews.Paged<VoucherViews.MaVoucher> listMa(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String dotId,
            @RequestParam(required = false) String trangThai,
            @RequestParam(required = false) String khachHangId,
            @RequestParam(required = false) String search) {
        return queries.listMa(new VoucherQueryService.MaParams(
                page, pageSize, dotId, trangThai, khachHangId, search));
    }

    @PostMapping("/{id}/thu-hoi")
    public VoucherViews.MaVoucher thuHoi(@PathVariable String id,
                                         @RequestBody VoucherCommands.ThuHoiInput input) {
        return commands.thuHoi(id, input);
    }

    /* ───────────── Dùng mã ───────────── */

    @PostMapping("/kiem-ma")
    public VoucherViews.KetQuaKiemMa kiemMa(@RequestBody VoucherCommands.KiemMaInput input) {
        return queries.kiemMa(input);
    }

    @PostMapping("/su-dung")
    public VoucherViews.KetQuaKiemMa suDung(@RequestBody VoucherCommands.SuDungInput input) {
        return commands.suDung(input);
    }
}
