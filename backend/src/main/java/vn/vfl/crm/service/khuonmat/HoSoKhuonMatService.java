package vn.vfl.crm.service.khuonmat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vn.vfl.crm.service.khuonmat.ThietBiKhuonMatService.iso;
import static vn.vfl.crm.service.khuonmat.ThietBiKhuonMatService.str;

/**
 * Hồ sơ khuôn mặt (V62): đăng ký MỘT lần trong CRM, đẩy ra mọi nơi nhận diện.
 *
 * <ul>
 *   <li>CRM giữ 1–5 ảnh JPEG + ghi nhận ĐỒNG Ý (dữ liệu sinh trắc là dữ liệu cá nhân nhạy cảm — không có đồng ý
 *       thì không lưu).</li>
 *   <li>Máy cửa: mỗi máy được chọn một lệnh {@code upsert_person} (ảnh chính) trong {@code face_device_commands};
 *       face-bridge lấy lệnh và gửi {@code EditPerson}. customId = mã khách / mã nhân viên.</li>
 *   <li>Webcam quầy (POC): frontend gửi cùng bộ ảnh sang dịch vụ nhận diện — không qua lớp này.</li>
 *   <li>Rút đồng ý: xoá ảnh, hồ sơ thành {@code revoked}, mỗi máy từng nhận người này một lệnh {@code delete_person}
 *       (máy DAH1017 nhận {@code DelPerson} theo customId).</li>
 * </ul>
 *
 * Quyền: {@code FACE_PERSON_MAP} (hoặc FACE_DEVICE_MANAGE) tại CLB của từng máy được chọn; xem / đăng ký không kèm máy
 * cần quyền đó ở ít nhất một CLB. Hồ sơ của KHÁCH (hội viên): lễ tân có {@code CHECKIN_PERFORM} cũng đăng ký / rút /
 * xem được (chốt 17/11/2026 — đăng ký mặt hội viên ở màn Check-in). Đẩy lại toàn bộ lên một máy cần
 * {@code FACE_DEVICE_MANAGE}.
 */
@Service
@RequiredArgsConstructor
public class HoSoKhuonMatService {

    static final int SO_ANH_TOI_DA = 5;

    @PersistenceContext
    private EntityManager em;

    private final ThietBiKhuonMatService tb;
    private final AuditService auditService;

    /* ════════════════════════ Đăng ký / đăng ký lại ════════════════════════ */

    @Transactional
    public KhuonMatViews.HoSoKhuonMat luu(KhuonMatViews.DangKyHoSo in) {
        var n = ThietBiKhuonMatService.nguoi();
        boolean laKhach = LeadFlow.trimToNull(in.khachId()) != null;
        if (phamVi(n, laKhach, null).isEmpty()) throw ThietBiKhuonMatService.khongDuQuyen();
        if (!Boolean.TRUE.equals(in.dongY())) {
            throw ProblemException.field(400, "Chưa có đồng ý của người được đăng ký.", "dongY",
                    "Người được đăng ký phải đồng ý cho xử lý dữ liệu khuôn mặt.");
        }
        Long khach = LeadFlow.trimToNull(in.khachId()) == null ? null
                : ThietBiKhuonMatService.id(in.khachId(), "khachId", "Khách không hợp lệ.");
        Long nv = LeadFlow.trimToNull(in.nhanVienId()) == null ? null
                : ThietBiKhuonMatService.id(in.nhanVienId(), "nhanVienId", "Nhân viên không hợp lệ.");
        if ((khach == null) == (nv == null)) {
            throw ProblemException.field(400, "Chọn đúng một khách hoặc một nhân viên.", "khachId",
                    "Chọn đúng một khách hoặc một nhân viên.");
        }
        List<String> dsAnh = in.anh() == null ? List.of() : in.anh();
        // Capture on the device: no photo now, the device sends it back (capture_face command).
        Long captureDevice = LeadFlow.trimToNull(in.captureDeviceId()) == null ? null
                : ThietBiKhuonMatService.id(in.captureDeviceId(), "captureDeviceId", "Máy chụp không hợp lệ.");
        if (captureDevice != null && !dsAnh.isEmpty()) {
            throw ProblemException.field(400, "Chụp bằng máy thì không gửi kèm ảnh.", "anh",
                    "Bỏ ảnh đã chọn hoặc tắt \"Chụp bằng máy\".");
        }
        if (captureDevice == null && (dsAnh.isEmpty() || dsAnh.size() > SO_ANH_TOI_DA)) {
            throw ProblemException.field(400, "Cần 1–" + SO_ANH_TOI_DA + " ảnh.", "anh", "Chụp hoặc chọn 1–" + SO_ANH_TOI_DA + " ảnh.");
        }
        int chinh = captureDevice != null ? 1 : in.anhChinh() == null ? (dsAnh.size() + 1) / 2 : in.anhChinh();
        if (captureDevice == null && (chinh < 1 || chinh > dsAnh.size())) {
            throw ProblemException.field(400, "Ảnh chính không hợp lệ.", "anhChinh", "Chọn một trong các ảnh đã chụp.");
        }
        List<byte[]> anh = dsAnh.stream().map(ThietBiKhuonMatService::docAnh).toList();

        Object[] ng = nguoiCrm(n.tenantId(), khach, nv);
        String ma = (String) ng[0];
        String ten = (String) ng[1];

        // Máy đích: kiểm quyền + mục đích trước khi ghi gì.
        Set<Long> may = new LinkedHashSet<>();
        if (captureDevice != null) {
            may.add(captureDevice);
        } else {
            for (String s : in.thietBiIds() == null ? List.<String>of() : in.thietBiIds()) {
                may.add(ThietBiKhuonMatService.id(s, "thietBiIds", "Máy không hợp lệ."));
            }
        }
        List<Object[]> dsMay = new ArrayList<>();
        for (Long d : may) {
            Object[] r = tb.thietBi(n, d, khach != null);
            long clb = ((Number) r[1]).longValue();
            canGhep(n, clb, khach != null);
            if (!Boolean.TRUE.equals(r[7])) throw new ProblemException(409, "Máy " + tenMay(r) + " đang tắt trong CRM.", null, "FACE_DEVICE_INACTIVE");
            kiemMucDich(r, khach != null);
            dsMay.add(r);
        }

        List<?> cu = em.createNativeQuery("select id from face_profiles where tenant_id = :t and "
                        + (khach != null ? "customer_id = :p" : "employee_id = :p"))
                .setParameter("t", n.tenantId()).setParameter("p", khach != null ? khach : nv).getResultList();
        long hoSoId;
        if (cu.isEmpty()) {
            hoSoId = ((Number) em.createNativeQuery("""
                            insert into face_profiles (tenant_id, customer_id, employee_id, custom_id, person_name,
                                   main_photo_seq, consent_at, consent_recorded_by, created_by)
                            values (:t, cast(:k as bigint), cast(:e as bigint), :c, :n, :m, now(), :u, :u) returning id""")
                    .setParameter("t", n.tenantId()).setParameter("k", khach).setParameter("e", nv)
                    .setParameter("c", ma).setParameter("n", ten).setParameter("m", chinh)
                    .setParameter("u", n.userId()).getSingleResult()).longValue();
        } else {
            hoSoId = ((Number) cu.getFirst()).longValue();
            em.createNativeQuery("""
                            update face_profiles set custom_id = :c, person_name = :n, main_photo_seq = :m,
                                   status = 'active', consent_at = now(), consent_recorded_by = :u,
                                   revoked_at = null, revoked_by = null, updated_at = now()
                             where tenant_id = :t and id = :id""")
                    .setParameter("c", ma).setParameter("n", ten).setParameter("m", chinh).setParameter("u", n.userId())
                    .setParameter("t", n.tenantId()).setParameter("id", hoSoId).executeUpdate();
            if (captureDevice == null) {  // capture: old photos stay until the device sends the new one
                em.createNativeQuery("delete from face_profile_photos where tenant_id = :t and profile_id = :id")
                        .setParameter("t", n.tenantId()).setParameter("id", hoSoId).executeUpdate();
            }
        }
        for (int i = 0; i < anh.size(); i++) {
            em.createNativeQuery("insert into face_profile_photos (tenant_id, profile_id, seq, photo) values (:t, :p, :s, :a)")
                    .setParameter("t", n.tenantId()).setParameter("p", hoSoId).setParameter("s", i + 1)
                    .setParameter("a", anh.get(i)).executeUpdate();
        }
        for (Object[] r : dsMay) {
            xepLenh(n, ((Number) r[0]).longValue(), ((Number) r[1]).longValue(), hoSoId,
                    captureDevice != null ? "capture_face" : "upsert_person", ma, ten, khach, nv,
                    captureDevice != null ? null : anh.get(chinh - 1));
        }
        auditService.log("FaceProfile", hoSoId, "FACE_PROFILE_SAVE", cu.isEmpty() ? null : Map.of("profile", hoSoId),
                Map.of("customId", ma, "photos", anh.size(), "devices", may, "consent", true,
                        "captureOnDevice", captureDevice != null), null);
        return motHoSo(n, hoSoId);
    }

    /* ════════════════════════ Rút đồng ý ════════════════════════ */

    @Transactional
    public KhuonMatViews.HoSoKhuonMat rutDongY(Long hoSoId) {
        var n = ThietBiKhuonMatService.nguoi();
        Object[] h = hoSo(n.tenantId(), hoSoId);
        if (phamVi(n, h[1] != null, null).isEmpty()) throw ThietBiKhuonMatService.khongDuQuyen();
        if ("revoked".equals(h[5])) throw new ProblemException(409, "Hồ sơ đã rút đồng ý.", null, "FACE_PROFILE_REVOKED");
        long khach = h[1] == null ? 0 : ((Number) h[1]).longValue();
        long nv = h[2] == null ? 0 : ((Number) h[2]).longValue();
        String ma = (String) h[3];

        em.createNativeQuery("""
                        update face_device_commands set status = 'cancelled', done_at = now(),
                               result_detail = 'Huỷ vì rút đồng ý'
                         where tenant_id = :t and profile_id = :p and status = 'pending'""")
                .setParameter("t", n.tenantId()).setParameter("p", hoSoId).executeUpdate();
        // Máy từng nhận (hoặc đang nhận) người này và chưa có lệnh xoá sau đó → gửi DelPerson.
        @SuppressWarnings("unchecked")
        List<Object[]> may = em.createNativeQuery("""
                        select distinct on (c.device_id) c.device_id, c.branch_id, c.command
                          from face_device_commands c
                         where c.tenant_id = :t and c.custom_id = :c and c.status in ('done', 'sent')
                         order by c.device_id, c.id desc""")
                .setParameter("t", n.tenantId()).setParameter("c", ma).getResultList();
        int soMay = 0;
        for (Object[] r : may) {
            if (!"upsert_person".equals(r[2])) continue;
            xepLenh(n, ((Number) r[0]).longValue(), ((Number) r[1]).longValue(), hoSoId, "delete_person", ma,
                    (String) h[4], khach == 0 ? null : khach, nv == 0 ? null : nv, null);
            soMay++;
        }
        em.createNativeQuery("delete from face_profile_photos where tenant_id = :t and profile_id = :p")
                .setParameter("t", n.tenantId()).setParameter("p", hoSoId).executeUpdate();
        em.createNativeQuery("""
                        update face_profiles set status = 'revoked', revoked_at = now(), revoked_by = :u, updated_at = now()
                         where tenant_id = :t and id = :p""")
                .setParameter("u", n.userId()).setParameter("t", n.tenantId()).setParameter("p", hoSoId).executeUpdate();
        auditService.log("FaceProfile", hoSoId, "FACE_PROFILE_REVOKE", null, Map.of("customId", ma, "devices", soMay), null);
        return motHoSo(n, hoSoId);
    }

    /* ════════════════════════ Máy mới: đẩy lại hồ sơ ════════════════════════ */

    /**
     * Đẩy lên máy {@code deviceId} mọi hồ sơ còn hiệu lực đã có (lệnh đăng ký xong) trên một máy KHÁC cùng CLB và chưa
     * có / chưa chờ trên máy này. Chỉ trong CLB: không tự mở cửa CLB khác cho hội viên.
     *
     * @return số lệnh đã xếp
     */
    @Transactional
    public int dayLenMay(Long deviceId) {
        var n = ThietBiKhuonMatService.nguoi();
        Object[] r = tb.thietBi(n, deviceId);
        long clb = ((Number) r[1]).longValue();
        tb.can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, clb);
        if (!Boolean.TRUE.equals(r[7])) throw new ProblemException(409, "Máy đang tắt trong CRM.", null, "FACE_DEVICE_INACTIVE");
        String mucDich = (String) r[4];
        @SuppressWarnings("unchecked")
        List<Object[]> ds = em.createNativeQuery("""
                        select p.id, p.custom_id, p.person_name, p.customer_id, p.employee_id, ph.photo
                          from face_profiles p
                          join face_profile_photos ph on ph.profile_id = p.id and ph.seq = p.main_photo_seq
                         where p.tenant_id = :t and p.status = 'active'
                           and (:md = 'both' or (:md = 'member_checkin' and p.customer_id is not null)
                                or (:md = 'staff_attendance' and p.employee_id is not null))
                           and exists (select 1 from face_device_commands c
                                        where c.tenant_id = p.tenant_id and c.profile_id = p.id and c.branch_id = :b
                                          and c.device_id <> :d and c.command = 'upsert_person' and c.status = 'done')
                           and not exists (select 1 from face_device_commands c
                                            where c.tenant_id = p.tenant_id and c.profile_id = p.id and c.device_id = :d
                                              and c.command = 'upsert_person' and c.status in ('pending', 'sent', 'done')
                                              and c.id > coalesce((select max(x.id) from face_device_commands x
                                                                    where x.profile_id = p.id and x.device_id = :d
                                                                      and x.command = 'delete_person'), 0))
                         order by p.id""")
                .setParameter("t", n.tenantId()).setParameter("md", mucDich).setParameter("b", clb)
                .setParameter("d", deviceId).getResultList();
        for (Object[] x : ds) {
            xepLenh(n, deviceId, clb, ((Number) x[0]).longValue(), "upsert_person", (String) x[1], (String) x[2],
                    x[3] == null ? null : ((Number) x[3]).longValue(), x[4] == null ? null : ((Number) x[4]).longValue(),
                    (byte[]) x[5]);
        }
        auditService.log("FaceDevice", deviceId, "FACE_DEVICE_PUSH_PROFILES", null, Map.of("commands", ds.size()), clb);
        return ds.size();
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    /**
     * Hồ sơ (mới cập nhật trước, tối đa 100), kèm trạng thái trên các máy thuộc CLB người dùng xem được.
     * A selected club ({@code locationId}) shows only profiles registered at it, i.e. sent to one of its devices.
     */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.HoSoKhuonMat> ds(Long locationId, String q, Long khachId, Long nhanVienId) {
        return ds(locationId, q, khachId, nhanVienId, null);
    }

    /** @param doiTuong "hoi-vien" = chỉ hồ sơ khách (lễ tân xem được), "nhan-vien" = chỉ nhân viên, null = cả hai. */
    @Transactional(readOnly = true)
    public List<KhuonMatViews.HoSoKhuonMat> ds(Long locationId, String q, Long khachId, Long nhanVienId, String doiTuong) {
        var n = ThietBiKhuonMatService.nguoi();
        boolean chiKhach = "hoi-vien".equals(doiTuong);
        List<Long> clb = phamVi(n, chiKhach, locationId);
        if (clb.isEmpty()) return List.of();
        String tu = LeadFlow.trimToNull(q);
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("""
                        select p.id from face_profiles p
                         where p.tenant_id = :t
                           and (cast(:loai as text) is null
                                or (cast(:loai as text) = 'hoi-vien' and p.customer_id is not null)
                                or (cast(:loai as text) = 'nhan-vien' and p.employee_id is not null))
                           and (cast(:k as bigint) is null or p.customer_id = cast(:k as bigint))
                           and (cast(:e as bigint) is null or p.employee_id = cast(:e as bigint))
                           and (cast(:q as text) is null or vfl_fold(p.person_name) like vfl_fold('%' || cast(:q as text) || '%')
                                or upper(p.custom_id) = upper(cast(:q as text)))
                           and (cast(:loc as bigint) is null or exists (
                                select 1 from face_device_commands c
                                 where c.tenant_id = p.tenant_id and c.custom_id = p.custom_id
                                   and c.branch_id = cast(:loc as bigint) and c.status <> 'cancelled'))
                         order by p.updated_at desc, p.id desc limit 100""")
                .setParameter("t", n.tenantId()).setParameter("q", tu).setParameter("k", khachId)
                .setParameter("e", nhanVienId).setParameter("loai", doiTuong).setParameter("loc", locationId)
                .getResultList();
        List<KhuonMatViews.HoSoKhuonMat> ra = new ArrayList<>();
        for (Object id : ids) ra.add(dung(n, ((Number) id).longValue(), clb));
        return ra;
    }

    @Transactional(readOnly = true)
    public byte[] anhChinh(Long hoSoId) {
        var n = ThietBiKhuonMatService.nguoi();
        if (phamVi(n, hoSo(n.tenantId(), hoSoId)[1] != null, null).isEmpty()) throw ThietBiKhuonMatService.khongDuQuyen();
        List<?> ds = em.createNativeQuery("""
                        select ph.photo from face_profiles p
                          join face_profile_photos ph on ph.profile_id = p.id and ph.seq = p.main_photo_seq
                         where p.tenant_id = :t and p.id = :id""")
                .setParameter("t", n.tenantId()).setParameter("id", hoSoId).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Hồ sơ không có ảnh.");
        return (byte[]) ds.getFirst();
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private KhuonMatViews.HoSoKhuonMat motHoSo(ThietBiKhuonMatService.Nguoi n, long id) {
        return dung(n, id, phamVi(n, hoSo(n.tenantId(), id)[1] != null, null));
    }

    /** CLB làm việc được với hồ sơ: của khách → cả lễ tân (CHECKIN_PERFORM); của nhân viên → chỉ quyền máy. */
    private List<Long> phamVi(ThietBiKhuonMatService.Nguoi n, boolean laKhach, Long locationId) {
        return laKhach ? tb.clbHoiVien(n, locationId) : tb.clbDuocXem(n, locationId);
    }

    private KhuonMatViews.HoSoKhuonMat dung(ThietBiKhuonMatService.Nguoi n, long id, List<Long> clb) {
        Object[] h = hoSo(n.tenantId(), id);
        long soAnh = ((Number) em.createNativeQuery("select count(*) from face_profile_photos where tenant_id = :t and profile_id = :p")
                .setParameter("t", n.tenantId()).setParameter("p", id).getSingleResult()).longValue();
        List<KhuonMatViews.HoSoTrenMay> trenMay = new ArrayList<>();
        if (!clb.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("""
                            select distinct on (c.device_id) c.device_id, coalesce(d.name, d.device_sn), b.name,
                                   c.command, c.status, c.result_code, c.result_detail, coalesce(c.done_at, c.created_at)
                              from face_device_commands c
                              join face_devices d on d.id = c.device_id
                              join branches b on b.id = c.branch_id
                             where c.tenant_id = :t and c.custom_id = :c and c.branch_id in (:clb)
                               and c.status <> 'cancelled'
                             order by c.device_id, c.id desc""")
                    .setParameter("t", n.tenantId()).setParameter("c", h[3]).setParameter("clb", clb).getResultList();
            for (Object[] r : rows) {
                trenMay.add(new KhuonMatViews.HoSoTrenMay(str(r[0]), (String) r[1], (String) r[2], (String) r[3],
                        (String) r[4], (String) r[5], (String) r[6], iso(r[7])));
            }
        }
        return new KhuonMatViews.HoSoKhuonMat(str(h[0]), h[1] != null ? "khach" : "nhan-vien",
                str(h[1] != null ? h[1] : h[2]), (String) h[3], (String) h[4], (String) h[5], (int) soAnh,
                ((Number) h[6]).intValue(), iso(h[7]), (String) h[8], iso(h[9]), trenMay);
    }

    /** id, customer_id, employee_id, custom_id, person_name, status, main_photo_seq, consent_at, người ghi, revoked_at */
    private Object[] hoSo(long tenantId, Long id) {
        List<?> ds = em.createNativeQuery("""
                        select p.id, p.customer_id, p.employee_id, p.custom_id, p.person_name, p.status, p.main_photo_seq,
                               p.consent_at, coalesce(u.login, ''), p.revoked_at
                          from face_profiles p left join users u on u.id = p.consent_recorded_by
                         where p.tenant_id = :t and p.id = :id""")
                .setParameter("t", tenantId).setParameter("id", id).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy hồ sơ khuôn mặt.");
        return (Object[]) ds.getFirst();
    }

    /** {mã, họ tên} của khách / nhân viên còn hiệu lực; không có mã → 409 (không đặt được customId). */
    private Object[] nguoiCrm(long tenantId, Long khach, Long nv) {
        List<?> ng = khach != null
                ? em.createNativeQuery("select customer_code, full_name from customers where tenant_id = :t and id = :id and archived_at is null")
                        .setParameter("t", tenantId).setParameter("id", khach).getResultList()
                : em.createNativeQuery("select employee_code, full_name from employees where tenant_id = :t and id = :id and employment_status <> 'terminated'")
                        .setParameter("t", tenantId).setParameter("id", nv).getResultList();
        if (ng.isEmpty()) throw ProblemException.notFound(khach != null ? "Không tìm thấy khách." : "Không tìm thấy nhân viên.");
        Object[] r = (Object[]) ng.getFirst();
        if (LeadFlow.trimToNull((String) r[0]) == null) {
            throw new ProblemException(409, "Người này chưa có mã — không đặt được customId trên máy.", null, "FACE_NO_CODE");
        }
        return new Object[]{((String) r[0]).trim(), r[1]};
    }

    private void canGhep(ThietBiKhuonMatService.Nguoi n, long clb, boolean laKhach) {
        if (laKhach && !tb.clbHoiVien(n, clb).isEmpty()) return;
        try {
            tb.can(n, MaQuyenSrs.FACE_PERSON_MAP, clb);
        } catch (ProblemException e) {
            tb.can(n, MaQuyenSrs.FACE_DEVICE_MANAGE, clb);
        }
    }

    private static void kiemMucDich(Object[] may, boolean laKhach) {
        String md = (String) may[4];
        if (laKhach && "staff_attendance".equals(md)) {
            throw new ProblemException(409, "Máy " + tenMay(may) + " chỉ chấm công nhân viên — không đăng ký hội viên.", null, "FACE_DEVICE_PURPOSE");
        }
        if (!laKhach && "member_checkin".equals(md)) {
            throw new ProblemException(409, "Máy " + tenMay(may) + " chỉ cho hội viên vào cửa — không đăng ký nhân viên.", null, "FACE_DEVICE_PURPOSE");
        }
    }

    private static String tenMay(Object[] may) {
        return may[3] != null ? (String) may[3] : "#" + may[0];
    }

    /** Một lệnh gửi máy; lệnh còn chờ của cùng người trên cùng máy bị thay. */
    private void xepLenh(ThietBiKhuonMatService.Nguoi n, long deviceId, long clb, long hoSoId, String lenh, String ma,
                         String ten, Long khach, Long nv, byte[] anh) {
        em.createNativeQuery("""
                        update face_device_commands set status = 'cancelled', done_at = now(),
                               result_detail = 'Thay bằng lệnh mới'
                         where tenant_id = :t and device_id = :d and custom_id = :c and status = 'pending'""")
                .setParameter("t", n.tenantId()).setParameter("d", deviceId).setParameter("c", ma).executeUpdate();
        var q = em.createNativeQuery("""
                        insert into face_device_commands (tenant_id, device_id, branch_id, profile_id, command, custom_id,
                               person_name, customer_id, employee_id, photo, created_by)
                        values (:t, :d, :b, :p, :cmd, :c, :n, cast(:k as bigint), cast(:e as bigint), %s, :u)"""
                        .formatted(anh == null ? "null" : ":a"))
                .setParameter("t", n.tenantId()).setParameter("d", deviceId).setParameter("b", clb)
                .setParameter("p", hoSoId).setParameter("cmd", lenh).setParameter("c", ma).setParameter("n", ten)
                .setParameter("k", khach).setParameter("e", nv).setParameter("u", n.userId());
        if (anh != null) q.setParameter("a", anh);
        q.executeUpdate();
    }
}
