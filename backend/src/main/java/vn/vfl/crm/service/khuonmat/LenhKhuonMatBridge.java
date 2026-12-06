package vn.vfl.crm.service.khuonmat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.exception.ProblemException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phía face-bridge của hàng đợi lệnh đăng ký khuôn mặt (V61) — chạy KHÔNG có phiên đăng nhập.
 *
 * <p>CRM trên VPS không gọi được vào LAN của CLB, nên bridge chủ động hỏi: {@link #lay} trả lệnh đang chờ của các
 * máy bridge phục vụ (đánh dấu {@code sent}); bridge gửi {@code EditPerson} kèm ảnh qua MQTT rồi gọi
 * {@link #ketQua}. Lệnh {@code delete_person} (V62, rút đồng ý) gửi {@code DelPerson} theo customId. Như {@link ThietBiKhuonMatGhi}, lớp này nằm ngoài {@code TenantContextAspect}: mỗi hàm tự đặt
 * {@code crm.tenant_id} theo tenant của MÁY (tra bằng SN đã ký HMAC) nên RLS vẫn áp.
 *
 * <p>Lệnh {@code sent} quá {@value #GIAY_GUI_LAI} giây chưa có kết quả (bridge khởi động lại giữa chừng) được trả lại;
 * sau {@value #SO_LAN_TOI_DA} lần thì ghi {@code failed / timeout}.
 */
@Component
@Slf4j
public class LenhKhuonMatBridge {

    static final int GIAY_GUI_LAI = 120;
    static final int SO_LAN_TOI_DA = 3;
    /** Độ dài tên trên máy — máy hiện lưu tên không dấu (Timesoft), giữ cùng kiểu. */
    static final int TEN_TOI_DA = 32;

    @PersistenceContext
    private EntityManager em;

    /** Lệnh gửi cho bridge: {@code operator} + {@code info} của MQTT (bridge thêm facesluiceId, messageId). */
    public record LenhChoBridge(String id, String deviceSn, String operator, Map<String, Object> info) {
    }

    @Transactional
    public List<LenhChoBridge> lay(ThietBiKhuonMatGhi.May may, int toiDa) {
        datTenant(may.tenantId());
        em.createNativeQuery("""
                        update face_device_commands
                           set status = 'failed', result_code = 'timeout', done_at = now(),
                               result_detail = 'Bridge đã lấy lệnh ' || attempts || ' lần nhưng không báo kết quả'
                         where tenant_id = :t and device_id = :d and status = 'sent' and attempts >= :max
                           and sent_at < now() - make_interval(secs => :g)""")
                .setParameter("t", may.tenantId()).setParameter("d", may.id())
                .setParameter("max", SO_LAN_TOI_DA).setParameter("g", GIAY_GUI_LAI).executeUpdate();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        update face_device_commands c
                           set status = 'sent', attempts = c.attempts + 1, sent_at = now()
                         where c.id in (select id from face_device_commands
                                         where tenant_id = :t and device_id = :d
                                           and (status = 'pending'
                                                or (status = 'sent' and sent_at < now() - make_interval(secs => :g)))
                                         order by id limit :n for update skip locked)
                        returning c.id, c.custom_id, c.person_name, c.photo, c.command, c.customer_id, c.employee_id""")
                .setParameter("t", may.tenantId()).setParameter("d", may.id())
                .setParameter("g", GIAY_GUI_LAI).setParameter("n", Math.max(1, Math.min(toiDa, 5)))
                .getResultList();
        List<LenhChoBridge> ra = new ArrayList<>();
        for (Object[] r : rows) {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("customId", r[1]);
            if ("delete_person".equals(r[4])) {
                // Firmware FaceGate/4.0.0: DeletePerson trả 409 "not support"; DelPerson theo customId xoá được (16/11).
                ra.add(new LenhChoBridge(String.valueOf(r[0]), may.sn(), "DelPerson", info));
                continue;
            }
            info.put("name", tenTrenMay((String) r[2]));
            info.put("personType", 0);
            thongTinNguoi(may.tenantId(), (Number) r[5], (Number) r[6], info);
            if ("capture_face".equals(r[4])) {
                // The device takes the photo itself (Hikvision CaptureFaceData); the bridge returns it with the result.
                ra.add(new LenhChoBridge(String.valueOf(r[0]), may.sn(), "CaptureFace", info));
                continue;
            }
            info.put("pic", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString((byte[]) r[3]));
            ra.add(new LenhChoBridge(String.valueOf(r[0]), may.sn(), "EditPerson", info));
        }
        ra.sort(java.util.Comparator.comparingLong(x -> Long.parseLong(x.id())));
        if (!ra.isEmpty()) log.info("Máy {} — bridge lấy {} lệnh đăng ký mặt", may.sn(), ra.size());
        return ra;
    }

    /**
     * Kết quả máy trả. Thành công thì ghép sẵn người trên máy ({@code personId}) với khách / nhân viên của lệnh
     * ({@code matched_by = 'crm_register'}).
     *
     * @return trạng thái mới, hoặc null nếu lệnh không tồn tại / không ở trạng thái {@code sent}
     */
    @Transactional
    public String ketQua(ThietBiKhuonMatGhi.May may, long lenhId, boolean ok, String ma, String chiTiet,
                         String personId) {
        return ketQua(may, lenhId, ok, ma, chiTiet, personId, null);
    }

    /**
     * {@code photoBase64}: ảnh máy tự chụp (lệnh {@code capture_face}). Thành công thì ảnh thành ảnh duy nhất của hồ sơ
     * và dòng lệnh đổi thành {@code upsert_person} kèm ảnh, để rút đồng ý / đẩy hồ sơ dùng như lệnh đăng ký thường.
     */
    @Transactional
    public String ketQua(ThietBiKhuonMatGhi.May may, long lenhId, boolean ok, String ma, String chiTiet,
                         String personId, String photoBase64) {
        datTenant(may.tenantId());
        String pid = ThietBiKhuonMatGhi.cat(personId, 40);
        if (pid != null && "0".equals(pid)) pid = null;
        List<?> lenh = em.createNativeQuery("select command, custom_id from face_device_commands where tenant_id = :t and device_id = :d and id = :id")
                .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("id", lenhId).getResultList();
        if (lenh.isEmpty()) return null;
        boolean xoa = "delete_person".equals(((Object[]) lenh.getFirst())[0]);
        boolean capture = "capture_face".equals(((Object[]) lenh.getFirst())[0]);
        byte[] photo = null;
        if (capture && ok) {
            try {
                photo = ThietBiKhuonMatService.readDevicePhoto(photoBase64);
            } catch (ProblemException e) {
                ok = false;
                ma = "photo";
                chiTiet = "Máy chụp xong nhưng ảnh không dùng được: " + e.getMessage();
            }
        }
        String maKh = (String) ((Object[]) lenh.getFirst())[1];
        // Xoá người máy không còn ("can't find customId's person") = đã đạt mục đích.
        if (xoa && !ok && chiTiet != null && chiTiet.toLowerCase().contains("can't find")) ok = true;
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        update face_device_commands
                           set status = :s, result_code = cast(:ma as varchar), result_detail = cast(:ct as text),
                               device_person_id = cast(:pid as varchar), done_at = now()
                         where tenant_id = :t and device_id = :d and id = :id and status = 'sent'
                        returning person_name, customer_id, employee_id, created_by""")
                .setParameter("s", ok ? "done" : "failed").setParameter("ma", ThietBiKhuonMatGhi.cat(ma, 20))
                .setParameter("ct", ThietBiKhuonMatGhi.cat(chiTiet, 2000)).setParameter("pid", pid)
                .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("id", lenhId)
                .getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = rows.getFirst();
        if (photo != null) savePhotoFromDevice(may.tenantId(), may.id(), lenhId, photo);
        if (ok && xoa) {
            // Người đã rời máy: gỡ ghép để personId cũ (nếu máy cấp lại) không trỏ nhầm về người này.
            em.createNativeQuery("""
                            delete from face_device_persons
                             where tenant_id = :t and device_id = :d and device_person_id in (
                                   select device_person_id from face_device_commands
                                    where tenant_id = :t and device_id = :d and custom_id = :c
                                      and command = 'upsert_person' and device_person_id is not null)""")
                    .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("c", maKh).executeUpdate();
        } else if (ok && pid != null) {
            em.createNativeQuery("""
                            insert into face_device_persons (tenant_id, device_id, device_person_id, device_person_name,
                                   customer_id, employee_id, matched_by, created_by)
                            values (:t, :d, :p, :n, cast(:c as bigint), cast(:e as bigint), 'crm_register',
                                    cast(:u as bigint))
                            on conflict (device_id, device_person_id) do update
                               set customer_id = excluded.customer_id, employee_id = excluded.employee_id,
                                   matched_by = 'crm_register', device_person_name = excluded.device_person_name,
                                   created_by = excluded.created_by, updated_at = now()""")
                    .setParameter("t", may.tenantId()).setParameter("d", may.id()).setParameter("p", pid)
                    .setParameter("n", tenTrenMay((String) r[0])).setParameter("c", r[1]).setParameter("e", r[2])
                    .setParameter("u", r[3]).executeUpdate();
        }
        log.info("Máy {} — lệnh đăng ký mặt {}: {} ({} {})", may.sn(), lenhId, ok ? "done" : "failed", ma, chiTiet);
        return ok ? "done" : "failed";
    }

    /** capture_face done: the photo becomes the profile's only (main) photo; the command turns into a done upsert. */
    private void savePhotoFromDevice(long tenantId, long deviceId, long commandId, byte[] photo) {
        em.createNativeQuery("""
                        update face_device_commands set command = 'upsert_person', photo = :a
                         where tenant_id = :t and device_id = :d and id = :id""")
                .setParameter("a", photo).setParameter("t", tenantId).setParameter("d", deviceId)
                .setParameter("id", commandId).executeUpdate();
        em.createNativeQuery("""
                        delete from face_profile_photos
                         where tenant_id = :t and profile_id = (select profile_id from face_device_commands where id = :id)""")
                .setParameter("t", tenantId).setParameter("id", commandId).executeUpdate();
        em.createNativeQuery("""
                        insert into face_profile_photos (tenant_id, profile_id, seq, photo)
                        select tenant_id, profile_id, 1, :a from face_device_commands
                         where tenant_id = :t and id = :id and profile_id is not null""")
                .setParameter("a", photo).setParameter("t", tenantId).setParameter("id", commandId).executeUpdate();
        em.createNativeQuery("""
                        update face_profiles set main_photo_seq = 1, updated_at = now()
                         where tenant_id = :t and id = (select profile_id from face_device_commands where id = :id)""")
                .setParameter("t", tenantId).setParameter("id", commandId).executeUpdate();
    }

    /** Tên ghi lên máy: bỏ dấu tiếng Việt, gọn khoảng trắng, tối đa {@value #TEN_TOI_DA} ký tự. */
    /**
     * Ngày sinh, SĐT, giới tính của khách / nhân viên lên máy (trường {@code birthday}, {@code telnum1},
     * {@code gender} của EditPerson — cùng tên trường SearchPersonList trả về). Không gửi thì máy tự lấy ngày sinh
     * = ngày đăng ký và để trống SĐT. Thiếu dữ liệu trong CRM thì bỏ trường đó.
     */
    void thongTinNguoi(long tenantId, Number khachId, Number nhanVienId, Map<String, Object> info) {
        if (khachId == null && nhanVienId == null) return;
        String bang = khachId != null ? "customers" : "employees";
        @SuppressWarnings("unchecked")
        List<Object[]> ds = em.createNativeQuery("select date_of_birth, phone, gender from " + bang
                        + " where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", (khachId != null ? khachId : nhanVienId).longValue())
                .getResultList();
        if (ds.isEmpty()) return;
        Object[] r = ds.getFirst();
        if (r[0] != null) info.put("birthday", r[0].toString().substring(0, 10));
        String sdt = soDienThoai((String) r[1]);
        if (sdt != null) info.put("telnum1", sdt);
        Integer gt = gioiTinh((String) r[2]);
        if (gt != null) info.put("gender", gt);
    }

    /** Chỉ giữ chữ số và dấu + đầu; tối đa 20 ký tự. */
    static String soDienThoai(String sdt) {
        if (sdt == null) return null;
        String s = sdt.strip();
        String so = (s.startsWith("+") ? "+" : "") + s.replaceAll("[^0-9]", "");
        if (so.replace("+", "").isEmpty()) return null;
        return so.length() > 20 ? so.substring(0, 20) : so;
    }

    /** Máy: 0 = Nam, 1 = Nữ. CRM: male / female (dữ liệu cũ có thể là Nam / Nữ). Khác / trống → không gửi. */
    static Integer gioiTinh(String g) {
        if (g == null) return null;
        String s = java.text.Normalizer.normalize(g.strip().toLowerCase(java.util.Locale.ROOT),
                java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return switch (s) {
            case "male", "m", "nam" -> 0;
            case "female", "f", "nu" -> 1;
            default -> null;
        };
    }

    static String tenTrenMay(String ten) {
        if (ten == null) return "";
        String s = Normalizer.normalize(ten.replace('Đ', 'D').replace('đ', 'd'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^\\x20-\\x7E]", "").replaceAll("\\s+", " ").trim();
        return s.length() > TEN_TOI_DA ? s.substring(0, TEN_TOI_DA).trim() : s;
    }

    private void datTenant(long tenantId) {
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
    }
}
