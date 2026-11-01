package vn.vfl.crm.controller.membership;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.service.membership.renewal.GoiSapHetHanService;
import vn.vfl.crm.service.membership.renewal.RenewalJobService;

import java.util.List;

/**
 * Tái tục (REN, QĐ11).
 * <ul>
 *   <li>{@code GET /sap-het-han} — RPT-07: gói còn ≤ 30 ngày / gói PT còn ≤ 3 buổi, kèm Lead tái tục.</li>
 *   <li>{@code POST /quet} — chạy ngay JOB-04 cho công ty đang đăng nhập (job tự chạy 07:00 hằng ngày).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/tai-tuc")
public class TaiTucController {

    private final GoiSapHetHanService baoCao;
    private final RenewalJobService job;

    public TaiTucController(GoiSapHetHanService baoCao, RenewalJobService job) {
        this.baoCao = baoCao;
        this.job = job;
    }

    @GetMapping("/sap-het-han")
    public List<GoiSapHetHanService.Dong> sapHetHan(@RequestParam(required = false) Long locationId,
                                                    /* 01/11: tab "Gói sắp hết hạn" của Sale — chỉ khách mình phụ trách. */
                                                    @RequestParam(defaultValue = "false") boolean cuaToi) {
        return baoCao.danhSach(locationId, cuaToi);
    }

    @PostMapping("/quet")
    @PreAuthorize("hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('LEAD_ASSIGN')")
    public RenewalJobService.KetQua quet() {
        return job.quet(TenantContext.getCurrentTenantId());
    }
}
