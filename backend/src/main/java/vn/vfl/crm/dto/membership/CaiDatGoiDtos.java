package vn.vfl.crm.dto.membership;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class CaiDatGoiDtos {

    private CaiDatGoiDtos() {}

    public record ChuyenNhuong(boolean bat, boolean coPhi, boolean nguoiNhanCungClb, String lichDaDat) {}

    public record GiaHan(boolean choGiaHanHetHan, int hetHanTrongNgay) {}

    /** {@code duocSua}: chỉ Quản trị được lưu. Bỏ qua khi gửi lên. */
    public record CaiDat(ChuyenNhuong chuyenNhuong, GiaHan giaHan, boolean duocSua) {}

    /** Phí xem trước (gồm VAT). {@code phi} null = không thu hoặc chưa khai sản phẩm phí. */
    public record BaoPhi(String lyDoKhongDuoc, OffsetDateTime hanCu, OffsetDateTime hanMoi,
                         BigDecimal phi, boolean thieuSanPhamPhi) {}
}
