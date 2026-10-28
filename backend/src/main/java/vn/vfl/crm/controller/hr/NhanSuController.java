package vn.vfl.crm.controller.hr;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.dto.nhanvien.XepCaViews;
import vn.vfl.crm.service.hr.BangLuongService;
import vn.vfl.crm.service.hr.HrCaiDatService;
import vn.vfl.crm.service.hr.NghiPhepService;
import vn.vfl.crm.service.hr.PhieuLuongService;
import vn.vfl.crm.service.hr.ProSkillService;
import vn.vfl.crm.service.hr.XepCaService;

import java.util.List;

/**
 * API màn Nhân sự ngoài danh bạ — hợp đồng ở {@code CRM-VFL/src/features/nhan-vien/nhanSuApi.ts}.
 * JSON trần, lỗi ProblemDetails, id chuỗi, tháng dạng YYYY-MM.
 *
 * <ul>
 *   <li>/cai-dat — mức đóng BH, % hoa hồng theo chức vụ, giá theo hạng HLV, danh mục loại HLV</li>
 *   <li>/nghi — OFF tuần, đơn phép, duyệt / huỷ, số dư phép</li>
 *   <li>/cong-bu — sổ công bù</li>
 *   <li>/luong — BHXH, lương cơ bản, hoa hồng + lương tổng, lương dạy lớp, đơn giá HLV</li>
 *   <li>/phieu-luong — soạn / phát hành phiếu lương, phiếu của tôi</li>
 *   <li>/pro-skill — hồ sơ chuyên môn HLV</li>
 *   <li>/xep-ca — xếp ca làm việc theo tuần, mẫu ca, giờ hoạt động CLB (STF-03, SYS-02)</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/nhan-su")
public class NhanSuController {

    private final HrCaiDatService caiDat;
    private final NghiPhepService nghi;
    private final BangLuongService luong;
    private final PhieuLuongService phieu;
    private final ProSkillService proSkill;
    private final XepCaService xepCa;

    public NhanSuController(HrCaiDatService caiDat, NghiPhepService nghi, BangLuongService luong,
                            PhieuLuongService phieu, ProSkillService proSkill, XepCaService xepCa) {
        this.caiDat = caiDat;
        this.nghi = nghi;
        this.luong = luong;
        this.phieu = phieu;
        this.proSkill = proSkill;
        this.xepCa = xepCa;
    }

    /* ───────────── Cài đặt ───────────── */

    @GetMapping("/cai-dat")
    public NhanSuViews.CaiDatHr caiDat() {
        return caiDat.xem();
    }

    @PutMapping("/cai-dat")
    public NhanSuViews.CaiDatHr luuCaiDat(@RequestBody NhanSuViews.CaiDatHrInput in) {
        return caiDat.luu(in);
    }

    /* ───────────── Nghỉ phép & OFF ───────────── */

    @GetMapping("/nghi/cho-duyet")
    public List<NhanSuViews.DonNghi> choDuyet() {
        return nghi.choDuyet();
    }

    @GetMapping("/nghi")
    public List<NhanSuViews.DonNghi> danhSachNghi(@RequestParam(required = false) String nhanVienId,
                                                  @RequestParam(required = false) String tuNgay,
                                                  @RequestParam(required = false) String denNgay,
                                                  @RequestParam(required = false) String trangThai,
                                                  @RequestParam(required = false) String locationId) {
        return nghi.danhSach(nhanVienId, tuNgay, denNgay, trangThai, locationId);
    }

    @GetMapping("/nghi/so-du")
    public NhanSuViews.SoDuNghi soDu(@RequestParam(required = false) String nhanVienId) {
        return nghi.soDu(nhanVienId);
    }

    @PostMapping("/nghi/off")
    public NhanSuViews.KetQuaDangKyOff dangKyOff(@RequestBody NhanSuViews.DangKyOff in) {
        return nghi.dangKyOff(in);
    }

    @PostMapping("/nghi/phep")
    @ResponseStatus(HttpStatus.CREATED)
    public NhanSuViews.DonNghi taoDonPhep(@RequestBody NhanSuViews.DonPhepInput in) {
        return nghi.taoDonPhep(in);
    }

    @PostMapping("/nghi/{id}/quyet-dinh")
    public NhanSuViews.DonNghi quyetDinh(@PathVariable String id, @RequestBody NhanSuViews.QuyetDinh in) {
        return nghi.quyetDinh(id, in);
    }

    @PostMapping("/nghi/{id}/huy")
    public NhanSuViews.DonNghi huyDon(@PathVariable String id) {
        return nghi.huy(id);
    }

    /* ───────────── Công bù ───────────── */

    @GetMapping("/cong-bu")
    public List<NhanSuViews.SoDuCongBu> tongHopCongBu(@RequestParam(required = false) String locationId) {
        return nghi.tongHopCongBu(locationId);
    }

    @GetMapping("/cong-bu/{nhanVienId}")
    public NhanSuViews.SoCongBu soCongBu(@PathVariable String nhanVienId) {
        return nghi.soCongBu(nhanVienId);
    }

    @PostMapping("/cong-bu")
    public NhanSuViews.SoCongBu ghiCongBu(@RequestBody NhanSuViews.CongBuInput in) {
        return nghi.ghiCongBu(in);
    }

    @DeleteMapping("/cong-bu/dong/{id}")
    public NhanSuViews.SoCongBu xoaCongBu(@PathVariable String id) {
        return nghi.xoaCongBu(id);
    }

    /* ───────────── Bảng lương ───────────── */

    @GetMapping("/luong/bhxh")
    public NhanSuViews.BangBhxh bhxh(@RequestParam(required = false) String locationId) {
        return luong.bhxh(locationId);
    }

    @GetMapping("/luong/co-ban")
    public NhanSuViews.BangLuongCoBan luongCoBan(@RequestParam(required = false) String thang,
                                                 @RequestParam(required = false) String locationId) {
        return luong.luongCoBan(thang, locationId);
    }

    @GetMapping("/luong/hoa-hong")
    public NhanSuViews.BangHoaHong hoaHong(@RequestParam(required = false) String thang,
                                           @RequestParam(required = false) String locationId) {
        return luong.hoaHong(thang, locationId);
    }

    @GetMapping("/luong/lop")
    public NhanSuViews.BangLuongLop luongLop(@RequestParam(required = false) String thang,
                                             @RequestParam(required = false) String locationId) {
        return luong.luongLop(thang, locationId);
    }

    @PutMapping("/luong/don-gia/{nhanVienId}")
    public NhanSuViews.DongHlv datDonGia(@PathVariable String nhanVienId, @RequestBody NhanSuViews.DonGiaInput in) {
        return luong.datDonGia(nhanVienId, in);
    }

    /* ───────────── Phiếu lương ───────────── */

    @GetMapping("/phieu-luong")
    public NhanSuViews.DanhSachPhieu danhSachPhieu(@RequestParam(required = false) String ky) {
        return phieu.danhSach(ky);
    }

    @GetMapping("/phieu-luong/goi-y")
    public List<NhanSuViews.DongPhieu> goiY(@RequestParam String nhanVienId, @RequestParam(required = false) String ky) {
        return phieu.goiY(nhanVienId, ky);
    }

    @GetMapping("/phieu-luong/cua-toi")
    public List<NhanSuViews.PhieuLuong> phieuCuaToi() {
        return phieu.cuaToi();
    }

    @GetMapping("/phieu-luong/{id}")
    public NhanSuViews.PhieuLuong chiTietPhieu(@PathVariable String id) {
        return phieu.chiTiet(id);
    }

    @PostMapping("/phieu-luong")
    @ResponseStatus(HttpStatus.CREATED)
    public NhanSuViews.PhieuLuong taoPhieu(@RequestBody NhanSuViews.PhieuLuongInput in) {
        return phieu.tao(in);
    }

    @PutMapping("/phieu-luong/{id}")
    public NhanSuViews.PhieuLuong suaPhieu(@PathVariable String id, @RequestBody NhanSuViews.PhieuLuongInput in) {
        return phieu.sua(id, in);
    }

    @DeleteMapping("/phieu-luong/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void xoaPhieu(@PathVariable String id) {
        phieu.xoa(id);
    }

    @PostMapping("/phieu-luong/{id}/phat-hanh")
    public NhanSuViews.PhieuLuong phatHanh(@PathVariable String id) {
        return phieu.phatHanh(id);
    }

    @PostMapping("/phieu-luong/{id}/da-xem")
    public NhanSuViews.PhieuLuong daXem(@PathVariable String id) {
        return phieu.daXem(id);
    }

    /* ───────────── Pro Skill ───────────── */

    @GetMapping("/pro-skill")
    public NhanSuViews.DanhSachProSkill proSkill(@RequestParam(required = false) String locationId) {
        return proSkill.danhSach(locationId);
    }

    @GetMapping("/pro-skill/{nhanVienId}")
    public NhanSuViews.ProSkill proSkillCua(@PathVariable String nhanVienId) {
        return proSkill.chiTiet(nhanVienId);
    }

    @PostMapping("/pro-skill/{nhanVienId}")
    @ResponseStatus(HttpStatus.CREATED)
    public NhanSuViews.ProSkill themProSkill(@PathVariable String nhanVienId) {
        return proSkill.them(nhanVienId);
    }

    @PutMapping("/pro-skill/{nhanVienId}")
    public NhanSuViews.ProSkill luuProSkill(@PathVariable String nhanVienId, @RequestBody NhanSuViews.ProSkillInput in) {
        return proSkill.luu(nhanVienId, in);
    }

    /* ───────────── Xếp ca & giờ hoạt động CLB ───────────── */

    @GetMapping("/xep-ca")
    public XepCaViews.BangCa bangCa(@RequestParam(required = false) String locationId,
                                    @RequestParam(required = false) String tuNgay,
                                    @RequestParam(required = false) String denNgay) {
        return xepCa.bang(locationId, tuNgay, denNgay);
    }

    @PostMapping("/xep-ca/ca")
    public XepCaViews.KetQua taoCa(@RequestBody XepCaViews.TaoCa body) {
        return xepCa.taoCa(body);
    }

    @PutMapping("/xep-ca/ca/{id}")
    public XepCaViews.Ca suaCa(@PathVariable String id, @RequestBody XepCaViews.SuaCa body) {
        return xepCa.suaCa(id, body);
    }

    @PostMapping("/xep-ca/ca/{id}/huy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void huyCa(@PathVariable String id) {
        xepCa.huyCa(id);
    }

    @PostMapping("/xep-ca/chep-tuan")
    public XepCaViews.KetQua chepTuan(@RequestBody XepCaViews.ChepTuan body) {
        return xepCa.chepTuan(body);
    }

    @PostMapping("/xep-ca/mau")
    public XepCaViews.Mau taoMau(@RequestBody XepCaViews.LuuMau body) {
        return xepCa.luuMau(null, body);
    }

    @PutMapping("/xep-ca/mau/{id}")
    public XepCaViews.Mau suaMau(@PathVariable String id, @RequestBody XepCaViews.LuuMau body) {
        return xepCa.luuMau(id, body);
    }

    @PutMapping("/xep-ca/gio-mo-cua")
    public List<XepCaViews.GioMoCua> luuGioMoCua(@RequestBody XepCaViews.LuuGioMoCua body) {
        return xepCa.luuGioMoCua(body);
    }

    @PostMapping("/xep-ca/chan")
    public XepCaViews.KetQua taoChan(@RequestBody XepCaViews.TaoChan body) {
        return xepCa.taoChan(body);
    }

    @PostMapping("/xep-ca/chan/{id}/huy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void huyChan(@PathVariable String id) {
        xepCa.huyChan(id);
    }

    /* "Lịch làm của tôi" (STF-03, tác nhân PT): mọi tài khoản đã gắn hồ sơ nhân viên. */

    @GetMapping("/xep-ca/cua-toi")
    public XepCaViews.BangCa bangCuaToi(@RequestParam(required = false) String locationId,
                                        @RequestParam(required = false) String tuNgay,
                                        @RequestParam(required = false) String denNgay) {
        return xepCa.bangCuaToi(locationId, tuNgay, denNgay);
    }

    @PostMapping("/xep-ca/cua-toi/ca")
    public XepCaViews.KetQua taoCaCuaToi(@RequestBody XepCaViews.TaoCa body) {
        return xepCa.taoCaCuaToi(body);
    }

    @PutMapping("/xep-ca/cua-toi/ca/{id}")
    public XepCaViews.Ca suaCaCuaToi(@PathVariable String id, @RequestBody XepCaViews.SuaCa body) {
        return xepCa.suaCaCuaToi(id, body);
    }

    @PostMapping("/xep-ca/cua-toi/ca/{id}/huy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void huyCaCuaToi(@PathVariable String id) {
        xepCa.huyCaCuaToi(id);
    }

    @PostMapping("/xep-ca/cua-toi/chan")
    public XepCaViews.KetQua taoChanCuaToi(@RequestBody XepCaViews.TaoChan body) {
        return xepCa.taoChanCuaToi(body);
    }

    @PostMapping("/xep-ca/cua-toi/chan/{id}/huy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void huyChanCuaToi(@PathVariable String id) {
        xepCa.huyChanCuaToi(id);
    }
}
