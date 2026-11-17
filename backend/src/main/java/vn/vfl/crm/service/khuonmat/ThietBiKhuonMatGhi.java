package vn.vfl.crm.service.khuonmat;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Ghi của webhook máy khuôn mặt — chạy KHÔNG có phiên đăng nhập.
 *
 * <p>Lớp này nằm ngoài pointcut của {@code TenantContextAspect} (như các job theo lịch): mỗi hàm tự đặt
 * {@code crm.tenant_id} từ tenant của MÁY (đã tra bằng SN qua hàm SECURITY DEFINER) trước khi chạm dữ liệu,
 * nên RLS vẫn áp. Việc nghiệp vụ (vào cửa, chấm công) không ở đây mà ở {@link ThietBiKhuonMatXuLy}, chạy dưới
 * phiên tài khoản hệ thống của máy.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ThietBiKhuonMatGhi {

    /** Sự kiện thông báo (notifications.event_code). */
    static final String TB_TU_CHOI = "khuonmat.tu-choi";
    static final String TB_LOI = "khuonmat.loi";
    static final String TB_MAT_KET_NOI = "khuonmat.mat-ket-noi";

    @PersistenceContext
    private EntityManager em;

    private final ThongBaoGhi thongBao;

    /** Máy đã khai báo, tra theo SN — đủ để định tuyến sang tenant / CLB. */
    public record May(long id, long tenantId, long branchId, long systemUserId, boolean active, String sn) {
    }

    /**
     * Dòng nhật ký vừa nhận.
     *
     * @param moi       lần đầu nhận sự kiện này
     * @param canXuLy   chưa xử lý xong (mới, hoặc lần trước dừng giữa chừng vì lỗi tạm thời)
     * @param soLanNhan số lần bridge đã gửi sự kiện này
     */
    public record NhanVao(long eventId, String status, boolean moi, boolean canXuLy, int soLanNhan) {
    }

    /**
     * Ghi sự kiện vào nhật ký (chống trùng theo máy + RecordID + giờ máy) và đánh dấu máy vừa hoạt động.
     * Giao dịch riêng: nhật ký còn lại kể cả khi bước xử lý sau đó lỗi.
     */
    @Transactional
    public NhanVao ghiNhan(May may, SuKienMay ev, JsonNode raw) {
        datTenant(may.tenantId());
        List<?> moi = em.createNativeQuery("""
                        insert into face_device_events (tenant_id, device_id, branch_id, bridge_event_id, event_type,
                               record_id, device_person_id, person_name, custom_id, person_type, similarity,
                               verify_status, direction, event_time, is_resend, payload, status, attempts)
                        values (:t, :d, :b, cast(:be as bigint), cast(:et as varchar), :rid, cast(:pid as varchar),
                                cast(:ten as varchar), cast(:cid as varchar), cast(:pt as varchar),
                                cast(:sim as numeric), cast(:vs as varchar), cast(:dir as varchar), :luc, :gb,
                                cast(:payload as jsonb), 'received', 1)
                        on conflict (device_id, record_id, event_time) do nothing
                        returning id
                        """)
                .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("b", may.branchId())
                .setParameter("be", ev.bridgeEventId()).setParameter("et", cat(ev.eventType(), 30))
                .setParameter("rid", cat(ev.recordId(), 40)).setParameter("pid", cat(ev.personId(), 40))
                .setParameter("ten", cat(ev.personName(), 150)).setParameter("cid", cat(ev.customId(), 80))
                .setParameter("pt", cat(ev.personType(), 10)).setParameter("sim", ev.similarity())
                .setParameter("vs", cat(ev.verifyStatus(), 10)).setParameter("dir", cat(ev.direction(), 10))
                .setParameter("luc", ev.eventTime()).setParameter("gb", ev.isResend())
                .setParameter("payload", raw.toString())
                .getResultList();
        em.createNativeQuery("""
                        update face_devices set last_seen_at = now(), online = true,
                               last_event_at = greatest(coalesce(last_event_at, :luc), :luc), updated_at = now()
                         where tenant_id = :t and id = :d
                        """)
                .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("luc", ev.eventTime())
                .executeUpdate();
        if (!moi.isEmpty()) {
            return new NhanVao(((Number) moi.getFirst()).longValue(), "received", true, true, 1);
        }
        Object[] cu = (Object[]) em.createNativeQuery("""
                        update face_device_events set attempts = attempts + 1
                         where tenant_id = :t and device_id = :d and record_id = :rid and event_time = :luc
                        returning id, status, attempts
                        """)
                .setParameter("t", may.tenantId()).setParameter("d", may.id())
                .setParameter("rid", cat(ev.recordId(), 40)).setParameter("luc", ev.eventTime())
                .getSingleResult();
        String status = (String) cu[1];
        return new NhanVao(((Number) cu[0]).longValue(), status, false, "received".equals(status),
                ((Number) cu[2]).intValue());
    }

    /** Kết quả đã lưu của một sự kiện (trả lại cho bridge khi nó gửi trùng). */
    @Transactional(readOnly = true)
    public KhuonMatViews.KetQuaNhan ketQua(long tenantId, long eventId, String statusTra) {
        datTenant(tenantId);
        Object[] r = (Object[]) em.createNativeQuery("""
                        select status, access_visit_id, access_attempt_id, employee_attendance_id, reason_code, error
                          from face_device_events where tenant_id = :t and id = :e
                        """)
                .setParameter("t", tenantId).setParameter("e", eventId).getSingleResult();
        return new KhuonMatViews.KetQuaNhan(statusTra != null ? statusTra : (String) r[0], String.valueOf(eventId),
                str(r[1]), str(r[2]), str(r[3]), (String) r[4], (String) r[5]);
    }

    /**
     * Không xử lý được vì lỗi cấu hình / nghiệp vụ không lường trước (tài khoản máy bị khoá, thiếu quyền
     * CHECKIN_PERFORM…). Ghi {@code error} + lý do, báo người quản lý máy tại CLB, và bridge vẫn đi tiếp:
     * sửa cấu hình xong thì "Xử lý lại" trên màn quản lý.
     */
    @Transactional
    public KhuonMatViews.KetQuaNhan ghiLoi(May may, long eventId, String loi) {
        datTenant(may.tenantId());
        String noiDung = cat(loi == null ? "Lỗi không rõ" : loi, 2000);
        em.createNativeQuery("""
                        update face_device_events set status = 'error', error = :loi, processed_at = now()
                         where tenant_id = :t and id = :e
                        """)
                .setParameter("t", may.tenantId()).setParameter("e", eventId).setParameter("loi", noiDung)
                .executeUpdate();
        Set<Long> nhan = new LinkedHashSet<>(thongBao.nguoiCoQuyen(may.tenantId(), MaQuyenSrs.FACE_DEVICE_MANAGE,
                may.branchId()));
        if (!nhan.isEmpty()) {
            thongBao.gui(may.tenantId(), nhan, new ThongBaoGhi.Viec(TB_LOI, "FaceDevice", may.id(), may.branchId(),
                    "critical", "Máy khuôn mặt " + may.sn() + " không ghi được lượt / chấm công",
                    noiDung + " — sửa cấu hình rồi bấm \"Xử lý lại\" ở màn Máy chấm công khuôn mặt.", null));
        }
        return new KhuonMatViews.KetQuaNhan("error", String.valueOf(eventId), null, null, null, null, noiDung);
    }

    /** {@code device.lost} / {@code device.recovered} từ bridge. */
    @Transactional
    public void capNhatKetNoi(May may, boolean online, String chiTiet) {
        datTenant(may.tenantId());
        em.createNativeQuery("""
                        update face_devices set online = :on, updated_at = now(),
                               last_seen_at = case when :on then now() else last_seen_at end
                         where tenant_id = :t and id = :d
                        """)
                .setParameter("on", online).setParameter("t", may.tenantId()).setParameter("d", may.id())
                .executeUpdate();
        if (online) {
            thongBao.dong(may.tenantId(), TB_MAT_KET_NOI, "FaceDevice", may.id());
            return;
        }
        Set<Long> nhan = new LinkedHashSet<>(thongBao.nguoiCoQuyen(may.tenantId(), MaQuyenSrs.FACE_DEVICE_MANAGE,
                may.branchId()));
        if (!nhan.isEmpty()) {
            thongBao.gui(may.tenantId(), nhan, new ThongBaoGhi.Viec(TB_MAT_KET_NOI, "FaceDevice", may.id(),
                    may.branchId(), "warning", "Máy khuôn mặt " + may.sn() + " mất kết nối",
                    chiTiet + " Máy vẫn tự mở cửa và lưu sự kiện; khi kết nối lại sẽ gửi bù.", null));
        }
    }

    /**
     * Đưa các sự kiện về {@code received} để xử lý lại (sau khi ghép người / sửa quyền). Chỉ nhận trạng thái
     * chưa tạo kết quả — sự kiện đã ghi lượt / chấm công thì không động tới.
     */
    @Transactional
    public List<Long> datLaiDeXuLy(long tenantId, List<Long> eventIds) {
        datTenant(tenantId);
        if (eventIds.isEmpty()) return List.of();
        @SuppressWarnings("unchecked")
        List<Object> ds = em.createNativeQuery("""
                        update face_device_events set status = 'received', error = null
                         where tenant_id = :t and id = any(cast(:ids as bigint[]))
                           and status in ('unmapped', 'stale', 'error', 'received')
                        returning id
                        """)
                .setParameter("t", tenantId).setParameter("ids", eventIds.toArray(new Long[0])).getResultList();
        return ds.stream().map(x -> ((Number) x).longValue()).sorted().toList();
    }

    /** Máy của một sự kiện (đường xử lý lại từ màn quản lý). */
    @Transactional(readOnly = true)
    public May mayCuaSuKien(long tenantId, long eventId) {
        datTenant(tenantId);
        List<?> ds = em.createNativeQuery("""
                        select d.id, d.tenant_id, d.branch_id, d.system_user_id, d.is_active, d.device_sn
                          from face_device_events e join face_devices d on d.id = e.device_id
                         where e.tenant_id = :t and e.id = :e
                        """)
                .setParameter("t", tenantId).setParameter("e", eventId).getResultList();
        if (ds.isEmpty()) return null;
        Object[] r = (Object[]) ds.getFirst();
        return new May(((Number) r[0]).longValue(), ((Number) r[1]).longValue(), ((Number) r[2]).longValue(),
                ((Number) r[3]).longValue(), Boolean.TRUE.equals(r[4]), (String) r[5]);
    }

    private void datTenant(long tenantId) {
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
    }

    static String cat(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** Trường của một sự kiện nhận diện, đã đọc từ payload bridge. */
    public record SuKienMay(Long bridgeEventId, String deviceSn, String eventType, String recordId, String personId,
                            String personName, String customId, String personType, String verifyStatus,
                            BigDecimal similarity, String direction, OffsetDateTime eventTime, boolean isResend) {
    }
}
