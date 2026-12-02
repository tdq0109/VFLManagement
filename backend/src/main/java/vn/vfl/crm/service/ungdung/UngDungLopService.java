package vn.vfl.crm.service.ungdung;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lopnhom.LopNhomViews;
import vn.vfl.crm.dto.ungdung.UngDungViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.lopnhom.LopNhomService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Lớp nhóm cho Mini App: đăng ký TỪNG BUỔI. Điều kiện gói, sĩ số, chống đăng ký trùng vẫn ở
 * {@link LopNhomService}; ở đây chỉ kiểm "đúng người, đúng buổi", hạn hội viên tự huỷ và thu gọn dữ liệu.
 */
@Service
public class UngDungLopService {

    private static final int SO_NGAY = 14;

    @PersistenceContext
    private EntityManager em;

    private final LopNhomService lopNhom;

    public UngDungLopService(LopNhomService lopNhom) {
        this.lopNhom = lopNhom;
    }

    /* Buổi lớp từ giờ tới SO_NGAY ngày. :c = hội viên (0 khi xem theo HLV), :e = HLV (0 khi xem theo hội viên). */
    private static final String SQL_BUOI = """
            select s.id as id, s.name as ten, cc.name as danh_muc, cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from s.ends_at) * 1000) as bigint) as ket_thuc, e.full_name as hlv, sp.name as studio,
                   b.name as clb, s.status as trang_thai,
                   s.capacity as si_so,
                   (select count(*) from class_registrations r where r.tenant_id = s.tenant_id and r.series_id = s.series_id
                       and r.status = 'registered' and (r.session_id is null or r.session_id = s.id)) as so_dk,
                   (select case when r.session_id is null then 'ca-khoa' else 'buoi' end from class_registrations r
                     where r.tenant_id = s.tenant_id and r.series_id = s.series_id and r.customer_id = :c
                       and r.status = 'registered' and (r.session_id is null or r.session_id = s.id)
                     order by r.session_id nulls first limit 1) as cua_toi,
                   cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) - cs.cancel_cutoff_minutes * 60000 as han_huy,
                   s.branch_id as clb_id
              from sessions s
              join class_series cs on cs.id = s.series_id
              join branches b on b.id = s.branch_id
              left join class_categories cc on cc.id = cs.category_id
              left join spaces sp on sp.id = s.space_id
              left join lateral (select e2.full_name from session_staff ss join employees e2 on e2.id = ss.employee_id
                                  where ss.session_id = s.id order by ss.id limit 1) e on true
             where s.tenant_id = :t and s.session_kind = 'group_class' and s.ends_at > now()
               and s.starts_at < now() + make_interval(days => """ + SO_NGAY + """
            )
            """;

    /* ════════════════════════ Hội viên ════════════════════════ */

    /** Buổi ở CLB mình học được, cộng buổi mình đã đăng ký (kể cả đã bị huỷ, để biết mà không tới). */
    @Transactional(readOnly = true)
    public List<UngDungViews.LopBuoi> lopCuaToi(UngDungDanhTinh.NguoiDung nd) {
        hoiVien(nd);
        List<Long> hocDuoc = lopNhom.clbHocDuoc(nd.id());
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("select * from (" + SQL_BUOI + """
                        ) z where (z.trang_thai = 'scheduled' and z.clb_id = any(cast(:ds as bigint[])))
                               or z.cua_toi is not null
                        order by 4, 1""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("c", nd.id())
                .setParameter("ds", hocDuoc.toArray(new Long[0])).getResultList();
        long bayGio = System.currentTimeMillis();
        return rows.stream().map(r -> {
            String cuaToi = (String) r[11];
            List<String> nut = new ArrayList<>();
            if ("scheduled".equals(r[8]) && lng(r[3]) > bayGio) {
                if (cuaToi == null && lng(r[10]) < lng(r[9])) nut.add("dang-ky");
                if ("buoi".equals(cuaToi) && bayGio <= lng(r[12])) nut.add("huy");
            }
            return view(r, cuaToi, iso(r[12]), nut);
        }).toList();
    }

    @Transactional
    public void dangKy(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        hoiVien(nd);
        lopNhom.taoDangKyBuoi(buoiId, new LopNhomViews.TaoDangKy(String.valueOf(nd.id())));
    }

    /** Hội viên chỉ tự huỷ đăng ký lẻ của chính mình, trước hạn của lớp. */
    @Transactional
    public void huy(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        hoiVien(nd);
        List<?> ds = em.createNativeQuery("""
                        select r.id, r.session_id,
                               cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) - cs.cancel_cutoff_minutes * 60000
                          from sessions s
                          join class_series cs on cs.id = s.series_id
                          join class_registrations r on r.tenant_id = s.tenant_id and r.series_id = s.series_id
                               and r.status = 'registered' and (r.session_id is null or r.session_id = s.id)
                         where s.tenant_id = :t and s.id = :s and r.customer_id = :c
                         order by r.session_id nulls last limit 1""")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("s", LeadFlow.parseId(buoiId, "buổi lớp")).setParameter("c", nd.id()).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Bạn chưa đăng ký buổi này.");
        Object[] r = (Object[]) ds.getFirst();
        if (r[1] == null) throw ProblemException.conflict("Bạn đăng ký cả khoá. Liên hệ CLB nếu muốn nghỉ.");
        if (System.currentTimeMillis() > lng(r[2])) {
            throw ProblemException.conflict("Đã quá hạn tự huỷ buổi này. Liên hệ CLB nếu bạn không tới được.");
        }
        lopNhom.huyDangKy(String.valueOf(lng(r[0])), new LopNhomViews.LyDo("Hội viên huỷ trên app"));
    }

    /* ════════════════════════ HLV ════════════════════════ */

    @Transactional(readOnly = true)
    public List<UngDungViews.LopBuoi> lopCuaHlv(UngDungDanhTinh.NguoiDung nd) {
        hlv(nd);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SQL_BUOI + """
                           and exists (select 1 from session_staff x where x.session_id = s.id and x.employee_id = :e)
                         order by s.starts_at, s.id""")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("c", 0L)
                .setParameter("e", nd.id()).getResultList();
        return rows.stream().map(r -> view(r, null, null, List.of())).toList();
    }

    @Transactional(readOnly = true)
    public List<UngDungViews.HocVien> hocVien(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        buoiCuaHlv(nd, buoiId);
        return lopNhom.dangKyBuoi(buoiId).stream().filter(d -> "registered".equals(d.trangThai()))
                .map(d -> new UngDungViews.HocVien(d.id(), d.khachTen(), d.buoiId() == null))
                .toList();
    }

    /** Tìm hội viên đủ điều kiện để thêm. Phải gõ ít nhất 2 ký tự: không cho lật cả danh sách hội viên. */
    @Transactional(readOnly = true)
    public List<UngDungViews.HocVienChon> timHoiVien(UngDungDanhTinh.NguoiDung nd, String buoiId, String q) {
        long clb = buoiCuaHlv(nd, buoiId);
        String tim = LeadFlow.trimToNull(q);
        if (tim == null || tim.length() < 2) return List.of();
        return lopNhom.hoiVienHopLe(String.valueOf(clb), tim).stream()
                .map(h -> new UngDungViews.HocVienChon(h.khachId(), h.hoTen(), h.maKhach()))
                .toList();
    }

    @Transactional
    public void them(UngDungDanhTinh.NguoiDung nd, String buoiId, UngDungViews.ThemHocVien in) {
        buoiCuaHlv(nd, buoiId);
        lopNhom.taoDangKyBuoi(buoiId, new LopNhomViews.TaoDangKy(in == null ? null : in.khachId()));
    }

    /** HLV chỉ bỏ được đăng ký lẻ của buổi mình dạy; đăng ký cả khoá do CLB xử lý trên CRM. */
    @Transactional
    public void bo(UngDungDanhTinh.NguoiDung nd, String buoiId, String dangKyId) {
        buoiCuaHlv(nd, buoiId);
        boolean cuaBuoi = lopNhom.dangKyBuoi(buoiId).stream()
                .anyMatch(d -> d.id().equals(dangKyId) && buoiId.equals(d.buoiId()));
        if (!cuaBuoi) throw ProblemException.notFound("Không tìm thấy đăng ký lẻ của buổi này.");
        lopNhom.huyDangKy(dangKyId, new LopNhomViews.LyDo("HLV bỏ trên app"));
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    /** Buổi lớp do HLV này đứng lớp; buổi người khác trả 404. Trả CLB của buổi. */
    private long buoiCuaHlv(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        hlv(nd);
        List<?> ds = em.createNativeQuery("""
                        select s.branch_id from sessions s join session_staff ss on ss.session_id = s.id
                         where s.tenant_id = :t and s.id = :s and s.session_kind = 'group_class' and ss.employee_id = :e""")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("s", LeadFlow.parseId(buoiId, "buổi lớp")).setParameter("e", nd.id()).getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi lớp.");
        return lng(ds.getFirst());
    }

    private static UngDungViews.LopBuoi view(Object[] r, String cuaToi, String hanHuy, List<String> thaoTac) {
        return new UngDungViews.LopBuoi(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], iso(r[3]), iso(r[4]),
                (String) r[5], (String) r[6], (String) r[7], (String) r[8], (int) lng(r[9]), (int) lng(r[10]),
                cuaToi, hanHuy, thaoTac);
    }

    private static long lng(Object o) {
        return ((Number) o).longValue();
    }

    private static String iso(Object ms) {
        return Instant.ofEpochMilli(lng(ms)).toString();
    }

    private static void hoiVien(UngDungDanhTinh.NguoiDung nd) {
        if (!UngDungDanhTinh.HOI_VIEN.equals(nd.vaiTro())) {
            throw new ProblemException(403, "Chức năng dành cho hội viên.");
        }
    }

    private static void hlv(UngDungDanhTinh.NguoiDung nd) {
        if (!UngDungDanhTinh.HLV.equals(nd.vaiTro())) throw new ProblemException(403, "Chức năng dành cho HLV.");
    }
}
