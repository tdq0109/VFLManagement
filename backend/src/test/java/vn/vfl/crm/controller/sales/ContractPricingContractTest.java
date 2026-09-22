package vn.vfl.crm.controller.sales;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.vfl.crm.dto.sales.ContractPricingDtos.LineBreakdownResponse;
import vn.vfl.crm.dto.sales.ContractPricingDtos.PreviewResponse;
import vn.vfl.crm.exception.GlobalExceptionHandler;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.service.sales.pricing.ContractPricingService;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hợp đồng dây của {@code POST /api/v1/contracts/pricing/preview}.
 *
 * <p>Kiểm đúng thứ FE phụ thuộc vào: ID là chuỗi, tiền là chuỗi thập phân có hai chữ số, và
 * việc vượt trần 30% ra về bằng 409 chứ không phải 200 kèm một con số đã bị cắt gọt.
 *
 * <p>Tầng bảo mật bị loại khỏi test này có chủ đích: ai được gọi là việc của
 * {@code PermissionEvaluatorTest} và của kiểm quyền trong {@code ContractPricingService}. Ở đây
 * kiểm hình dạng phản hồi.
 */
@WebMvcTest(controllers = ContractPricingController.class,
        excludeAutoConfiguration = {SecurityAutoConfiguration.class,
                ServletWebSecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class})
@Import(GlobalExceptionHandler.class)
class ContractPricingContractTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ContractPricingService pricingService;

    /** JwtAuthenticationFilter là @Component Filter nên @WebMvcTest vẫn dựng nó. */
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static final String BODY_HOP_LE = """
            {
              "branchId": "7",
              "contractType": "new",
              "lines": [
                {"productVersionId": "10", "quantity": 1, "unitPriceGross": "20000000.00"}
              ],
              "discountSource": "manual",
              "manualAmount": "6000000.00",
              "manualReason": "Khách cũ giới thiệu"
            }
            """;

    private static PreviewResponse mauKetQua() {
        return new PreviewResponse(
                "VND",
                "20000000.00", "20000000.00",
                "manual", null, null, null, null, null,
                "Khách cũ giới thiệu",
                "0.00", "6000000.00", "6000000.00",
                "6000000.00", "0.00",
                "0.300000", "0.30",
                "14000000.00", "1037037.00", "12962963.00",
                List.of(new LineBreakdownResponse(
                        1, "10", "Gói hội viên 12 tháng", 1,
                        "20000000.00", "20000000.00",
                        "20000000.00", "0.00", "6000000.00",
                        "14000000.00", "0.080000", "1037037.00", "12962963.00")),
                "fp-abc123",
                null);
    }

    @Test
    @DisplayName("tiền là chuỗi thập phân, ID là chuỗi, có fingerprint để chống preview cũ")
    void hinhDangPhanHoi() throws Exception {
        given(pricingService.preview(any())).willReturn(mauKetQua());

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_HOP_LE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.currency").value("VND"))
                // Chuỗi, không phải số: một id bigint đi qua Number của JS sẽ mất chính xác.
                .andExpect(jsonPath("$.data.lines[0].productVersionId").value("10"))
                .andExpect(jsonPath("$.data.baseAmount").value("20000000.00"))
                .andExpect(jsonPath("$.data.capAmount").value("6000000.00"))
                .andExpect(jsonPath("$.data.discountAmount").value("6000000.00"))
                .andExpect(jsonPath("$.data.remainingDiscountRoom").value("0.00"))
                .andExpect(jsonPath("$.data.capRate").value("0.30"))
                .andExpect(jsonPath("$.data.pricingFingerprint").value("fp-abc123"));
    }

    @Test
    @DisplayName("tổng dòng khớp tổng hợp đồng trong chính phản hồi")
    void tongDongKhopTongHopDong() throws Exception {
        given(pricingService.preview(any())).willReturn(mauKetQua());

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_HOP_LE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].grossAmount").value("14000000.00"))
                .andExpect(jsonPath("$.data.totalGross").value("14000000.00"));
    }

    @Test
    @DisplayName("vượt trần 30% ra về 409, không phải 200 với số đã cắt gọt")
    void vuotTranRaVe409() throws Exception {
        willThrow(new ProblemException(409,
                "Tổng giảm 6000001.00 vượt trần 30% của giá trị hợp đồng trước giảm "
                        + "(20000000.00), tối đa 6000000.00."))
                .given(pricingService).preview(any());

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_HOP_LE))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("thiếu quyền nhập tay ra về 403")
    void thieuQuyenNhapTayRaVe403() throws Exception {
        willThrow(new ProblemException(403,
                "Nhập trực tiếp số tiền giảm cần quyền CONTRACT_DISCOUNT_MANUAL."))
                .given(pricingService).preview(any());

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY_HOP_LE))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("hợp đồng không có dòng nào bị chặn bởi validation, không tới service")
    void khongCoDongNaoBiChanTaiValidation() throws Exception {
        String body = """
                {"branchId": "7", "contractType": "new", "lines": [], "discountSource": "none"}
                """;

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("số lượng 0 bị chặn bởi validation")
    void soLuongKhongHopLeBiChan() throws Exception {
        String body = """
                {
                  "branchId": "7",
                  "lines": [{"productVersionId": "10", "quantity": 0}],
                  "discountSource": "none"
                }
                """;

        mockMvc.perform(post("/api/v1/contracts/pricing/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is4xxClientError());
    }
}
