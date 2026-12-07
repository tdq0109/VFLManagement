package vn.vfl.crm.controller.ungdung;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.lichpt.PtReviewViews;
import vn.vfl.crm.dto.ungdung.UngDungViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.UngDungAuthFilter;
import vn.vfl.crm.service.ungdung.UngDungDanhTinh;
import vn.vfl.crm.service.ungdung.UngDungLopService;
import vn.vfl.crm.service.ungdung.UngDungService;

import java.util.List;

/** API cho Zalo Mini App A One. Không nhận mã khách / mã HLV từ client: lấy từ token. */
@RestController
@RequestMapping("/api/v1/ung-dung")
public class UngDungController {

    private final UngDungDanhTinh danhTinh;
    private final UngDungService service;

    private final UngDungLopService lopService;

    public UngDungController(UngDungDanhTinh danhTinh, UngDungService service, UngDungLopService lopService) {
        this.danhTinh = danhTinh;
        this.service = service;
        this.lopService = lopService;
    }

    @PostMapping("/dang-nhap-thu")
    public UngDungViews.Phien dangNhapThu(@RequestBody UngDungViews.DangNhapThu body) {
        return danhTinh.dangNhapThu(body);
    }

    @GetMapping("/toi")
    public UngDungViews.ToiLa toi(HttpServletRequest req) {
        return service.toiLa(nguoi(req));
    }

    @GetMapping("/pt/hlv")
    public List<UngDungViews.Hlv> dsHlv(HttpServletRequest req, @RequestParam String goiId) {
        return service.dsHlv(nguoi(req), goiId);
    }

    @GetMapping("/pt/khung-trong")
    public LichPtViews.KetQuaKhungTrong khungTrong(HttpServletRequest req, @RequestParam String goiId,
                                                   @RequestParam String hlvId, @RequestParam String ngay,
                                                   @RequestParam(required = false) Integer thoiLuong) {
        return service.khungTrong(nguoi(req), goiId, hlvId, ngay, thoiLuong);
    }

    @GetMapping("/pt")
    public List<UngDungViews.Buoi> buoi(HttpServletRequest req) {
        return service.buoiCuaToi(nguoi(req));
    }

    @PostMapping("/pt")
    public UngDungViews.Buoi dat(HttpServletRequest req, @RequestBody UngDungViews.DatLich body) {
        return service.datLich(nguoi(req), body);
    }

    @PostMapping("/pt/{id}/doi-lich")
    public UngDungViews.Buoi doi(HttpServletRequest req, @PathVariable String id,
                                 @RequestBody UngDungViews.DoiLich body) {
        return service.doiLich(nguoi(req), id, body);
    }

    @PostMapping("/pt/{id}/huy")
    public UngDungViews.Buoi huy(HttpServletRequest req, @PathVariable String id,
                                 @RequestBody(required = false) UngDungViews.Huy body) {
        return service.huy(nguoi(req), id, body);
    }

    @PostMapping("/pt/{id}/confirm-attendance")
    public void confirmAttendance(HttpServletRequest req, @PathVariable String id,
                                  @RequestBody(required = false) PtReviewViews.Confirm body) {
        service.confirmAttendance(nguoi(req), id, body);
    }

    @GetMapping("/hlv/lich")
    public List<UngDungViews.Buoi> lichHlv(HttpServletRequest req, @RequestParam(required = false) String tuNgay,
                                           @RequestParam(required = false) String denNgay) {
        return service.lichHlv(nguoi(req), tuNgay, denNgay);
    }

    @GetMapping("/lop")
    public List<UngDungViews.LopBuoi> lop(HttpServletRequest req) {
        return lopService.lopCuaToi(nguoi(req));
    }

    @PostMapping("/lop/{id}/dang-ky")
    public void dangKyLop(HttpServletRequest req, @PathVariable String id) {
        lopService.dangKy(nguoi(req), id);
    }

    @PostMapping("/lop/{id}/huy")
    public void huyLop(HttpServletRequest req, @PathVariable String id) {
        lopService.huy(nguoi(req), id);
    }

    @GetMapping("/hlv/lop")
    public List<UngDungViews.LopBuoi> lopHlv(HttpServletRequest req) {
        return lopService.lopCuaHlv(nguoi(req));
    }

    @GetMapping("/hlv/lop/{id}")
    public List<UngDungViews.HocVien> hocVien(HttpServletRequest req, @PathVariable String id) {
        return lopService.hocVien(nguoi(req), id);
    }

    @GetMapping("/hlv/lop/{id}/hoi-vien")
    public List<UngDungViews.HocVienChon> timHoiVien(HttpServletRequest req, @PathVariable String id,
                                                     @RequestParam(required = false) String q) {
        return lopService.timHoiVien(nguoi(req), id, q);
    }

    @PostMapping("/hlv/lop/{id}/them")
    public void themHocVien(HttpServletRequest req, @PathVariable String id, @RequestBody UngDungViews.ThemHocVien body) {
        lopService.them(nguoi(req), id, body);
    }

    @PostMapping("/hlv/lop/{id}/bo/{dangKyId}")
    public void boHocVien(HttpServletRequest req, @PathVariable String id, @PathVariable String dangKyId) {
        lopService.bo(nguoi(req), id, dangKyId);
    }

    @GetMapping("/hlv/goi")
    public List<UngDungViews.GoiHlv> goiHlv(HttpServletRequest req) {
        return service.goiHlvPhuTrach(nguoi(req));
    }

    @GetMapping("/hlv/khung-trong")
    public LichPtViews.KetQuaKhungTrong khungTrongHlv(HttpServletRequest req, @RequestParam String goiId,
                                                      @RequestParam(required = false) String participantId,
                                                      @RequestParam String ngay,
                                                      @RequestParam(required = false) Integer thoiLuong) {
        return service.khungTrongHlv(nguoi(req), goiId, participantId, ngay, thoiLuong);
    }

    @PostMapping("/hlv/pt")
    public UngDungViews.Buoi datHo(HttpServletRequest req, @RequestBody UngDungViews.DatLich body) {
        return service.datHo(nguoi(req), body);
    }

    @PostMapping("/hlv/pt/{id}/huy")
    public UngDungViews.Buoi huyHlv(HttpServletRequest req, @PathVariable String id,
                                    @RequestBody(required = false) UngDungViews.Huy body) {
        return service.huyHlv(nguoi(req), id, body);
    }

    @GetMapping("/hlv/ban")
    public UngDungViews.GioBan gioBan(HttpServletRequest req) {
        return service.gioBan(nguoi(req));
    }

    @PostMapping("/hlv/ban")
    public void baoBan(HttpServletRequest req, @RequestBody UngDungViews.BaoBan body) {
        service.baoBan(nguoi(req), body);
    }

    @PostMapping("/hlv/ban/{id}/huy")
    public void boBan(HttpServletRequest req, @PathVariable String id) {
        service.boBan(nguoi(req), id);
    }

    @PostMapping("/hlv/pt/{id}/xac-nhan")
    public UngDungViews.Buoi xacNhan(HttpServletRequest req, @PathVariable String id) {
        return service.xacNhan(nguoi(req), id);
    }

    @PostMapping("/hlv/pt/{id}/hoan-thanh")
    public UngDungViews.Buoi hoanThanh(HttpServletRequest req, @PathVariable String id) {
        return service.hoanThanh(nguoi(req), id);
    }

    @PostMapping("/hlv/pt/{id}/vang")
    public UngDungViews.Buoi vang(HttpServletRequest req, @PathVariable String id) {
        return service.vang(nguoi(req), id);
    }

    /** Token CRM của nhân viên qua được Spring Security nhưng không phải phiên Mini App. */
    private static UngDungDanhTinh.NguoiDung nguoi(HttpServletRequest req) {
        if (req.getAttribute(UngDungAuthFilter.ATTR_NGUOI_DUNG) instanceof UngDungDanhTinh.NguoiDung nd) return nd;
        throw new ProblemException(401, "Phiên ứng dụng không hợp lệ. Hãy đăng nhập lại.");
    }
}
