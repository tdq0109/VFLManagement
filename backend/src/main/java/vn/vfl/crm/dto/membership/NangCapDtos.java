package vn.vfl.crm.dto.membership;

import java.math.BigDecimal;
import java.util.List;

public final class NangCapDtos {

    private NangCapDtos() {}

    /** {@code lyDoKhongDuoc} khác null = gói không nâng cấp được. Tiền gồm VAT. */
    public record LuaChon(String lyDoKhongDuoc, BigDecimal giaTriConLai, Integer buoiConLai, List<GoiDich> goi) {}

    public record GoiDich(String versionId, String ten, BigDecimal gia, BigDecimal tienBu) {}
}
