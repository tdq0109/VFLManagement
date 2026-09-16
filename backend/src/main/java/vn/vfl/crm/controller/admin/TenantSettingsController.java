package vn.vfl.crm.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.service.admin.TenantSettingsService;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class TenantSettingsController {

    private final TenantSettingsService settingsService;

    @GetMapping
    public ResponseEntity<ApiResponse<JsonNode>> get() {
        return ResponseEntity.ok(ApiResponse.ok(settingsService.getSettings()));
    }

    @PatchMapping
    public ResponseEntity<ApiResponse<JsonNode>> update(@RequestBody Map<String, Object> patch) {
        return ResponseEntity.ok(ApiResponse.ok(settingsService.updateSettings(patch)));
    }
}
