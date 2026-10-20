package vn.vfl.crm.controller.crm;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lead.VanHanhViews;
import vn.vfl.crm.service.crm.lead.LeadVanHanhService;

import java.util.List;

/**
 * Các màn vận hành của phân hệ CRM: lịch hẹn, lễ tân, tập thử, cảnh báo SLA.
 * Cùng quy ước với {@link LeadFlowController}: JSON trần, lỗi ProblemDetails, id dạng chuỗi.
 *
 * <p>Chỉ có lệnh ĐỌC (và đặt ngưỡng SLA). Ghi nhận khách đến, kết quả lịch hẹn, kết quả tập
 * thử dùng lại các lệnh của LeadFlowController để mọi lần đổi stage vẫn đi một đường.
 *
 * <p>Đường dẫn một đoạn ({@code /lich}, {@code /le-tan}, {@code /tap-thu}, {@code /sla}) là
 * chuỗi cố định nên Spring ưu tiên hơn {@code GET /{id}} của màn chi tiết lead.
 */
@RestController
@RequestMapping("/api/v1/lead")
public class LeadVanHanhController {

    private final LeadVanHanhService vanHanh;

    public LeadVanHanhController(LeadVanHanhService vanHanh) {
        this.vanHanh = vanHanh;
    }

    /** (14) Lịch hẹn khách hàng: lịch hẹn tư vấn + buổi tập thử trong khoảng ngày. */
    @GetMapping("/lich")
    public List<VanHanhViews.MucLich> lich(@RequestParam(required = false) String tuNgay,
                                           @RequestParam(required = false) String denNgay,
                                           @RequestParam(required = false) String locationId,
                                           @RequestParam(required = false) String nhanVienId,
                                           @RequestParam(required = false) String loai) {
        return vanHanh.lich(tuNgay, denNgay, locationId, nhanVienId, loai);
    }

    /** (15) Quầy lễ tân: khách dự kiến đến và lượt đã đến trong ngày. */
    @GetMapping("/le-tan")
    public VanHanhViews.LeTanNgay leTan(@RequestParam(required = false) String locationId,
                                        @RequestParam(required = false) String ngay) {
        return vanHanh.leTan(locationId, ngay);
    }

    /** (16) Danh sách buổi tập thử. */
    @GetMapping("/tap-thu")
    public VanHanhViews.DanhSachTapThu tapThu(@RequestParam(required = false) String tuNgay,
                                              @RequestParam(required = false) String denNgay,
                                              @RequestParam(required = false) String locationId,
                                              @RequestParam(required = false) String trangThai,
                                              @RequestParam(required = false) String loai) {
        return vanHanh.tapThu(tuNgay, denNgay, locationId, trangThai, loai);
    }

    /** (13) Bảng cảnh báo SLA lead quá hạn. */
    @GetMapping("/sla")
    public VanHanhViews.BangSla sla(@RequestParam(required = false) String locationId) {
        return vanHanh.sla(locationId);
    }

    /** Đặt / bỏ ngưỡng SLA cho một CLB hoặc chung; trả lại cả bảng theo phạm vi vừa đặt. */
    @PutMapping("/sla/nguong")
    public VanHanhViews.BangSla datNguong(@RequestBody VanHanhViews.DatNguongSla body) {
        return vanHanh.datNguong(body);
    }
}
