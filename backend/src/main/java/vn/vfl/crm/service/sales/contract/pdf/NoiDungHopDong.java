package vn.vfl.crm.service.sales.contract.pdf;

import java.util.List;

/**
 * Toàn bộ dữ liệu đổ vào mẫu PDF hợp đồng — và cũng chính là {@code terms_snapshot}.
 *
 * <p>Bố cục theo mẫu "Hợp đồng dịch vụ hội viên — Tầng 1" ({@code hop_dong_trong.html}): phần
 * đầu, hai bên, bảng gói, tổng tiền, Phần I.E (tài liệu hợp thành + xác nhận nội bộ), Phần II,
 * Phụ lục 01–03, khối ký kết. Điều khoản của Phần II và các phụ lục nằm cố định trong mẫu; bản
 * ghi này chỉ mang phần thay đổi theo từng hợp đồng.
 *
 * <h2>Vì sao mọi trường đều là chuỗi đã định dạng</h2>
 *
 * Bản ghi này được lưu thành JSON lúc phát hành rồi đọc lại lúc ký để in bản có chữ ký. Nếu nó
 * giữ {@code BigDecimal}/{@code LocalDate} thì bản ký phải định dạng lại, và một lần đổi cách
 * định dạng (dấu phân cách nghìn, múi giờ) sẽ làm bản ký hiển thị khác bản phát hành mà người
 * ta đã đọc. Chuỗi đã định dạng thì in lại ra đúng từng ký tự.
 *
 * <p>Không có trường nào đọc lại từ DB lúc ký: đổi tên khách, sửa điều khoản gói sau phát hành
 * không được chạm vào nội dung mà khách đã ký.
 */
public record NoiDungHopDong(
        String soHopDong,
        String loaiHopDong,
        String ngayLap,
        String ngayPhatHanh,
        /* "Tầng 1" — hạng mẫu hợp đồng, in cạnh số hợp đồng. */
        String hangMau,
        /* Hiện dải "BẢN NHÁP NỘI BỘ — chờ luật sư rà soát" cho tới khi tenant đánh dấu mẫu đã duyệt. */
        boolean banNhapNoiBo,
        BenA benA,
        BenB benB,
        List<Dong> dong,
        String tongNiemYet,
        String tongChietKhau,
        String tongThanhToan,
        String thueSuat,
        String tienThue,
        String daThanhToan,
        String conLai,
        String tongBangChu,
        String khuyenMai,
        XacNhanNoiBo xacNhanNoiBo,
        String ghiChu,
        /* QĐ1: tổng sau chiết khấu, CHƯA VAT — VAT cộng lên số này ra tổng thanh toán. */
        String truocThue,
        /* Mọi dòng lập trước V39 (giá đã gồm VAT): in theo cách cũ "Trong đó VAT". */
        boolean giaGomThue) {

    /** Bên A: pháp nhân của tenant, cùng CLB nơi bán. */
    public record BenA(
            String thuongHieu,
            String tenPhapNhan,
            String maSoThue,
            String diaChi,
            String dienThoai,
            String nguoiDaiDien,
            String chucVu,
            String tenClb,
            String diaChiClb,
            String dienThoaiClb) {
    }

    /**
     * Bên B: hội viên.
     *
     * <p>Không có số CCCD: nó được lưu mã hoá và hệ thống chưa có đường giải mã để in. Mẫu để
     * trống cho lễ tân điền tay, đúng như ghi chú "(chưa quét — điền tay tại quầy)" của mẫu gốc.
     */
    public record BenB(
            String hoTen,
            String maKhachHang,
            String dienThoai,
            String ngaySinh,
            String gioiTinh,
            String email,
            String diaChi,
            String lienHeKhanCap) {
    }

    public record Dong(
            int stt,
            String ten,
            String thoiHan,
            String ngayBatDau,
            /** Ngày kết thúc tính từ ngày bắt đầu hẹn + thời hạn (cùng luật kích hoạt); null khi không hẹn ngày. */
            String ngayKetThuc,
            List<String> nguoiSuDung,
            int soLuong,
            String niemYet,
            String chietKhau,
            String donGia,
            String thanhTien,
            String dieuKhoan) {
    }

    /** Ô "A · Xác nhận nội bộ" của Phần I.E. Trường null = ô để trống, ký tay. */
    public record XacNhanNoiBo(
            String tuVanTen,
            String tuVanLuc,
            String keToanTen,
            String keToanLuc) {
    }
}
