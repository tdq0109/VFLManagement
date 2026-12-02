package vn.vfl.crm.service.ungdung;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.ungdung.UngDungViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.lichpt.LichPtService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Lịch PT cho Mini App. Chỉ làm hai việc rồi giao cho {@link LichPtService}: kiểm "đúng người, đúng
 * gói, đúng buổi" và thu gọn dữ liệu trả về. Luật đặt / đổi / huỷ / trừ buổi vẫn ở một chỗ.
 */
@Service
public class UngDungService {

    private static final ZoneId VN = ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
    private static final int LICH_SU_NGAY = 60;
    private static final List<String> NUT_HOI_VIEN = List.of("doi-lich", "huy");
    private static final List<String> NUT_HLV = List.of("xac-nhan", "hoan-thanh", "vang");

    @PersistenceContext
    private EntityManager em;

    private final LichPtService lichPt;

    public UngDungService(LichPtService lichPt) {
        this.lichPt = lichPt;
    }

    /* ════════════════════════ Hội viên ════════════════════════ */

    @Transactional(readOnly = true)
    public UngDungViews.ToiLa toiLa(UngDungDanhTinh.NguoiDung nd) {
        boolean hlv = UngDungDanhTinh.HLV.equals(nd.vaiTro());
        String ten = (String) em.createNativeQuery("select full_name from " + (hlv ? "employees" : "customers")
                        + " where tenant_id = :t and id = :id")
                .setParameter("t", TenantContext.getCurrentTenantId()).setParameter("id", nd.id()).getSingleResult();
        List<UngDungViews.Goi> goi = hlv ? List.of()
                : lichPt.goiCuaKhach(nd.id()).stream().map(UngDungService::goiView).toList();
        return new UngDungViews.ToiLa(nd.vaiTro(), ten, goi);
    }

    /** HLV dạy được ở CLB của gói. */
    @Transactional(readOnly = true)
    public List<UngDungViews.Hlv> dsHlv(UngDungDanhTinh.NguoiDung nd, String goiId) {
        LichPtViews.GoiPt g = goiCuaToi(nd, goiId, null);
        return lichPt.danhMuc(g.locationId()).hlv().stream()
                .map(h -> new UngDungViews.Hlv(h.id(), h.hoTen())).toList();
    }

    @Transactional(readOnly = true)
    public LichPtViews.KetQuaKhungTrong khungTrong(UngDungDanhTinh.NguoiDung nd, String goiId, String hlvId,
                                                   String ngay, Integer thoiLuong) {
        LichPtViews.GoiPt g = goiCuaToi(nd, goiId, null);
        if (LeadFlow.trimToNull(hlvId) == null) {
            throw ProblemException.field(400, "Chọn HLV.", "hlvId", "Chọn HLV.");
        }
        return lichPt.khungTrong(g.locationId(), hlvId, ngay, ngay, thoiLuong);
    }

    @Transactional(readOnly = true)
    public List<UngDungViews.Buoi> buoiCuaToi(UngDungDanhTinh.NguoiDung nd) {
        hoiVien(nd);
        return lichPt.buoiCuaKhach(nd.id(), OffsetDateTime.now().minusDays(LICH_SU_NGAY)).stream()
                .map(b -> buoiView(b, false)).toList();
    }

    @Transactional
    public UngDungViews.Buoi datLich(UngDungDanhTinh.NguoiDung nd, UngDungViews.DatLich in) {
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin đặt lịch.");
        LichPtViews.GoiPt g = goiCuaToi(nd, in.goiId(), in.participantId());
        canCoCa(g.locationId(), in.hlvId(), in.batDau());
        return buoiView(lichPt.datLich(new LichPtViews.DatLich(g.entitlementId(), g.participantId(), in.hlvId(),
                in.batDau(), in.thoiLuongPhut(), g.locationId(), in.ghiChu(), "goi")), false);
    }

    @Transactional
    public UngDungViews.Buoi doiLich(UngDungDanhTinh.NguoiDung nd, String buoiId, UngDungViews.DoiLich in) {
        hoiVien(nd);
        Object[] b = buoiCuaNguoi("b.customer_id", nd.id(), buoiId);
        if (in == null) throw ProblemException.badRequest("Thiếu giờ mới.");
        canCoCa(String.valueOf(b[0]), String.valueOf(b[1]), in.batDau());
        return buoiView(lichPt.doiLich(buoiId,
                new LichPtViews.DoiLich(in.batDau(), null, null, "Hội viên đổi lịch trên app")), false);
    }

    @Transactional
    public UngDungViews.Buoi huy(UngDungDanhTinh.NguoiDung nd, String buoiId, UngDungViews.Huy in) {
        hoiVien(nd);
        buoiCuaNguoi("b.customer_id", nd.id(), buoiId);
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        return buoiView(lichPt.huy(buoiId, new LichPtViews.GhiChu(
                "Hội viên huỷ trên app" + (lyDo == null ? "" : ": " + lyDo))), false);
    }

    /* ════════════════════════ HLV ════════════════════════ */

    @Transactional(readOnly = true)
    public List<UngDungViews.Buoi> lichHlv(UngDungDanhTinh.NguoiDung nd, String tuNgay, String denNgay) {
        hlv(nd);
        return lichPt.lich(tuNgay, denNgay, null, String.valueOf(nd.id())).buoi().stream()
                .map(b -> buoiView(b, true)).toList();
    }

    @Transactional
    public UngDungViews.Buoi xacNhan(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        buoiCuaHlv(nd, buoiId);
        return buoiView(lichPt.xacNhan(buoiId), true);
    }

    @Transactional
    public UngDungViews.Buoi hoanThanh(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        buoiCuaHlv(nd, buoiId);
        return buoiView(lichPt.hoanThanh(buoiId, null), true);
    }

    @Transactional
    public UngDungViews.Buoi vang(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        buoiCuaHlv(nd, buoiId);
        return buoiView(lichPt.vang(buoiId, null), true);
    }

    /* ════════════════════════ Kiểm "đúng người" ════════════════════════ */

    private static void hoiVien(UngDungDanhTinh.NguoiDung nd) {
        if (!UngDungDanhTinh.HOI_VIEN.equals(nd.vaiTro())) {
            throw new ProblemException(403, "Chức năng dành cho hội viên.");
        }
    }

    private static void hlv(UngDungDanhTinh.NguoiDung nd) {
        if (!UngDungDanhTinh.HLV.equals(nd.vaiTro())) throw new ProblemException(403, "Chức năng dành cho HLV.");
    }

    private void buoiCuaHlv(UngDungDanhTinh.NguoiDung nd, String buoiId) {
        hlv(nd);
        buoiCuaNguoi("ss.employee_id", nd.id(), buoiId);
    }

    /** Gói của chính hội viên. Gói người khác trả 404, không lộ là có. */
    private LichPtViews.GoiPt goiCuaToi(UngDungDanhTinh.NguoiDung nd, String goiId, String participantId) {
        hoiVien(nd);
        String p = LeadFlow.trimToNull(participantId);
        return lichPt.goiCuaKhach(nd.id()).stream()
                .filter(g -> g.entitlementId().equals(goiId) && (p == null || g.participantId().equals(p)))
                .findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy gói PT."));
    }

    /** CLB và HLV của buổi PT thuộc người này. {@code cot} là hằng trong lớp, không lấy từ request. */
    private Object[] buoiCuaNguoi(String cot, long id, String buoiId) {
        List<?> ds = em.createNativeQuery("select s.branch_id, ss.employee_id from bookings b"
                        + " join sessions s on s.id = b.session_id and s.session_kind = 'pt'"
                        + " join session_staff ss on ss.session_id = s.id"
                        + " where b.tenant_id = :t and b.id = :b and " + cot + " = :id")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("b", LeadFlow.parseId(buoiId, "buổi PT"))
                .setParameter("id", id)
                .getResultList();
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi PT.");
        return (Object[]) ds.getFirst();
    }

    /**
     * Trên CRM, ngày HLV chưa xếp ca thì lễ tân vẫn đặt tay được. Hội viên tự đặt thì không: chỉ nhận
     * ngày HLV đã có ca. Giờ trong ca, trùng lịch, giờ CLB vẫn do LichPtService kiểm.
     */
    private void canCoCa(String locationId, String hlvId, String batDau) {
        OffsetDateTime bd = LeadFlow.parseTime(batDau, "batDau", VN);
        if (bd == null || LeadFlow.trimToNull(hlvId) == null) return; // LichPtService báo lỗi đúng ô
        LocalDate ngay = bd.atZoneSameInstant(VN).toLocalDate();
        if (!lichPt.khungTrong(locationId, hlvId, ngay.toString(), ngay.toString(), null).chuaXepCa().isEmpty()) {
            throw ProblemException.field(409, "HLV chưa có ca làm ngày này.", "batDau",
                    "HLV chưa có ca làm ngày này, hãy chọn ngày khác.");
        }
    }

    private static UngDungViews.Goi goiView(LichPtViews.GoiPt g) {
        return new UngDungViews.Goi(g.entitlementId(), g.participantId(),
                g.tenGoi() != null ? g.tenGoi() : g.tenDichVu(), g.trangThaiGoi(), g.hlvPhuTrachId(),
                g.hlvPhuTrachTen(), g.locationId(), g.locationTen(), g.khongGioiHan(), g.tong(), g.daDung(),
                g.conLai(), g.khaDung(), g.hetHan(), g.datDuoc());
    }

    private static UngDungViews.Buoi buoiView(LichPtViews.BuoiPt b, boolean choHlv) {
        List<String> nut = choHlv ? NUT_HLV : NUT_HOI_VIEN;
        return new UngDungViews.Buoi(b.id(), b.entitlementId(), b.hlvId(), b.hlvTen(), choHlv ? b.khachTen() : null,
                b.locationId(), b.locationTen(), b.batDau(), b.ketThuc(), b.trangThai(), b.loaiBuoi(), b.daTruBuoi(),
                b.hanDoiLich(), b.thaoTac().stream().filter(nut::contains).toList());
    }
}
