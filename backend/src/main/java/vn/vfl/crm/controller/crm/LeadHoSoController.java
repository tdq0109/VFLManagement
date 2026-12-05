package vn.vfl.crm.controller.crm;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.dto.lead.ParqViews;
import vn.vfl.crm.service.crm.lead.LeadHoSoService;
import vn.vfl.crm.service.crm.lead.LeadViecService;
import vn.vfl.crm.service.crm.lead.ParqService;

import java.util.List;

/**
 * Chi tiết lead phần mở rộng (tham khảo CRM v14): hồ sơ theo bước, việc cần làm,
 * lịch sử thay đổi. Cùng quy ước với {@link LeadFlowController}: JSON trần, lỗi
 * ProblemDetails, id dạng chuỗi.
 */
@RestController
@RequestMapping("/api/v1/lead")
public class LeadHoSoController {

    private final LeadHoSoService hoSo;
    private final LeadViecService viec;

    private final ParqService parq;

    public LeadHoSoController(LeadHoSoService hoSo, LeadViecService viec, ParqService parq) {
        this.parq = parq;
        this.hoSo = hoSo;
        this.viec = viec;
    }

    /* ───────────── Hồ sơ mở rộng & lịch sử ───────────── */

    @PutMapping("/{id}/ho-so-mo-rong")
    public LeadViews.LeadChiTiet capNhatHoSoMoRong(@PathVariable String id,
                                                  @RequestBody LeadCommands.HoSoMoRong body) {
        return hoSo.capNhat(id, body);
    }

    @GetMapping("/{id}/lich-su-thay-doi")
    public List<LeadViews.ThayDoiTruong> lichSu(@PathVariable String id) {
        return hoSo.lichSu(id);
    }

    /* ───────────── PAR-Q ───────────── */

    @GetMapping("/{id}/parq")
    public ParqViews.Form getParq(@PathVariable String id) {
        return parq.get(id);
    }

    @PostMapping("/{id}/parq")
    public LeadViews.LeadChiTiet confirmParq(@PathVariable String id, @RequestBody ParqViews.Confirm body) {
        return parq.confirm(id, body);
    }

    /* ───────────── Việc cần làm ───────────── */

    @GetMapping("/viec/cua-toi")
    public LeadViews.ViecCuaToi viecCuaToi() {
        return viec.cuaToi();
    }

    @GetMapping("/{id}/viec")
    public List<LeadViews.ViecLead> viecCuaLead(@PathVariable String id) {
        return viec.cuaLead(id);
    }

    @PostMapping("/{id}/viec")
    @ResponseStatus(HttpStatus.CREATED)
    public LeadViews.ViecLead taoViec(@PathVariable String id, @RequestBody LeadCommands.TaoViec body) {
        return viec.tao(id, body);
    }

    @PatchMapping("/viec/{viecId}")
    public LeadViews.ViecLead capNhatViec(@PathVariable String viecId, @RequestBody LeadCommands.CapNhatViec body) {
        return viec.capNhat(viecId, body);
    }
}
