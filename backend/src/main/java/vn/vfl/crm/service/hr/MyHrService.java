package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.hr.AttendanceViews;
import vn.vfl.crm.dto.hr.MeViews;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.hr.LeaveRequest;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * "Của tôi" for every signed-in account linked to an employee (HR SRS v1.1, S-08): own leave requests with the
 * annual leave balance, and own attendance of a day. Registering a day off / a leave request and cancelling a
 * pending one go through the existing leave endpoints, which accept own requests without HR_VIEW.
 */
@Service
@RequiredArgsConstructor
public class MyHrService {

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService employees;
    private final NghiPhepService leave;
    private final AttendanceService attendance;

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public MeViews.MyLeave myLeave() {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo me = self(c);
        NhanSuViews.SoDuNghi b = leave.soDu(c, me);
        LocalDate since = LocalDate.now(NghiPhepService.VN).withDayOfYear(1).minusMonths(3);
        List<LeaveRequest> rows = em.createQuery("select r from LeaveRequest r left join fetch r.createdBy "
                        + "left join fetch r.approvedBy where r.tenant.id = :t and r.employee.id = :e "
                        + "and r.endsAt > :since order by r.startsAt desc, r.id desc", LeaveRequest.class)
                .setParameter("t", c.tenantId()).setParameter("e", me.e().getId())
                .setParameter("since", NghiPhepService.dau(since)).setMaxResults(200).getResultList();
        List<MeViews.LeaveItem> items = leave.views(c, rows, Map.of(me.e().getId(), me)).stream()
                .map(d -> new MeViews.LeaveItem(d.id(), d.loai(), d.tuNgay(), d.denNgay(), d.soNgay(), d.dayPart(),
                        d.coLuong(),
                        d.trangThai(), d.lyDo(), d.nguoiDuyet(), d.duyetLuc(), d.ghiChuDuyet(), d.huyDuoc()))
                .toList();
        return new MeViews.MyLeave(new MeViews.LeaveBalance(b.phepNamTong(), b.phepNamDaDung(), b.phepNamConLai(),
                b.congBu()), items);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public MeViews.MyAttendanceDay myAttendance(String date) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo me = self(c);
        return attendance.dayOf(c.tenantId(), me.e().getId(), me.e().getHomeBranch().getId(), date);
    }

    /** Punch in / out on my own phone: selfie + GPS position, within the radius of the nearest club (V78). */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public AttendanceViews.PhonePunchResult punchFromPhone(AttendanceViews.PhonePunchInput in) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo me = self(c);
        return attendance.punchFromPhone(c.tenantId(), me.e().getId(), c.userId(), in);
    }

    /** The selfie of one of my phone punches. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public AttendanceViews.PunchPhoto myPunchPhoto(String punchId) {
        NhanVienService.Ctx c = employees.ctx();
        return attendance.ownPunchPhoto(c.tenantId(), self(c).e().getId(), punchId);
    }

    private NhanVienService.HoSo self(NhanVienService.Ctx c) {
        NhanVienService.HoSo me = employees.cuaToi(c);
        if (me == null) {
            throw new ProblemException(400, "Tài khoản chưa gắn hồ sơ nhân viên — nhờ quản trị gắn trong màn Tài khoản.");
        }
        return me;
    }
}
