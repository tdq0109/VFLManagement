package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.customer.LeadTask;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vn.vfl.crm.service.crm.lead.LeadFlow.iso;
import static vn.vfl.crm.service.crm.lead.LeadFlow.now;
import static vn.vfl.crm.service.crm.lead.LeadFlow.str;
import static vn.vfl.crm.service.crm.lead.LeadFlow.trimToNull;

/**
 * Việc cần làm theo lead (bảng lead_tasks) — theo CRM v14 "Việc cần làm".
 *
 * Tạo / xong / huỷ việc đều lên dòng thời gian của lead (loai = "viec"). Việc là của
 * lead nên ai sửa được lead thì sửa được việc; người được giao thấy việc của mình ở
 * GET /lead/viec/cua-toi.
 */
@Service
public class LeadViecService {

    private static final Set<String> TRANG_THAI = Set.of("open", "done", "cancelled");
    private static final Set<String> NHAN_VIEN_DANG_LAM = Set.of("active", "on_leave");
    private static final int TOI_DA_TIEU_DE = 200;
    private static final int TOI_DA_GHI_CHU = 2000;
    private static final int TOI_DA_CUA_TOI = 200;
    private static final String MSG_KHONG_HOP_LE = "Thông tin chưa hợp lệ.";

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadEventLog events;

    public LeadViecService(LeadActorResolver actors, LeadQueryService query, LeadEventLog events) {
        this.actors = actors;
        this.query = query;
        this.events = events;
    }

    /* ───────────── Đọc ───────────── */

    /** Việc của một lead: đang mở trước (hạn gần nhất lên đầu), rồi việc đã xong / huỷ. */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public List<LeadViews.ViecLead> cuaLead(String leadId) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, leadId);
        List<LeadTask> rows = em.createQuery("select v from LeadTask v join fetch v.lead l join fetch l.customer "
                        + "left join fetch v.assignedEmployee left join fetch v.createdBy cu left join fetch cu.employee "
                        + "where v.lead.id = :id and v.tenant.id = :t", LeadTask.class)
                .setParameter("id", lead.getId())
                .setParameter("t", actor.tenantId())
                .getResultList();
        OffsetDateTime bayGio = now();
        return rows.stream()
                .sorted(THU_TU)
                .map(v -> view(v, bayGio))
                .toList();
    }

    /** Việc đang mở giao cho người gọi, chia Quá hạn / Hôm nay / Sắp tới (gồm việc chưa đặt hạn). */
    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public LeadViews.ViecCuaToi cuaToi() {
        LeadActorResolver.Actor actor = actors.current();
        if (actor.employee() == null) return new LeadViews.ViecCuaToi(List.of(), List.of(), List.of());

        Set<Long> scope = actor.branchScope();
        List<LeadTask> rows = em.createQuery("select v from LeadTask v join fetch v.lead l join fetch l.customer "
                        + "left join fetch l.branch b left join fetch v.assignedEmployee "
                        + "left join fetch v.createdBy cu left join fetch cu.employee "
                        + "where v.tenant.id = :t and v.assignedEmployee.id = :e and v.status = 'open' "
                        + "order by v.dueAt asc nulls last, v.id", LeadTask.class)
                .setParameter("t", actor.tenantId())
                .setParameter("e", actor.employee().getId())
                .setMaxResults(TOI_DA_CUA_TOI)
                .getResultList();

        OffsetDateTime bayGio = now();
        List<LeadViews.ViecLead> quaHan = new ArrayList<>();
        List<LeadViews.ViecLead> homNay = new ArrayList<>();
        List<LeadViews.ViecLead> sapToi = new ArrayList<>();
        for (LeadTask v : rows) {
            Long bid = v.getLead().getBranch() == null ? null : v.getLead().getBranch().getId();
            if (scope != null && bid != null && !scope.contains(bid)) continue;
            ZoneId zone = LeadFlow.zone(v.getLead().getBranch());
            LeadViews.ViecLead view = view(v, bayGio);
            if (view.quaHan()) {
                quaHan.add(view);
            } else if (v.getDueAt() != null && v.getDueAt().atZoneSameInstant(zone).toLocalDate()
                    .equals(LocalDate.now(zone))) {
                homNay.add(view);
            } else {
                sapToi.add(view);
            }
        }
        return new LeadViews.ViecCuaToi(quaHan, homNay, sapToi);
    }

    /* ───────────── Ghi ───────────── */

    @Transactional
    @PreAuthorize(LeadCommandService.WRITE)
    public LeadViews.ViecLead tao(String leadId, LeadCommands.TaoViec in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = query.loadLead(actor, leadId);

        String tieuDe = trimToNull(in.tieuDe());
        String ghiChu = trimToNull(in.ghiChu());
        ProblemException.Errors errors = new ProblemException.Errors();
        if (tieuDe == null) errors.add("tieuDe", "Nhập việc cần làm.");
        else if (tieuDe.length() > TOI_DA_TIEU_DE) errors.add("tieuDe", "Tối đa " + TOI_DA_TIEU_DE + " ký tự.");
        if (ghiChu != null && ghiChu.length() > TOI_DA_GHI_CHU) {
            errors.add("ghiChu", "Tối đa " + TOI_DA_GHI_CHU + " ký tự.");
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);

        OffsetDateTime han = LeadFlow.parseTime(in.hanLuc(), "hanLuc", LeadFlow.zone(lead.getBranch()));
        Employee nguoiLam = trimToNull(in.nguoiLamId()) == null ? actor.employee() : nhanVien(actor, in.nguoiLamId());

        LeadTask v = LeadTask.builder()
                .tenant(actor.tenant())
                .lead(lead)
                .title(tieuDe)
                .note(ghiChu)
                .dueAt(han)
                .assignedEmployee(nguoiLam)
                .status("open")
                .createdBy(actor.user())
                .build();
        em.persist(v);
        events.write(actor, lead, "viec", "lead.sk.taoViec", thamSo(v), null);
        em.flush();
        return view(v, now());
    }

    @Transactional
    @PreAuthorize(LeadCommandService.WRITE)
    public LeadViews.ViecLead capNhat(String viecId, LeadCommands.CapNhatViec in) {
        LeadActorResolver.Actor actor = actors.current();
        LeadTask v = tim(actor, viecId);
        Lead lead = v.getLead();

        ProblemException.Errors errors = new ProblemException.Errors();
        String trangThai = trimToNull(in.trangThai());
        if (trangThai != null && !TRANG_THAI.contains(trangThai)) errors.add("trangThai", "Trạng thái không hợp lệ.");
        String tieuDe = in.tieuDe() == null ? null : trimToNull(in.tieuDe());
        if (in.tieuDe() != null && tieuDe == null) errors.add("tieuDe", "Nhập việc cần làm.");
        if (tieuDe != null && tieuDe.length() > TOI_DA_TIEU_DE) errors.add("tieuDe", "Tối đa " + TOI_DA_TIEU_DE + " ký tự.");
        if (in.ghiChu() != null && in.ghiChu().length() > TOI_DA_GHI_CHU) {
            errors.add("ghiChu", "Tối đa " + TOI_DA_GHI_CHU + " ký tự.");
        }
        errors.throwIfAny(MSG_KHONG_HOP_LE);

        if (tieuDe != null) v.setTitle(tieuDe);
        if (in.ghiChu() != null) v.setNote(trimToNull(in.ghiChu()));
        // hanLuc: không gửi = giữ; gửi "" = bỏ hạn.
        if (in.hanLuc() != null) v.setDueAt(LeadFlow.parseTime(in.hanLuc(), "hanLuc", LeadFlow.zone(lead.getBranch())));
        if (in.nguoiLamId() != null) {
            v.setAssignedEmployee(trimToNull(in.nguoiLamId()) == null ? null : nhanVien(actor, in.nguoiLamId()));
        }

        if (trangThai != null && !trangThai.equals(v.getStatus())) {
            v.setStatus(trangThai);
            if ("done".equals(trangThai)) {
                v.setDoneAt(now());
                v.setDoneBy(actor.user());
            } else {
                v.setDoneAt(null);
                v.setDoneBy(null);
            }
            String khoa = switch (trangThai) {
                case "done" -> "lead.sk.xongViec";
                case "cancelled" -> "lead.sk.huyViec";
                default -> "lead.sk.moLaiViec";
            };
            events.write(actor, lead, "viec", khoa, thamSo(v), null);
        }
        v.setUpdatedAt(now());
        em.flush();
        return view(v, now());
    }

    /* ───────────── Nội bộ ───────────── */

    private static final Comparator<LeadTask> THU_TU = Comparator
            .comparing((LeadTask v) -> "open".equals(v.getStatus()) ? 0 : 1)
            .thenComparing((LeadTask v) -> "open".equals(v.getStatus()) ? v.getDueAt() : null,
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing((LeadTask v) -> "open".equals(v.getStatus()) ? null : v.getUpdatedAt(),
                    Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(LeadTask::getId);

    /** Việc thuộc tenant và lead trong phạm vi CLB của người dùng, không thì 404. */
    private LeadTask tim(LeadActorResolver.Actor actor, String viecId) {
        Long id = LeadFlow.parseId(viecId, "việc");
        LeadTask v = em.createQuery("select v from LeadTask v join fetch v.lead l join fetch l.customer "
                        + "left join fetch l.branch left join fetch v.assignedEmployee "
                        + "left join fetch v.createdBy cu left join fetch cu.employee "
                        + "where v.id = :id and v.tenant.id = :t", LeadTask.class)
                .setParameter("id", id)
                .setParameter("t", actor.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (v == null || !actor.canSee(v.getLead().getBranch() == null ? null : v.getLead().getBranch().getId())) {
            throw ProblemException.notFound("Không tìm thấy việc.");
        }
        return v;
    }

    private Employee nhanVien(LeadActorResolver.Actor actor, String id) {
        Long eid = LeadFlow.parseIdOrNull(id);
        Employee e = eid == null ? null : em.find(Employee.class, eid);
        if (e == null || !e.getTenant().getId().equals(actor.tenantId())
                || !NHAN_VIEN_DANG_LAM.contains(e.getEmploymentStatus())) {
            throw ProblemException.field(400, "Người làm không hợp lệ.", "nguoiLamId", "Chọn người làm.");
        }
        return e;
    }

    private static Map<String, Object> thamSo(LeadTask v) {
        return Map.of("tieuDe", v.getTitle());
    }

    private static LeadViews.ViecLead view(LeadTask v, OffsetDateTime bayGio) {
        boolean quaHan = "open".equals(v.getStatus()) && v.getDueAt() != null && v.getDueAt().isBefore(bayGio);
        var tao = v.getCreatedBy();
        String nguoiTao = tao == null ? null
                : tao.getEmployee() != null ? tao.getEmployee().getFullName() : tao.getLogin();
        return new LeadViews.ViecLead(
                str(v.getId()),
                str(v.getLead().getId()),
                v.getLead().getCustomer().getFullName(),
                v.getTitle(),
                v.getNote(),
                iso(v.getDueAt()),
                v.getAssignedEmployee() == null ? null : str(v.getAssignedEmployee().getId()),
                v.getAssignedEmployee() == null ? null : v.getAssignedEmployee().getFullName(),
                v.getStatus(),
                quaHan,
                iso(v.getDoneAt()),
                nguoiTao,
                iso(v.getCreatedAt()));
    }
}
