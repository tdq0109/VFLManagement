package vn.vfl.crm.service.sales.contract.pdf;

import java.util.List;

/**
 * Toàn bộ dữ liệu đổ vào mẫu PDF hợp đồng — và cũng chính là {@code terms_snapshot}.
 *
 * <p>Bố cục (03/11): trang 1 theo mẫu giấy của The A — "Hợp đồng hội viên" hoặc "Hợp đồng huấn luyện
 * viên" ({@link #laMauPt()}); sau đó là phụ lục đính kèm: chi tiết thanh toán, Phần II, Phụ lục 01–03. Điều khoản của Phần II và các phụ lục nằm cố định trong mẫu; bản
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
        boolean giaGomThue,
        /* 03/11 — trang 1 theo mẫu The A: "pt" (mọi dòng là gói PT → Hợp đồng huấn luyện viên) hoặc "hoi-vien".
           null ở snapshot cũ = hoi-vien. */
        String mauIn) {

    /** Same content with party B replaced (admin "Phát hành lại hợp đồng"). */
    public NoiDungHopDong voiBenB(BenB moi) {
        return new NoiDungHopDong(soHopDong, loaiHopDong, ngayLap, ngayPhatHanh, hangMau, banNhapNoiBo,
                benA, moi, dong, tongNiemYet, tongChietKhau, tongThanhToan, thueSuat, tienThue, daThanhToan,
                conLai, tongBangChu, khuyenMai, xacNhanNoiBo, ghiChu, truocThue, giaGomThue, mauIn);
    }

    /** Trang 1 dùng mẫu Hợp đồng huấn luyện viên. */
    public boolean laMauPt() {
        return "pt".equals(mauIn);
    }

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
     * <p>cccd: số CCCD đầy đủ, giải mã lúc dựng bản in; null (khách chưa nhập, snapshot cũ) thì
     * mẫu để trống cho lễ tân điền tay.
     */
    public record BenB(
            String hoTen,
            String maKhachHang,
            String dienThoai,
            String ngaySinh,
            String gioiTinh,
            String email,
            String diaChi,
            String lienHeKhanCap,
            /* 03/11 — mẫu The A tách hai ô "Họ tên người liên lạc khẩn cấp" / "Số điện thoại". null ở snapshot cũ. */
            String lienHeTen,
            String lienHeSdt,
            String cccd,
            /* ngày cấp CCCD, dd/MM/yyyy; null = để trống điền tay */
            String ngayCapCccd,
            /* 18/12/2026: guardian of a customer under 18, one line (name, relation, phone, ID); null = none */
            String nguoiGiamHo) {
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
            String dieuKhoan,
            /* 03/11 — mẫu The A: số buổi của gói PT / lớp ("24 buổi (tặng 2)"), null khi gói không tính buổi. */
            String soBuoi,
            boolean laPt) {
    }

    /**
     * Ô "A · Xác nhận nội bộ" của Phần I.E. Trường null = ô để trống, ký tay.
     *
     * <p>03/11: người tư vấn tách hai ô — {@code saleTen} (Sale phụ trách) và {@code ptTen} (PT phụ
     * trách), lấy từ người bán của hợp đồng (tối đa 2, Sale hoặc PT). Tên in kể cả khi chưa xác nhận;
     * dấu "ĐÃ XÁC NHẬN" chỉ có khi {@code tuVanLuc} khác null.
     */
    public record XacNhanNoiBo(
            /* Snapshot phát hành trước 03/11 ghi tên ô này là tuVanTen. */
            @com.fasterxml.jackson.annotation.JsonAlias("tuVanTen")
            String saleTen,
            String ptTen,
            String tuVanLuc,
            String keToanTen,
            String keToanLuc) {
    }
}
