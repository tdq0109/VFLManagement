package vn.vfl.crm.service.sales.contract.pdf;

/**
 * Dữ liệu đổ vào mẫu PDF phụ lục ({@code templates/contract/phu-luc.html}) — cũng là
 * {@code contract_addenda.terms_snapshot} của bản đã ký.
 *
 * <p>Chuỗi đã định dạng, cùng lý do với {@link NoiDungHopDong}: in lại ra đúng từng ký tự.
 * Trường của loại kia để null ({@code giaHan} với phụ lục chuyển nhượng và ngược lại).
 */
public record NoiDungPhuLuc(
        String soPhuLuc,
        /* "gia-han" | "chuyen-nhuong" — mẫu rẽ nhánh theo trường này. */
        String loai,
        String tieuDe,
        String ngayLap,
        String soHopDong,
        String ngayHopDong,
        NoiDungHopDong.BenA benA,
        /* Hội viên đứng tên hợp đồng — người ký phụ lục gia hạn. */
        String tenBenB,
        Goi goi,
        GiaHan giaHan,
        ChuyenNhuong chuyenNhuong,
        String phi,
        String phiBangChu,
        String lyDoPhi,
        String lyDo,
        /* Ngày phụ lục có hiệu lực (hiệu lực của yêu cầu thay đổi). */
        String ngayHieuLuc,
        boolean banNhapNoiBo) {

    public record Goi(String maGoi, String tenGoi, String hieuLucTu, String hieuLucDen) {
    }

    public record GiaHan(String hanCu, String hanMoi) {
    }

    /** Bên chuyển nhượng = người đang dùng chỗ trong gói; bên nhận = người sẽ dùng. */
    public record ChuyenNhuong(Ben benChuyen, Ben benNhan, String quanHe) {
    }

    public record Ben(String hoTen, String maKhachHang, String dienThoai, String ngaySinh, String diaChi) {
    }
}
