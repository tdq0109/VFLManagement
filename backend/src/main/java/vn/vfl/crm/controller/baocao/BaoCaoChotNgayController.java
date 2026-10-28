package vn.vfl.crm.controller.baocao;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.service.baocao.BaoCaoChotNgayService;

/**
 * Báo cáo chốt ngày (RPT-09, SRS v2.2). JSON trần — khớp {@code features/bao-cao-ngay/api.ts}.
 *
 * <ul>
 *   <li>GET /api/v1/bao-cao/chot-ngay?locationId&amp;ngay — ngày YYYY-MM-DD, mặc định hôm nay theo giờ CLB</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/bao-cao/chot-ngay")
public class BaoCaoChotNgayController {

    private final BaoCaoChotNgayService service;

    public BaoCaoChotNgayController(BaoCaoChotNgayService service) {
        this.service = service;
    }

    @GetMapping
    public BaoCaoChotNgayService.BaoCaoNgay xem(@RequestParam String locationId,
                                                @RequestParam(required = false) String ngay) {
        return service.xem(locationId, ngay);
    }
}
