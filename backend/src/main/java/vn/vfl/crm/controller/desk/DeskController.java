package vn.vfl.crm.controller.desk;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.desk.DeskViews;
import vn.vfl.crm.service.desk.DeskOperatorService;

/**
 * Front-desk account of a club (V87). Only a desk account may call these; others get 403.
 *
 * <ul>
 *   <li>GET /roster — the club, who is on duty on this computer, who has a shift now.</li>
 *   <li>POST /operator — the receptionist signs in with their own login to go on duty (422 on a wrong
 *       password, 409 {@code NOT_ON_SHIFT}, 429 after 5 wrong tries in 15 minutes).</li>
 *   <li>DELETE /operator — the receptionist on duty on this computer goes off duty.</li>
 * </ul>
 * The token returned by POST travels in the {@code X-Desk-Operator} header.
 */
@RestController
@RequestMapping("/api/v1/desk")
public class DeskController {

    private final DeskOperatorService service;

    public DeskController(DeskOperatorService service) {
        this.service = service;
    }

    @GetMapping("/roster")
    public DeskViews.Roster roster() {
        return service.roster();
    }

    @PostMapping("/operator")
    public DeskViews.Started start(@Valid @RequestBody DeskViews.StartInput in) {
        return service.start(in);
    }

    @DeleteMapping("/operator")
    public ResponseEntity<Void> end() {
        service.end();
        return ResponseEntity.noContent().build();
    }
}
