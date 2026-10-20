package vn.vfl.crm.dto.lead;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * Dữ liệu các màn vận hành của phân hệ CRM — khớp {@code CRM-VFL/src/features/lead/vanHanh/types.ts}.
 *
 * <ul>
 *   <li>(13) Bảng cảnh báo SLA lead quá hạn — {@link BangSla}</li>
 *   <li>(14) Lịch hẹn khách hàng (lịch tuần/ngày) — danh sách {@link MucLich}</li>
 *   <li>(15) Lễ tân: khách dự kiến đến và lượt đã đến trong ngày — {@link LeTanNgay}</li>
 *   <li>(16) Danh sách buổi tập thử — {@link DanhSachTapThu}</li>
 * </ul>
 *
 * Cùng quy ước với {@link LeadViews}: id và mốc thời gian là chuỗi (ISO-8601, UTC),
 * field null không ghi ra.
 */
public final class VanHanhViews {

    private VanHanhViews() {}

    /**
     * Một mục trên lịch: lịch hẹn tư vấn (consultation_appointments) hoặc buổi tập thử
     * (bookings.is_trial + sessions).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MucLich(
            String id,
            /* hen | tap-thu */
            String loai,
            String leadId,
            String stage,
            String khachTen,
            String soDienThoai,
            String maKhach,
            String locationId,
            String locationTen,
            String batDau,
            String ketThuc,
            /* hen: nhân viên tư vấn; tap-thu: HLV (nếu có) */
            String nhanVienId,
            String nhanVienTen,
            /* hen: scheduled | arrived | completed | no_show | cancelled | rescheduled
               tap-thu: booked | checked_in | completed | no_show | cancelled */
            String trangThai,
            String ghiChu,
            String maTapThu,
            /* club | pt */
            String loaiTapThu,
            /* hai-long | can-nhac | khong-phu-hop */
            String ketQuaTapThu,
            /* bookings.trial_session_no: buổi thử thứ 1 / 2 */
            Integer buoiSo,
            /* Là lịch hẹn / buổi tập thử mới nhất của lead. Lệnh ghi kết quả chỉ nhận bản mới nhất. */
            boolean laMoiNhat,
            /* Còn chờ kết quả và ghi được kết quả ngay (mới nhất, lead còn mở, chưa có kết quả). */
            boolean choKetQua,
            /* Lễ tân bấm "Khách đến" được: stage của lead còn chuyển sang visited được. */
            boolean denDuoc) {}

    /** club_visits trong ngày. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuotDenNgay(
            String id,
            String leadId,
            String stage,
            String khachTen,
            String soDienThoai,
            String maKhach,
            String locationId,
            String locationTen,
            String denLuc,
            String leTanTen,
            String saleTen,
            String ptTen,
            String ghiChu) {}

    /** GET /lead/le-tan — một ngày ở quầy lễ tân. */
    public record LeTanNgay(
            /* yyyy-MM-dd */
            String ngay,
            List<MucLich> duKien,
            List<LuotDenNgay> daDen) {}

    /** GET /lead/tap-thu — buổi tập thử trong khoảng ngày + số đếm theo trạng thái (trước khi lọc trạng thái). */
    public record DanhSachTapThu(
            List<MucLich> items,
            Map<String, Long> demTheoTrangThai) {}

    /** Ngưỡng SLA đang áp dụng cho một loại cảnh báo. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguongSla(
            /* chua-giao | chua-lien-he | qua-han-cham-soc | hen-chua-cap-nhat | tap-thu-chua-ket-qua */
            String loai,
            int phut,
            int phutMacDinh,
            /* true = chưa cấu hình, đang dùng mặc định */
            boolean macDinh,
            /* CLB của quy tắc đang áp dụng; null = quy tắc chung cả đơn vị (hoặc mặc định) */
            String locationId) {}

    /** Một lead đang vi phạm một ngưỡng SLA. Một lead có thể vi phạm nhiều loại cùng lúc. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CanhBaoSla(
            String loai,
            String leadId,
            String stage,
            String khachTen,
            String soDienThoai,
            String maKhach,
            String locationId,
            String locationTen,
            String saleId,
            String saleTen,
            String nguonTen,
            /* Mốc bắt đầu tính: lúc tạo lead, lúc hẹn chăm sóc, lúc kết thúc lịch hẹn / buổi tập */
            String mocLuc,
            /* mocLuc + ngưỡng */
            String hanLuc,
            int nguongPhut,
            long quaPhut,
            /* warning | critical */
            String mucDo) {}

    /** GET /lead/sla */
    public record BangSla(
            String luc,
            List<NguongSla> nguong,
            List<CanhBaoSla> items,
            Map<String, Long> demTheoLoai,
            long nghiemTrong,
            /* true khi số vi phạm vượt giới hạn trả về và danh sách bị cắt */
            boolean biCat) {}

    /** PUT /lead/sla/nguong — phut null hoặc 0 = bỏ cấu hình, quay về ngưỡng chung / mặc định. */
    public record DatNguongSla(String loai, String locationId, Integer phut) {}
}
