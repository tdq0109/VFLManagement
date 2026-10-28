package vn.vfl.crm.dto.nhanvien;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Xếp ca làm việc + giờ hoạt động CLB (SRS STF-03, SYS-02) — khớp
 * {@code CRM-VFL/src/features/nhan-vien/xepCa.ts}.
 *
 * <p>Quy ước thế hệ 2: id chuỗi, ngày yyyy-MM-dd, giờ HH:mm (giờ CLB), mốc thời gian ISO UTC,
 * field null không ghi ra.
 */
public final class XepCaViews {

    private XepCaViews() {}

    public record Clb(String id, String ten) {}

    /** Giờ hoạt động một thứ trong tuần (1 = Thứ Hai … 7 = Chủ nhật). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GioMoCua(int thu, boolean nghi, String mo, String dong, boolean quaDem) {}

    /** Mẫu ca của CLB (shift_templates). */
    public record Mau(String id, String ma, String ten, String batDau, String ketThuc, boolean quaDem,
                      int nghiGiuaCaPhut, int soCaSapToi) {}

    /** Nhân viên làm ở CLB: CLB chính hoặc có vị trí còn hiệu lực ở CLB. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NhanVien(String id, String maNhanVien, String hoTen, List<String> viTri, String trangThai) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Ca(String id, String nhanVienId, String locationId, String locationTen,
                     String batDau, String ketThuc, String mauId, String mauTen, int nghiGiuaCaPhut,
                     /* scheduled | completed */
                     String trangThai,
                     /* số buổi PT của HLV đang nằm trong ca này */
                     int soBuoiPt,
                     /* nhân viên tự khai (người xếp = chính tài khoản của nhân viên) */
                     boolean tuKhai) {}

    /**
     * Lịch chặn ({@code employee_busy_blocks}): khoảng nhân viên bận, không nhận buổi PT.
     * {@code loai}: planned_break | internal_work | personal_busy. {@code lyDo} null khi riêng tư
     * và người xem không phải chính nhân viên hay người xếp ca.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Chan(String id, String nhanVienId, String locationId, String batDau, String ketThuc,
                       String loai, String lyDo, boolean rieng, boolean tuKhai) {}

    /** Nghỉ phép / OFF đã duyệt hoặc đang chờ duyệt (để xếp ca né). */
    public record Nghi(String nhanVienId, String batDau, String ketThuc, String loai, String trangThai) {}

    public record Quyen(
            /* tạo / sửa / huỷ ca của người khác */
            boolean xepCa,
            /* sửa mẫu ca và giờ hoạt động CLB */
            boolean cauHinh,
            /* tự khai ca / lịch chặn của chính mình (chế độ "Lịch làm của tôi") */
            boolean tuKhai) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BangCa(Clb clb, List<Clb> dsClb, String tuNgay, String denNgay,
                         /* đủ 7 ngày khi CLB đã khai; rỗng = chưa khai (không chặn) */
                         List<GioMoCua> gioMoCua,
                         List<Mau> mau, List<NhanVien> nhanVien, List<Ca> ca, List<Nghi> nghi,
                         List<Chan> chan, Quyen quyen,
                         /* "quan-ly" (Nhân sự → Xếp ca) | "ca-nhan" (Lịch PT → Lịch làm của tôi) */
                         String cheDo,
                         /* nhân viên của người đang xem (null nếu tài khoản chưa gắn hồ sơ) */
                         String toi) {}

    /* ───────────── Lệnh ghi ───────────── */

    /**
     * Tạo ca cho nhiều nhân viên × nhiều ngày một lần. Có {@code mauId} thì lấy giờ của mẫu;
     * không thì dùng {@code batDau} / {@code ketThuc} (HH:mm), {@code quaDem} khi ca kết thúc
     * sang ngày hôm sau.
     */
    public record TaoCa(String locationId, List<String> nhanVienIds, List<String> ngays, String mauId,
                        String batDau, String ketThuc, Boolean quaDem, Integer nghiGiuaCaPhut) {}

    public record BoQua(String nhanVienId, String ngay, String lyDo) {}

    public record KetQua(int daTao, List<BoQua> boQua) {}

    public record SuaCa(String mauId, String batDau, String ketThuc, Boolean quaDem, Integer nghiGiuaCaPhut) {}

    /** Chép ca tuần {@code tuTuan} (thứ Hai) sang tuần {@code denTuan} (thứ Hai) của một CLB. */
    public record ChepTuan(String locationId, String tuTuan, String denTuan) {}

    public record LuuMau(String locationId, String ma, String ten, String batDau, String ketThuc,
                         Boolean quaDem, Integer nghiGiuaCaPhut) {}

    public record LuuGioMoCua(String locationId, List<GioMoCua> ngay) {}

    /**
     * Tạo lịch chặn cho nhiều nhân viên × nhiều ngày, cùng khung giờ trong ngày ({@code batDau} &lt;
     * {@code ketThuc}, HH:mm). Chế độ cá nhân bỏ qua {@code nhanVienIds} (luôn là chính mình).
     */
    public record TaoChan(String locationId, List<String> nhanVienIds, List<String> ngays, String batDau,
                          String ketThuc, String loai, String lyDo, Boolean rieng) {}
}
