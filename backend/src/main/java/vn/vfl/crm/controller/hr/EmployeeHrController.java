package vn.vfl.crm.controller.hr;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.hr.EmployeeHrViews;
import vn.vfl.crm.service.hr.EmployeePayTermService;
import vn.vfl.crm.service.hr.EmployeePositionService;

import java.util.List;

/**
 * Positions and pay terms of one employee (HR SRS v1.1, UC-NS-03 / UC-NS-04). Contract:
 * {@code frontend/src/features/hr-profile/api.ts}.
 *
 * <ul>
 *   <li>Positions: read with HR_VIEW; change with HR_MANAGE (or STAFF_MANAGE) at the position's club, above the
 *       employee.</li>
 *   <li>Pay terms: read by the employee or PAYROLL_VIEW above them; add with HR_MANAGE + PAYROLL_VIEW above
 *       them.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/employees/{employeeId}")
public class EmployeeHrController {

    private final EmployeePositionService positions;
    private final EmployeePayTermService payTerms;

    public EmployeeHrController(EmployeePositionService positions, EmployeePayTermService payTerms) {
        this.positions = positions;
        this.payTerms = payTerms;
    }

    @GetMapping("/positions")
    public EmployeeHrViews.PositionList positions(@PathVariable String employeeId) {
        return positions.list(employeeId);
    }

    @PostMapping("/positions")
    public EmployeeHrViews.PositionList addPosition(@PathVariable String employeeId,
                                                    @RequestBody EmployeeHrViews.NewPosition in) {
        return positions.add(employeeId, in);
    }

    @PatchMapping("/positions/{positionId}")
    public EmployeeHrViews.PositionList changePosition(@PathVariable String employeeId,
                                                       @PathVariable String positionId,
                                                       @RequestBody EmployeeHrViews.PositionChange in) {
        return positions.change(employeeId, positionId, in);
    }

    @PostMapping("/positions/{positionId}/end")
    public EmployeeHrViews.PositionList endPosition(@PathVariable String employeeId, @PathVariable String positionId,
                                                    @RequestBody(required = false) EmployeeHrViews.PositionEnd in) {
        return positions.end(employeeId, positionId, in);
    }

    @GetMapping("/manager-candidates")
    public List<EmployeeHrViews.ManagerCandidate> managerCandidates(@PathVariable String employeeId,
                                                                    @RequestParam(required = false) String search) {
        return positions.managerCandidates(employeeId, search);
    }

    @GetMapping("/pay-terms")
    public EmployeeHrViews.PayTermList payTerms(@PathVariable String employeeId) {
        return payTerms.list(employeeId);
    }

    @PostMapping("/pay-terms")
    public EmployeeHrViews.PayTermList addPayTerm(@PathVariable String employeeId,
                                                  @RequestBody EmployeeHrViews.NewPayTerm in) {
        return payTerms.add(employeeId, in);
    }
}
