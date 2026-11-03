package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lead.NguonViews;
import vn.vfl.crm.entity.customer.LeadSource;
import vn.vfl.crm.entity.customer.SourceDetail;
import vn.vfl.crm.exception.ProblemException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static vn.vfl.crm.service.crm.lead.LeadFlow.str;
import static vn.vfl.crm.service.crm.lead.LeadFlow.trimToNull;

/**
 * Danh mục nguồn lead: nguồn (lead_sources) → nguồn chi tiết (source_details).
 *
 * Luật:
 * <ul>
 *   <li>Không xoá, chỉ ẩn. Ẩn = không hiện ở form thêm lead; lead cũ giữ nguyên và vẫn lên báo cáo.</li>
 *   <li>Mã viết hoa, chỉ chữ/số/gạch dưới, không đổi sau khi tạo (báo cáo và frontend bám mã).
 *       Bỏ trống mã thì sinh từ tên.</li>
 *   <li>PAGE và DATA_REPORT là hai nguồn của Lead Flow — không ẩn được.</li>
 *   <li>Ẩn nguồn cha thì các chi tiết của nó cũng không hiện ở form (danh mục lead lọc theo cha).</li>
 * </ul>
 */
@Service
public class LeadNguonService {

    /** V55: bật / tắt ở màn Vai trò & quyền bằng LEAD_SOURCE_MANAGE (cấp sẵn ADMIN, DIRECTOR, MANAGER). ADMIN luôn giữ
        để không tự khoá danh mục. */
    static final String GHI = "hasRole('ADMIN') or hasAuthority('LEAD_SOURCE_MANAGE')";

    static final Set<String> NGUON_CO_DINH = Set.of("PAGE", "DATA_REPORT");
    private static final Pattern MA = Pattern.compile("^[A-Z0-9_]+$");

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;

    public LeadNguonService(LeadActorResolver actors) {
        this.actors = actors;
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(LeadQueryService.READ)
    public NguonViews.DanhMucNguon danhSach() {
        LeadActorResolver.Actor actor = actors.current();
        Long t = actor.tenantId();

        Map<Long, Long> leadTheoNguon = dem("select source_id, count(*) from leads where tenant_id = :t "
                + "and source_id is not null group by source_id", t);
        Map<Long, Long> leadTheoChiTiet = dem("select source_detail_id, count(*) from leads where tenant_id = :t "
                + "and source_detail_id is not null group by source_detail_id", t);

        List<SourceDetail> chiTiet = em.createQuery("select d from SourceDetail d left join fetch d.source "
                        + "where d.tenant.id = :t order by d.id", SourceDetail.class)
                .setParameter("t", t).getResultList();
        Map<Long, List<NguonViews.ChiTietQuanLy>> theoCha = new HashMap<>();
        List<NguonViews.ChiTietQuanLy> moCoi = new ArrayList<>();
        for (SourceDetail d : chiTiet) {
            NguonViews.ChiTietQuanLy v = chiTietView(d, leadTheoChiTiet.getOrDefault(d.getId(), 0L));
            if (d.getSource() == null) moCoi.add(v);
            else theoCha.computeIfAbsent(d.getSource().getId(), k -> new ArrayList<>()).add(v);
        }

        List<NguonViews.NguonQuanLy> nguon = em.createQuery(
                        "select s from LeadSource s where s.tenant.id = :t order by s.id", LeadSource.class)
                .setParameter("t", t).getResultList().stream()
                .map(s -> new NguonViews.NguonQuanLy(str(s.getId()), s.getCode(), s.getName(),
                        Boolean.TRUE.equals(s.getIsActive()), NGUON_CO_DINH.contains(s.getCode()),
                        leadTheoNguon.getOrDefault(s.getId(), 0L),
                        theoCha.getOrDefault(s.getId(), List.of())))
                .toList();
        return new NguonViews.DanhMucNguon(nguon, moCoi);
    }

    /* ════════════════════════ Nguồn ════════════════════════ */

    @Transactional
    @PreAuthorize(GHI)
    public NguonViews.DanhMucNguon taoNguon(NguonViews.TaoNguon in) {
        LeadActorResolver.Actor actor = actors.current();
        String ten = ten(in == null ? null : in.ten(), 120);
        String ma = ma(in.ma(), ten, 30);
        long trung = (Long) em.createQuery("select count(s) from LeadSource s where s.tenant.id = :t and s.code = :c")
                .setParameter("t", actor.tenantId()).setParameter("c", ma).getSingleResult();
        if (trung > 0) throw ProblemException.field(409, "Mã nguồn đã có.", "ma", "Mã " + ma + " đã có.");
        em.persist(LeadSource.builder().tenant(actor.tenant()).code(ma).name(ten).isActive(true).build());
        em.flush();
        return danhSach();
    }

    @Transactional
    @PreAuthorize(GHI)
    public NguonViews.DanhMucNguon suaNguon(String id, NguonViews.SuaNguon in) {
        LeadActorResolver.Actor actor = actors.current();
        LeadSource s = nguon(actor, id);
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        if (in.ten() != null) s.setName(ten(in.ten(), 120));
        if (in.dangDung() != null) {
            if (!in.dangDung() && NGUON_CO_DINH.contains(s.getCode())) {
                throw ProblemException.field(409, "Nguồn " + s.getName() + " là nguồn của Lead Flow, không ẩn được.",
                        "dangDung", "Không ẩn được nguồn này.");
            }
            s.setIsActive(in.dangDung());
        }
        em.flush();
        return danhSach();
    }

    /* ════════════════════════ Nguồn chi tiết ════════════════════════ */

    @Transactional
    @PreAuthorize(GHI)
    public NguonViews.DanhMucNguon taoChiTiet(String nguonId, NguonViews.TaoChiTiet in) {
        LeadActorResolver.Actor actor = actors.current();
        LeadSource s = nguon(actor, nguonId);
        String ten = ten(in == null ? null : in.ten(), 150);
        String ma = ma(in.ma(), ten, 40);
        kiemTrungChiTiet(actor.tenantId(), s.getId(), ma, null);
        em.persist(SourceDetail.builder().tenant(actor.tenant()).source(s).code(ma).name(ten).isActive(true).build());
        em.flush();
        return danhSach();
    }

    @Transactional
    @PreAuthorize(GHI)
    public NguonViews.DanhMucNguon suaChiTiet(String id, NguonViews.SuaChiTiet in) {
        LeadActorResolver.Actor actor = actors.current();
        Long did = LeadFlow.parseIdOrNull(id);
        SourceDetail d = did == null ? null : em.find(SourceDetail.class, did);
        if (d == null || !d.getTenant().getId().equals(actor.tenantId())) {
            throw ProblemException.notFound("Không tìm thấy nguồn chi tiết.");
        }
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        if (in.ten() != null) d.setName(ten(in.ten(), 150));
        if (trimToNull(in.nguonId()) != null) {
            LeadSource cha = nguon(actor, in.nguonId());
            if (d.getSource() == null || !d.getSource().getId().equals(cha.getId())) {
                kiemTrungChiTiet(actor.tenantId(), cha.getId(), d.getCode(), d.getId());
                d.setSource(cha);
            }
        }
        if (in.dangDung() != null) d.setIsActive(in.dangDung());
        em.flush();
        return danhSach();
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private LeadSource nguon(LeadActorResolver.Actor actor, String id) {
        Long sid = LeadFlow.parseIdOrNull(id);
        LeadSource s = sid == null ? null : em.find(LeadSource.class, sid);
        if (s == null || !s.getTenant().getId().equals(actor.tenantId())) {
            throw ProblemException.notFound("Không tìm thấy nguồn.");
        }
        return s;
    }

    private void kiemTrungChiTiet(Long tenantId, Long nguonId, String ma, Long tru) {
        long trung = (Long) em.createQuery("select count(d) from SourceDetail d where d.tenant.id = :t "
                        + "and d.source.id = :s and d.code = :c and d.id <> :tru")
                .setParameter("t", tenantId).setParameter("s", nguonId).setParameter("c", ma)
                .setParameter("tru", tru == null ? -1L : tru)
                .getSingleResult();
        if (trung > 0) {
            throw ProblemException.field(409, "Nguồn này đã có chi tiết mã " + ma + ".", "ma", "Mã " + ma + " đã có.");
        }
    }

    private static String ten(String ten, int max) {
        String v = trimToNull(ten);
        if (v == null) throw ProblemException.field(400, "Thông tin chưa hợp lệ.", "ten", "Nhập tên.");
        if (v.length() > max) {
            throw ProblemException.field(400, "Thông tin chưa hợp lệ.", "ten", "Tên tối đa " + max + " ký tự.");
        }
        return v;
    }

    /** Mã người dùng nhập (viết hoa lại) hoặc sinh từ tên: "Hội chợ Q7" → HOI_CHO_Q7. */
    static String ma(String ma, String ten, int max) {
        String v = trimToNull(ma);
        if (v == null) {
            v = LeadFlow.boDau(ten).toUpperCase().replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
            if (v.length() > max) v = v.substring(0, max).replaceAll("_+$", "");
            if (v.isEmpty()) throw ProblemException.field(400, "Thông tin chưa hợp lệ.", "ma", "Nhập mã.");
            return v;
        }
        v = v.toUpperCase();
        if (!MA.matcher(v).matches()) {
            throw ProblemException.field(400, "Thông tin chưa hợp lệ.", "ma", "Mã chỉ gồm chữ không dấu, số và dấu _.");
        }
        if (v.length() > max) {
            throw ProblemException.field(400, "Thông tin chưa hợp lệ.", "ma", "Mã tối đa " + max + " ký tự.");
        }
        return v;
    }

    private static NguonViews.ChiTietQuanLy chiTietView(SourceDetail d, long soLead) {
        return new NguonViews.ChiTietQuanLy(str(d.getId()),
                d.getSource() == null ? null : str(d.getSource().getId()),
                d.getCode(), d.getName(), !Boolean.FALSE.equals(d.getIsActive()), soLead);
    }

    private Map<Long, Long> dem(String sql, Long tenantId) {
        Map<Long, Long> out = new HashMap<>();
        for (Object row : em.createNativeQuery(sql).setParameter("t", tenantId).getResultList()) {
            Object[] r = (Object[]) row;
            out.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
        }
        return out;
    }
}
