package vn.vfl.crm.controller.hr;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.hr.HrParameterViews;
import vn.vfl.crm.service.hr.HrParameterService;

/**
 * HR parameters (HR SRS v1.1, UC-NS-05). Contract: {@code frontend/src/features/hr-settings/api.ts}.
 * Read with HR_VIEW or HR_SETTINGS; add a version with HR_SETTINGS (at the club for a club scope).
 */
@RestController
@RequestMapping("/api/v1/hr-parameters")
public class HrParameterController {

    private final HrParameterService parameters;

    public HrParameterController(HrParameterService parameters) {
        this.parameters = parameters;
    }

    @GetMapping
    public HrParameterViews.ParameterList list(@RequestParam(required = false) String locationId) {
        return parameters.list(locationId);
    }

    @PostMapping
    public HrParameterViews.ParameterList save(@RequestBody HrParameterViews.NewVersion in) {
        return parameters.save(in);
    }
}
