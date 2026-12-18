package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;

import java.util.List;
import java.util.Map;

/**
 * Hồ sơ mở rộng theo bước (Progressive Profile) và lịch sử thay đổi hồ sơ của lead.
 * Phần hồ sơ cơ bản (tên, SĐT, nguồn…) vẫn ở {@link LeadCommandService#capNhatHoSo}.
 */
@Service
public class LeadHoSoService {

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadHoSoMoRong hoSo;
    private final LeadLichSu lichSu;
    private final LeadEventLog events;
    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    public LeadHoSoService(LeadActorResolver actors, LeadQueryService query, LeadHoSoMoRong hoSo,
                           LeadLichSu lichSu, LeadEventLog events,
                           vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach) {
        this.hoSoKhach = hoSoKhach;
        this.actors = actors;
        this.query = query;
        this.hoSo = hoSo;
        this.lichSu = lichSu;
        this.events = events;
    }

    /**
     * Lưu các ô hồ sơ mở rộng gửi lên (chỉ ô đổi). Hồ sơ là của KHÁCH nên dùng lại ở
     * mọi cơ hội sau; lịch sử và dòng thời gian ghi vào lead đang mở. Lead đã đóng vẫn
     * sửa được hồ sơ (bổ sung thông tin cho hội viên).
     */
    @Transactional
    @PreAuthorize(LeadCommandService.WRITE)
    public LeadViews.LeadChiTiet capNhat(String id, LeadCommands.HoSoMoRong in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, id);
        em.lock(lead, LockModeType.PESSIMISTIC_WRITE);
        Customer khach = lead.getCustomer();
        em.lock(khach, LockModeType.PESSIMISTIC_WRITE);

        Map<String, String[]> doi = hoSo.ap(khach, in.giaTri(), in.khongApDung());
        hoSoKhach.closeGuardianReminders(khach);
        if (!doi.isEmpty()) {
            lichSu.ghi(actor, lead, "lead.hoSoMoRong", doi);
            events.write(actor, lead, "ho-so", "lead.sk.hoSoMoRong", Map.of("soO", doi.size()), null);
            lead.setUpdatedAt(LeadFlow.now());
        }
        Long leadId = lead.getId();
        em.flush();
        em.clear();
        return query.chiTiet(actor, leadId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public List<LeadViews.ThayDoiTruong> lichSu(String id) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, id);
        return lichSu.doc(actor.tenantId(), lead.getId());
    }
}
