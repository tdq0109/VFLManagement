package vn.vfl.crm.controller.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.membership.CaiDatGoiDtos;
import vn.vfl.crm.service.membership.BaoPhiService;
import vn.vfl.crm.service.membership.CaiDatGoiService;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/membership-settings")
@RequiredArgsConstructor
public class CaiDatGoiController {

    private final CaiDatGoiService caiDat;
    private final BaoPhiService baoPhi;

    @GetMapping
    public ApiResponse<CaiDatGoiDtos.CaiDat> xem() {
        return ApiResponse.ok(caiDat.xem());
    }

    @PutMapping
    public ApiResponse<CaiDatGoiDtos.CaiDat> luu(@RequestBody CaiDatGoiDtos.CaiDat body) {
        return ApiResponse.ok(caiDat.luu(body));
    }

    @GetMapping("/fee-quote")
    public ApiResponse<CaiDatGoiDtos.BaoPhi> baoPhi(@RequestParam Long membershipId, @RequestParam String type,
                                       @RequestParam(required = false) Integer days,
                                       @RequestParam(required = false) String reason,
                                       @RequestParam(required = false) BigDecimal amount) {
        return ApiResponse.ok(baoPhi.baoPhi(membershipId, type, days, reason, amount));
    }
}
