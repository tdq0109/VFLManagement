package vn.vfl.crm.controller.baocao;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.baocao.TongQuanViews;
import vn.vfl.crm.service.baocao.TongQuanService;

/**
 * Màn Tổng quan — SRS RPT-01…05, RPT-07 gom một lần gọi. JSON trần, lỗi ProblemDetails — khớp
 * {@code features/tong-quan/api.ts} của frontend.
 *
 * <ul>
 *   <li>GET /api/v1/tong-quan?fromDate&amp;toDate&amp;locationId — ngày dạng YYYY-MM-DD, mặc định hôm nay;
 *       bỏ locationId = mọi CLB người xem có quyền báo cáo</li>
 * </ul>
 *
 * Không dùng {@code @PreAuthorize}: quyền REPORT_* xét theo từng CLB trong service.
 */
@RestController
@RequestMapping("/api/v1/tong-quan")
public class TongQuanController {

    private final TongQuanService tongQuan;

    public TongQuanController(TongQuanService tongQuan) {
        this.tongQuan = tongQuan;
    }

    @GetMapping
    public TongQuanViews.TongQuan xem(@RequestParam(required = false) String fromDate,
                                      @RequestParam(required = false) String toDate,
                                      @RequestParam(required = false) String locationId) {
        return tongQuan.xem(fromDate, toDate, locationId);
    }
}
