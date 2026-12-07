package vn.vfl.crm.dto.lichpt;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Dữ liệu cụm Lịch PT — khớp {@code CRM-VFL/src/features/lich-pt/types.ts}.
 *
 * Quy ước như màn Lead: id và mốc thời gian là chuỗi (ISO-8601, UTC), field null không ghi ra.
 */
public final class LichPtViews {

    private LichPtViews() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Clb(String id, String ten) {}

    /** HLV: nhân viên có vị trí PT / Giáo viên hoặc vai trò COACH tại CLB. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Hlv(String id, String hoTen, List<String> locationIds) {}

    /** Người đang xem được làm gì — màn dùng để ẩn nút; backend vẫn kiểm lại từng lệnh. */
    public record Quyen(
            /* đặt / đổi / huỷ / check-in */
            boolean datLich,
            /* override trạng thái, trừ / hoàn buổi */
            boolean override,
            /* employees.id của người đang xem (HLV dùng để lọc "lịch của tôi") */
            String toiLaHlvId,
            /* sửa luật thời gian Lịch PT (Quản lý trở lên) */
            boolean cauHinh) {}

    /**
     * Luật thời gian buổi PT đang áp dụng (bảng pt_booking_policies, V29). Dòng của CLB đè dòng
     * chung; chưa có dòng nào thì dùng mặc định.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CauHinh(
            /* null = mặc định chung của đơn vị */
            String locationId,
            /* CLB này có luật riêng (không dùng luật chung) */
            boolean rieng,
            /* PTB-02/03: đặt xong ở "Chờ xác nhận" */
            boolean canXacNhan,
            /* PTB-06: mở check-in trước giờ tập (phút) */
            int moCheckInTruocPhut,
            /* PTB-06/08: ân hạn sau giờ bắt đầu (phút) — còn check-in được; quá thì ghi Vắng */
            int anHanPhut,
            /* PTB-04: hạn đổi lịch trước giờ tập (phút); null = theo hạn huỷ của từng gói */
            Integer hanDoiLichPhut,
            /* V65: huỷ muộn có trừ buổi; null = theo thiết lập của từng gói */
            Boolean huyMuonTruBuoi,
            /* khi bật trừ: huỷ sát giờ hơn số phút này là huỷ muộn */
            Integer hanHuyPhut,
            /* S-12: how many days ahead a PT session can be booked */
            int maxAdvanceDays,
            /* S-12: PT sessions per customer per day */
            int maxDailySessions,
            /* S-12: shortest session; 15 = no extra restriction */
            int minSessionMinutes,
            /* S-12: break between two sessions of a coach; 0 = none */
            int sessionGapMinutes,
            /* S-12: false = only the assigned coach, unless the user may override */
            boolean allowOtherCoach) {}

    public record DanhMuc(List<Clb> clb, List<Hlv> hlv, Quyen quyen, CauHinh cauHinh) {}

    /** Một buổi PT (một booking trong một session PT). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BuoiPt(
            String id,
            String sessionId,
            String hlvId,
            String hlvTen,
            String khachId,
            String khachTen,
            /* chỉ có khi người xem được thao tác ở CLB đó */
            String soDienThoai,
            String maKhach,
            String membershipId,
            String maGoi,
            String entitlementId,
            String tenDichVu,
            String locationId,
            String locationTen,
            String batDau,
            String ketThuc,
            /* pending | confirmed | checked_in | completed | no_show | cancelled */
            String trangThai,
            /* buổi tập thử PT F0 / FA (của lead hoặc hội viên) — 31/10: thao tác ngay ở Lịch PT, không trừ buổi */
            boolean laTapThu,
            String ghiChu,
            /* đã trừ buổi cho lượt hiện tại của booking */
            boolean daTruBuoi,
            /* số buổi khả dụng của gói (đã trừ phần đang giữ); null = không giới hạn */
            Integer conLai,
            String checkInLuc,
            String xongLuc,
            /* các nút được phép theo trạng thái + quyền */
            List<String> thaoTac,
            /* check-in muộn nhất (giờ bắt đầu + ân hạn); quá mốc này chỉ còn ghi Vắng */
            String hanCheckIn,
            /* sau mốc này không đổi lịch được nữa (trừ Quản lý) */
            String hanDoiLich,
            /* SRS v2.2 — loại hình tập luyện: goi (buổi trong gói) | tang (buổi tặng) | f0 | fa (tập thử) */
            String loaiBuoi,
            /* buổi tập thử: lead theo dõi bán (hội viên: lead "Bán thêm" nhu cầu PT) */
            String leadId,
            /* buổi tập thử: lead (khách tiềm năng) | hoi-vien */
            String doiTuongThu,
            /* mã buổi tập thử TRY-0001 */
            String maThu,
            /* when the customer confirmed this session in the app; null = not yet. Ratings are not here. */
            String customerConfirmedAt) {}

    /** Khoảng thời gian trên lịch HLV: ca làm (trống) hoặc việc bận khác ngoài buổi PT. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Khoang(
            String hlvId,
            /* ca | tu-van | nghi | lop | chan (lịch chặn) */
            String loai,
            String batDau,
            String ketThuc,
            String locationId,
            String ghiChu) {}

    /**
     * {@code openingHours} (S-13B): club opening hours per day of the range, so the week grid can grey out
     * "outside hours". Only days of clubs that declared hours (branch_operating_hours); none = no limit.
     */
    public record Lich(List<BuoiPt> buoi, List<Khoang> ca, List<Khoang> ban, List<OpeningHours> openingHours) {}

    /** One club day: {@code closed} true = the club is closed that day (no {@code opensAt}/{@code closesAt}). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OpeningHours(String locationId, String date, String opensAt, String closesAt, boolean closed) {}

    /** Một khung đặt được (PTB-01): HLV rảnh trọn [batDau, ketThuc) trong ca làm và giờ CLB. */
    public record KhungTrong(String hlvId, String hlvTen, String ngay, String batDau, String ketThuc) {}

    /** Ngày HLV chưa có ca ở CLB — không tính khung trống (vẫn đặt tay được trên Lịch HLV). */
    public record NgayChuaCa(String hlvId, String ngay) {}

    /**
     * Kết quả tìm khung trống (SRS PTB-01: PT, khoảng ngày, thời lượng → các khung giờ trống).
     * {@code ma} = {@code NO_AVAILABLE_SLOT} khi không có khung nào.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KetQuaKhungTrong(String locationId, int thoiLuongPhut, List<KhungTrong> khung,
                                   List<NgayChuaCa> chuaXepCa, String ma) {}

    /** Một quyền lợi PT của một hội viên. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoiPt(
            String entitlementId,
            String membershipId,
            String maGoi,
            /* active | frozen | scheduled | expired | exhausted | ... */
            String trangThaiGoi,
            String khachId,
            String khachTen,
            String soDienThoai,
            String maKhach,
            String participantId,
            String tenDichVu,
            boolean khongGioiHan,
            Integer tong,
            int daDung,
            int dangGiu,
            Integer conLai,
            Integer khaDung,
            int moiBuoiTru,
            String hieuLucTu,
            String hetHan,
            String hlvPhuTrachId,
            String hlvPhuTrachTen,
            String locationId,
            String locationTen,
            int buoiSapToi,
            boolean datDuoc,
            /* SRS v2.2: buổi tặng của gói (bonus) và số buổi tặng còn đặt được; null = gói không có buổi tặng */
            Integer buoiTang,
            Integer buoiTangConLai,
            /* Tên gói đã bán (order_items.description_snapshot) — phân biệt khi khách có nhiều gói PT. */
            String tenGoi) {}

    /** Một dòng sổ trừ buổi. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongSoCai(
            String id,
            /* grant | bonus | consume | reversal | adjustment */
            String loai,
            int soBuoi,
            String luc,
            String lyDo,
            String nguoiThucHien,
            String bookingId) {}

    public record LichSuGoi(GoiPt goi, List<DongSoCai> soCai, List<BuoiPt> buoi) {}

    /* ───────────── Lệnh ghi ───────────── */

    /** {@code loaiBuoi}: goi (buổi trong gói, mặc định) | tang (buổi tặng — trừ vào số buổi tặng của gói). */
    public record DatLich(String entitlementId, String participantId, String hlvId, String batDau,
                          Integer thoiLuongPhut, String locationId, String ghiChu, String loaiBuoi) {}

    /**
     * 31/10 — đặt buổi tập thử PT F0 / FA. {@code khachId}: hội viên (khách đang có gói); {@code leadId}: khách
     * tiềm năng (lead đang mở) — hội viên cũng có thể kèm lead đang mở nhu cầu PT của mình. {@code loai}: f0 | fa.
     */
    public record DatTapThu(String khachId, String leadId, String loai, String hlvId, String batDau,
                            Integer thoiLuongPhut, String locationId, String ghiChu) {}

    /** Một buổi F0 / FA đã tính vào chu kỳ của hội viên. */
    public record BuoiThuHoiVien(String bookingId, String trangThai, String batDau) {}

    /**
     * 31/10 — hội viên và suất F0 / FA của chu kỳ 3 tháng hiện tại. {@code datDuoc}: f0 | fa | null (đã đặt đủ).
     * Màn cảnh báo lọc {@code datDuoc != null} = hội viên chưa dùng buổi tập thử miễn phí.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HoiVienTapThu(
            String khachId,
            String khachTen,
            String soDienThoai,
            String maKhach,
            String maHoiVien,
            String locationId,
            String locationTen,
            /* chu kỳ thứ mấy (1 = 3 tháng đầu làm hội viên) */
            int chuKy,
            /* yyyy-MM-dd, ngày đầu và ngày cuối của chu kỳ */
            String chuKyTu,
            String chuKyDen,
            int conNgay,
            BuoiThuHoiVien f0,
            BuoiThuHoiVien fa,
            String datDuoc,
            /* lead đang mở nhu cầu PT tại CLB (nếu có) */
            String leadId) {}

    public record DoiLich(String batDau, Integer thoiLuongPhut, String hlvId, String lyDo) {}

    /** {@code clbHuy} chỉ dùng khi huỷ: CLB / HLV là bên huỷ nên không trừ buổi của hội viên. */
    public record GhiChu(String ghiChu, Boolean clbHuy) {
        public GhiChu(String ghiChu) {
            this(ghiChu, null);
        }
    }

    /** Sửa luật thời gian; locationId trống = luật chung. hanDoiLichPhut null = theo hạn huỷ của gói. */
    public record DatCauHinh(String locationId, Boolean canXacNhan, Integer moCheckInTruocPhut,
                             Integer anHanPhut, Integer hanDoiLichPhut, Boolean huyMuonTruBuoi,
                             Integer hanHuyPhut,
                             /* S-12 fields: null = keep the value in effect */
                             Integer maxAdvanceDays, Integer maxDailySessions, Integer minSessionMinutes,
                             Integer sessionGapMinutes, Boolean allowOtherCoach) {}

    /**
     * Override: đặt thẳng trạng thái, có lý do. {@code buoi}: {@code giu} (không đụng sổ),
     * {@code tru} (trừ một buổi nếu lượt này chưa trừ), {@code hoan} (đảo bút toán trừ của lượt này).
     */
    public record Override(String trangThai, String buoi, String lyDo) {}

    /** Staff checks a customer in by hand (sổ lỗi #8): the reason is required and kept in the booking history. */
    public record CheckInInput(String lyDo) {}

    /**
     * PT check-in by Face ID (sổ lỗi #8): the club's member face devices (empty = camera only), whether the camera
     * face service is on, whether the customer has a registered face, and the server time to wait from.
     */
    public record FaceCheckInOptions(List<FaceDevice> devices, boolean camera, boolean hasProfile, String since) {}

    public record FaceDevice(String id, String name) {}

    /** Webcam frames (JPEG data URLs) to match against the customer's registered face. */
    public record FaceCameraInput(List<String> photos) {}

    /** {@code since}: server time from {@link FaceCheckInOptions}; scans on a club device from then on count. */
    public record FaceDeviceInput(String since) {}

    /** {@code done}: the customer scanned on a club device and the booking is now checked in ({@code booking}). */
    public record FaceDeviceWait(boolean done, BuoiPt booking) {}

    /**
     * Coach card shown while booking (S-26, GĐ-16): the Pro Skill profile without pay data. {@code coachTypes}
     * are display names; {@code hasProfile} false = the coach has no Pro Skill profile yet (only name and code).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CoachCard(String id, String code, String fullName, String nickname, String photoUrl, String title,
                            String rank, List<String> coachTypes, List<String> specialties,
                            List<CoachCertificate> certificates, String yearsOfExperience,
                            List<CoachExperience> experience, String philosophy, String languages,
                            List<String> achievements, boolean hasProfile) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CoachCertificate(String name, String issuer, String year) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CoachExperience(String place, String role, String fromYear, String toYear) {}
}
