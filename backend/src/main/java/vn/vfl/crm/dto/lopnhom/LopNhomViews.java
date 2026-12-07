package vn.vfl.crm.dto.lopnhom;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Lớp nhóm (CLS-01…03, SRS v2.2 — sau demo 24/10/2026). JSON trần, id dạng chuỗi — khớp
 * {@code features/lop-nhom/types.ts} của frontend.
 */
public final class LopNhomViews {

    private LopNhomViews() {}

    /** Category lớp (Yoga, Dance, Group X…). */
    public record DanhMuc(String id, String ten, boolean dangDung) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LuuDanhMuc(String ten, Boolean dangDung) {}

    /** Studio = phòng / khu vực của CLB ({@code spaces}). */
    public record Studio(String id, String ma, String ten, int sucChua, String locationId, boolean dangDung) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LuuStudio(String locationId, String ma, String ten, Integer sucChua) {}

    /** Studio update: name, capacity; {@code dangDung} false = deactivate, true = reactivate. Null fields keep the current value. */
    public record UpdateStudio(String ten, Integer sucChua, Boolean dangDung) {}

    public record Hlv(String id, String hoTen) {}

    /**
     * Một lớp nhóm (cả khoá).
     *
     * @param thu       thứ trong tuần có buổi: 1 = Thứ Hai … 7 = Chủ nhật
     * @param trangThai sap-dien-ra | dang-dien-ra | da-ket-thuc | ngung
     */
    public record Lop(String id, String ten, String danhMucId, String danhMucTen, String locationId, String locationTen,
                      String hlvId, String hlvTen, String studioId, String studioTen, int siSoToiDa, int soDangKy,
                      String batDau, String ketThuc, String gioBatDau, int thoiLuongPhut, List<Integer> thu,
                      String trangThai, String ghiChu, int soBuoi, int soBuoiConLai, int hanHuyPhut) {}

    /** Tạo / sửa lớp. {@code batDau}, {@code ketThuc}: yyyy-MM-dd; {@code gioBatDau}: HH:mm. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LuuLop(String ten, String danhMucId, String locationId, String hlvId, String studioId,
                         Integer siSoToiDa, String batDau, String ketThuc, String gioBatDau, Integer thoiLuongPhut,
                         List<Integer> thu, String ghiChu, Integer hanHuyPhut) {
        public LuuLop(String ten, String danhMucId, String locationId, String hlvId, String studioId,
                      Integer siSoToiDa, String batDau, String ketThuc, String gioBatDau, Integer thoiLuongPhut,
                      List<Integer> thu, String ghiChu) {
            this(ten, danhMucId, locationId, hlvId, studioId, siSoToiDa, batDau, ketThuc, gioBatDau, thoiLuongPhut,
                    thu, ghiChu, null);
        }
    }

    /** Một buổi của lớp. {@code trangThai}: scheduled | in_progress | completed | cancelled. */
    public record BuoiLop(String id, String lopId, String ten, String danhMucTen, String batDau, String ketThuc,
                          String hlvId, String hlvTen, String studioId, String studioTen, String locationId,
                          String trangThai, int siSoToiDa, int soDangKy, String lyDoHuy) {}

    /** Sửa riêng một buổi (đổi giờ / HLV / studio). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuaBuoi(String batDau, Integer thoiLuongPhut, String hlvId, String studioId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LyDo(String lyDo) {}

    /** Đăng ký của hội viên vào lớp. {@code trangThai}: registered | cancelled. {@code buoiId} trống = cả khoá. */
    public record DangKy(String id, String lopId, String khachId, String khachTen, String soDienThoai, String maKhach,
                         String maGoi, String goiHetHan, String trangThai, String dangKyLuc, String nguoiDangKy,
                         String huyLuc, String lyDoHuy, String buoiId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoDangKy(String khachId) {}

    /** Hội viên đủ điều kiện đăng ký (có gói hội viên gồm lớp nhóm, đang hiệu lực dùng được tại CLB). */
    public record HoiVienChon(String khachId, String hoTen, String soDienThoai, String maKhach, String maGoi,
                              String tenGoi, String hetHan) {}
}
