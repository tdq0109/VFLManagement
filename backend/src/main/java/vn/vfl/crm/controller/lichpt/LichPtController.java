package vn.vfl.crm.controller.lichpt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.dto.lichpt.PtReviewViews;
import vn.vfl.crm.service.lichpt.PtReviewService;

import java.util.List;

/**
 * Cụm Lịch PT (màn 29, 32–37). JSON trần, lỗi ProblemDetails, id dạng chuỗi — cùng quy ước với
 * màn Khách tiềm năng. Quyền kiểm theo CLB của từng buổi trong {@link LichPtService}.
 */
@RestController
@RequestMapping("/api/v1/lich-pt")
public class LichPtController {

    private final LichPtService lichPt;

    private final PtReviewService reviews;

    public LichPtController(LichPtService lichPt, PtReviewService reviews) {
        this.reviews = reviews;
        this.lichPt = lichPt;
    }

    @GetMapping("/danh-muc")
    public LichPtViews.DanhMuc danhMuc(@RequestParam(required = false) String locationId) {
        return lichPt.danhMuc(locationId);
    }

    /** Customer ratings of PT sessions: managers see reviews, a coach only their own averages. */
    @GetMapping("/ratings")
    public PtReviewViews.Report ratings(@RequestParam(required = false) String locationId,
                                        @RequestParam(required = false) String coachId,
                                        @RequestParam(required = false) String from,
                                        @RequestParam(required = false) String to,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer pageSize) {
        return reviews.report(locationId, coachId, from, to, page, pageSize);
    }

    /** Coach card for the booking grid (S-26): Pro Skill profile without pay data. */
    @GetMapping("/coaches/{coachId}/card")
    public LichPtViews.CoachCard coachCard(@PathVariable String coachId) {
        return lichPt.coachCard(coachId);
    }

    /** Lịch HLV + buổi PT trong khoảng ngày (cũng dùng cho tab "Buổi hôm nay" với tuNgay = denNgay). */
    @GetMapping("/lich")
    public LichPtViews.Lich lich(@RequestParam(required = false) String tuNgay,
                                 @RequestParam(required = false) String denNgay,
                                 @RequestParam(required = false) String locationId,
                                 @RequestParam(required = false) String hlvId) {
        return lichPt.lich(tuNgay, denNgay, locationId, hlvId);
    }

    /** Khung giờ trống của HLV (PTB-01): theo ca làm, giờ CLB, trừ việc bận và lịch chặn. */
    @GetMapping("/khung-trong")
    public LichPtViews.KetQuaKhungTrong khungTrong(@RequestParam(required = false) String locationId,
                                                   @RequestParam(required = false) String hlvId,
                                                   @RequestParam(required = false) String tuNgay,
                                                   @RequestParam(required = false) String denNgay,
                                                   @RequestParam(required = false) Integer thoiLuong) {
        return lichPt.khungTrong(locationId, hlvId, tuNgay, denNgay, thoiLuong);
    }

    @GetMapping("/goi")
    public List<LichPtViews.GoiPt> goi(@RequestParam(required = false) String locationId,
                                       @RequestParam(required = false) String search,
                                       @RequestParam(required = false) String hlvId,
                                       @RequestParam(required = false, defaultValue = "false") boolean tatCa) {
        return lichPt.goiPt(locationId, search, hlvId, tatCa);
    }

    @GetMapping("/goi/{entitlementId}")
    public LichPtViews.LichSuGoi lichSuGoi(@PathVariable String entitlementId,
                                           @RequestParam(required = false) String participantId) {
        return lichPt.lichSuGoi(entitlementId, participantId);
    }

    @PostMapping("/buoi")
    public LichPtViews.BuoiPt datLich(@RequestBody LichPtViews.DatLich body) {
        return lichPt.datLich(body);
    }

    /** PTB-03: Chờ xác nhận → Đã xác nhận. */
    /** 31/10 — đặt buổi tập thử PT F0 / FA cho hội viên hoặc khách tiềm năng. */
    @PostMapping("/tap-thu")
    public LichPtViews.BuoiPt datTapThu(@RequestBody LichPtViews.DatTapThu body) {
        return lichPt.datTapThu(body);
    }

    /** 31/10 — hội viên và suất F0 / FA chu kỳ 3 tháng hiện tại; {@code chuaDung=true}: chỉ người còn suất chưa đặt. */
    @GetMapping("/tap-thu/hoi-vien")
    public List<LichPtViews.HoiVienTapThu> hoiVienTapThu(@RequestParam(required = false) String locationId,
                                                          @RequestParam(required = false) String search,
                                                          @RequestParam(required = false, defaultValue = "false") boolean chuaDung) {
        return lichPt.hoiVienTapThu(locationId, search, chuaDung);
    }

    @PostMapping("/buoi/{id}/xac-nhan")
    public LichPtViews.BuoiPt xacNhan(@PathVariable String id) {
        return lichPt.xacNhan(id);
    }

    @PostMapping("/buoi/{id}/doi-lich")
    public LichPtViews.BuoiPt doiLich(@PathVariable String id, @RequestBody LichPtViews.DoiLich body) {
        return lichPt.doiLich(id, body);
    }

    @PostMapping("/buoi/{id}/huy")
    public LichPtViews.BuoiPt huy(@PathVariable String id, @RequestBody LichPtViews.GhiChu body) {
        return lichPt.huy(id, body);
    }

    @PostMapping("/buoi/{id}/check-in")
    public LichPtViews.BuoiPt checkIn(@PathVariable String id,
                                      @RequestBody(required = false) LichPtViews.CheckInInput body) {
        return lichPt.checkIn(id, body);
    }

    @GetMapping("/buoi/{id}/check-in-face")
    public LichPtViews.FaceCheckInOptions faceCheckInOptions(@PathVariable String id) {
        return lichPt.faceCheckInOptions(id);
    }

    @PostMapping("/buoi/{id}/check-in-face/camera")
    public LichPtViews.BuoiPt faceCheckInByCamera(@PathVariable String id, @RequestBody LichPtViews.FaceCameraInput body) {
        return lichPt.faceCheckInByCamera(id, body);
    }

    @PostMapping("/buoi/{id}/check-in-face/device")
    public LichPtViews.FaceDeviceWait faceCheckInByDevice(@PathVariable String id, @RequestBody LichPtViews.FaceDeviceInput body) {
        return lichPt.faceCheckInByDevice(id, body == null ? null : body.since());
    }

    @PostMapping("/buoi/{id}/hoan-thanh")
    public LichPtViews.BuoiPt hoanThanh(@PathVariable String id,
                                        @RequestBody(required = false) LichPtViews.GhiChu body) {
        return lichPt.hoanThanh(id, body);
    }

    @PostMapping("/buoi/{id}/vang")
    public LichPtViews.BuoiPt vang(@PathVariable String id,
                                   @RequestBody(required = false) LichPtViews.GhiChu body) {
        return lichPt.vang(id, body);
    }

    @PostMapping("/buoi/{id}/override")
    public LichPtViews.BuoiPt override(@PathVariable String id, @RequestBody LichPtViews.Override body) {
        return lichPt.override(id, body);
    }

    /** Luật thời gian (cần xác nhận, mở check-in, ân hạn, hạn đổi lịch) — chung hoặc theo CLB. */
    @PutMapping("/cau-hinh")
    public LichPtViews.CauHinh datCauHinh(@RequestBody LichPtViews.DatCauHinh body) {
        return lichPt.datCauHinh(body);
    }
}
