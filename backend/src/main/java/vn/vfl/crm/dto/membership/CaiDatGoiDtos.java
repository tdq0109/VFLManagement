package vn.vfl.crm.dto.membership;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class CaiDatGoiDtos {

    private CaiDatGoiDtos() {}

    public record ChuyenNhuong(boolean bat, boolean coPhi, boolean nguoiNhanCungClb, String lichDaDat) {}

    public record GiaHan(boolean choGiaHanHetHan, int hetHanTrongNgay) {}

    /**
     * {@code duocSua}: chỉ Quản trị được lưu. Bỏ qua khi gửi lên. {@code freeServiceUses} null when sent = keep
     * the stored value (older clients). {@code focTeachingFee}: fixed fee (VND) paid to the coach per FOC session
     * taught (V87); null when sent = keep the stored value.
     */
    public record CaiDat(ChuyenNhuong chuyenNhuong, GiaHan giaHan, boolean duocSua, FreeServiceUses freeServiceUses,
                         Long focTeachingFee) {
        public CaiDat(ChuyenNhuong chuyenNhuong, GiaHan giaHan, boolean duocSua, FreeServiceUses freeServiceUses) {
            this(chuyenNhuong, giaHan, duocSua, freeServiceUses, null);
        }
    }

    /**
     * Phí xem trước (gồm VAT). {@code phi} null = không thu hoặc chưa khai sản phẩm phí.
     * {@code free}: this use is one of the package's free uses (15/12/2026), so no fee will be raised.
     */
    public record BaoPhi(String lyDoKhongDuoc, OffsetDateTime hanCu, OffsetDateTime hanMoi,
                         BigDecimal phi, boolean thieuSanPhamPhi, boolean free) {
        public BaoPhi(String lyDoKhongDuoc, OffsetDateTime hanCu, OffsetDateTime hanMoi, BigDecimal phi,
                      boolean thieuSanPhamPhi) {
            this(lyDoKhongDuoc, hanCu, hanMoi, phi, thieuSanPhamPhi, false);
        }
    }

    /** Company setting: free uses of each service per membership / PT package (0..99). */
    public record FreeServiceUses(int transfer, int upgrade, int freeze) {}
}
