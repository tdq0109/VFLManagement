package vn.vfl.crm.service.sales.pricing;

import java.math.BigDecimal;
import java.util.List;

/**
 * Kiểu dữ liệu của bộ tính giá hợp đồng.
 *
 * <h2>Quy ước tiền — khóa tại đây, không suy từ tên cột</h2>
 *
 * <p>Mọi số tiền là {@link BigDecimal}, đơn vị VND, <strong>gross = ĐÃ GỒM THUẾ</strong>.
 * Căn cứ, không phải suy đoán:
 *
 * <ul>
 *   <li>{@code product_versions.list_price_gross} và {@code order_items.unit_price_gross} —
 *       tên cột trong V0 là {@code *_gross};</li>
 *   <li>{@code ck_order_items_6 CHECK (gross_amount = net_amount + tax_amount)} — gross là
 *       TỔNG, net là phần chưa thuế. Nếu gross là "chưa VAT" thì ràng buộc này vô nghĩa;</li>
 *   <li>CRM_Phan_tich_HoiVien_HopDong_v2.md §4.2: "Giá hiện tại là giá gross đã gồm thuế;
 *       giảm giá được áp trên gross".</li>
 * </ul>
 *
 * <p>Javadoc của {@code LeadHopDongService} trên nhánh tdq0109 nói ngược lại ("GIÁ Ở ĐÂY LUÔN
 * CHƯA VAT") và code ở đó ghi {@code net_amount = gross + tax}, vi phạm thẳng
 * {@code ck_order_items_6}. Mô tả sai; ba căn cứ trên thắng.
 *
 * <p>Suy ra: {@code tax = round(gross × rate / (1 + rate))}, {@code net = gross − tax}.
 *
 * <p>VND không có phần lẻ. Mọi số tiền được làm tròn về đồng nguyên
 * ({@code HALF_UP}, scale 0) rồi mới đặt scale 2 cho khớp {@code numeric(18,2)}. Ví dụ trong
 * yêu cầu — base 20.000.000, giảm 6.000.000 hợp lệ, 6.000.001 bị từ chối — chỉ đúng khi tính
 * bằng đồng nguyên.
 */
public final class ContractPricing {

    private ContractPricing() {
    }

    /** Loại hợp đồng, dùng để lọc phạm vi chương trình (D10). */
    public enum ContractType {
        NEW, RENEW, EXTENSION;

        public static ContractType from(String raw) {
            if (raw == null) return NEW;
            return switch (raw.trim().toLowerCase()) {
                case "renew", "renewal" -> RENEW;
                case "extension", "extend" -> EXTENSION;
                default -> NEW;
            };
        }
    }

    /**
     * Nguồn giảm giá chính của yêu cầu.
     *
     * <p>D09 (một nguồn) chỉ còn đúng với {@link ContractPricingCalculator#tinh}. Từ đợt C
     * (PAY-02, ORD-01, QĐ2 họp 15/10) khuyến mại và giảm tay CỘNG DỒN qua
     * {@link ContractPricingCalculator#tinhCongDon}: {@code PROGRAM} vẫn có thể kèm số tiền giảm
     * tay, {@code MANUAL} vẫn có thể kèm chương trình.
     */
    public enum DiscountSource {
        /** Không có khoản giảm cấp hợp đồng (từng dòng vẫn có thể hạ đơn giá). */
        NONE,
        /** Chọn một chương trình khuyến mãi đã cấu hình. */
        PROGRAM,
        /** Nhập thẳng số tiền giảm; cần {@code CONTRACT_DISCOUNT_MANUAL} và lý do. */
        MANUAL
    }

    /**
     * Một dòng gói trong hợp đồng, ở dạng đã giải quyết xong tham chiếu danh mục.
     *
     * @param productId        sản phẩm — dùng để đối chiếu phạm vi chương trình
     * @param productVersionId phiên bản giá đang bán
     * @param quantity         số lượng, &gt; 0
     * @param listPriceGross   giá niêm yết của phiên bản, gross. <strong>Đây</strong> là căn cứ
     *                         tính base, không phải {@code unitPriceGross} — xem
     *                         {@link Breakdown#baseAmount()}
     * @param unitPriceGross   đơn giá thực bán, gross; ≤ listPriceGross sau khi chuẩn hoá
     * @param floorPriceGross  giá sàn của phiên bản, có thể null
     * @param taxRate          thuế suất 0..1
     */
    public record Line(
            Long productId,
            Long productVersionId,
            int quantity,
            BigDecimal listPriceGross,
            BigDecimal unitPriceGross,
            BigDecimal floorPriceGross,
            BigDecimal taxRate) {
    }

    /**
     * Yêu cầu tính giá.
     *
     * @param branchId        CLB bán — lọc phạm vi chương trình
     * @param contractType    loại hợp đồng — lọc phạm vi chương trình (D10)
     * @param lines           các dòng gói; rỗng là lỗi
     * @param source          nguồn giảm cấp hợp đồng
     * @param promotionId     bắt buộc khi {@code source = PROGRAM}
     * @param manualAmount    bắt buộc khi {@code source = MANUAL}
     * @param manualReason    bắt buộc khi {@code source = MANUAL}
     * @param mayDiscountManually caller đã kiểm {@code CONTRACT_DISCOUNT_MANUAL} chưa.
     *                            Service KHÔNG tự đọc principal: nó là hàm tính, còn quyền
     *                            thuộc về tầng gọi — nhưng nó từ chối nếu cờ là false, để
     *                            không có đường nào lập hợp đồng giảm tay mà bỏ qua kiểm quyền
     * @param mayApproveBelowFloor caller đã kiểm quyền duyệt bán dưới giá sàn chưa
     */
    public record Request(
            Long branchId,
            ContractType contractType,
            List<Line> lines,
            DiscountSource source,
            Long promotionId,
            BigDecimal manualAmount,
            String manualReason,
            boolean mayDiscountManually,
            boolean mayApproveBelowFloor) {
    }

    /** Chương trình khuyến mãi ở dạng đã đọc ra khỏi DB, đủ để tính và để chụp snapshot. */
    public record Program(
            Long id,
            String code,
            String name,
            /** {@code percent} hoặc {@code amount} — từ vựng của schema, xem D-SPEC-03. */
            String kind,
            /** percent: 0..100 (20 = 20%). amount: số tiền VND. */
            BigDecimal value,
            /** id sản phẩm trong phạm vi; rỗng = mọi sản phẩm. */
            List<Long> productIds) {
    }

    /** Kết quả phân bổ cho một dòng. Tổng các dòng luôn khớp tổng hợp đồng. */
    public record LineBreakdown(
            int lineNo,
            Long productVersionId,
            int quantity,
            BigDecimal listPriceGross,
            BigDecimal unitPriceGross,
            /** quantity × listPriceGross */
            BigDecimal lineBase,
            /** phần giảm do hạ đơn giá của chính dòng này */
            BigDecimal lineDiscount,
            /** phần giảm cấp hợp đồng phân bổ xuống dòng này */
            BigDecimal allocatedDiscount,
            /** lineBase − lineDiscount − allocatedDiscount, gross đã gồm thuế */
            BigDecimal grossAmount,
            BigDecimal taxRate,
            BigDecimal taxAmount,
            /** grossAmount − taxAmount */
            BigDecimal netAmount) {
    }

    /**
     * Kết quả tính giá — nguồn chính thức. FE hiển thị, không tính lại.
     *
     * @param baseAmount      Σ(quantity × listPriceGross). <strong>Giá niêm yết</strong>, trước
     *                        mọi khoản giảm. Dùng giá niêm yết chứ không phải đơn giá đã bán là
     *                        điều làm trần 30% không lách được: hạ đơn giá không thu nhỏ base
     *                        nên không nới được trần
     * @param eligibleBase    phần base thuộc phạm vi chương trình đang chọn
     * @param lineDiscount    Σ phần giảm do hạ đơn giá từng dòng
     * @param sourceDiscount  phần giảm do chương trình hoặc nhập tay
     * @param discountAmount  lineDiscount + sourceDiscount — con số chịu trần
     * @param capAmount       round(baseAmount × 0,30)
     * @param effectiveRate   discountAmount / baseAmount, 6 chữ số thập phân
     * @param fingerprint     dấu vân tay của input; lệnh xác nhận gửi lại để phát hiện stale
     * @param notes           lý do một chương trình không áp được, hoặc ghi chú tính toán
     */
    public record Breakdown(
            BigDecimal baseAmount,
            BigDecimal eligibleBase,
            DiscountSource source,
            Long promotionId,
            String promotionCode,
            String promotionName,
            String promotionKind,
            BigDecimal promotionValue,
            String manualReason,
            BigDecimal lineDiscount,
            BigDecimal sourceDiscount,
            BigDecimal discountAmount,
            BigDecimal capAmount,
            BigDecimal effectiveRate,
            BigDecimal totalGross,
            BigDecimal totalTax,
            BigDecimal totalNet,
            List<LineBreakdown> lines,
            String fingerprint,
            List<String> notes) {
    }

    /**
     * Kết quả tính giá có CỘNG DỒN khoản giảm (đợt C — PAY-02, ORD-01, PAY-10).
     *
     * <p>Thứ tự áp theo PAY-02: khuyến mại → voucher → giảm tay. {@code tong} là bảng giá thật của
     * đơn: {@code tong.sourceDiscount = giamKhuyenMai + giamTay}, phân bổ xuống dòng và tách thuế
     * như trước. Voucher KHÔNG nằm trong giá hợp đồng (giả định G11: voucher chỉ được "tiêu mã" ở màn
     * Voucher) — {@code giamVoucher} là phần đã tiêu cho đơn, chỉ để tính trần 30%.
     *
     * @param tong          bảng giá gộp; {@code source} = PROGRAM nếu có chương trình, MANUAL nếu
     *                      chỉ giảm tay, NONE nếu không có khoản giảm cấp hợp đồng
     * @param giamKhuyenMai phần giảm của chương trình (0 khi không có)
     * @param giamVoucher   voucher đã tiêu cho đơn (chưa đảo) — chỉ tính trần
     * @param giamTay       phần giảm tay (0 khi không có)
     * @param tongChiuTran  {@code tong.discountAmount + giamVoucher} — con số so với trần 30%
     */
    public record KetQuaCongDon(
            Breakdown tong,
            BigDecimal giamKhuyenMai,
            BigDecimal giamVoucher,
            BigDecimal giamTay,
            BigDecimal tongChiuTran) {

        public boolean coKhuyenMai() {
            return tong.promotionId() != null;
        }

        public boolean coGiamTay() {
            return giamTay.signum() > 0;
        }

        /**
         * Bảng giá CHIẾU theo từng nguồn, để ghi {@code contract_discounts} mỗi nguồn một dòng (V35:
         * duy nhất theo {@code (tenant, order, source)}).
         *
         * <p>Chỉ một nguồn thì trả lại chính {@code tong} — bản ghi giống hệt trước đợt C. Hai nguồn
         * thì: dòng {@code program} mang phần giảm của chương trình CỘNG phần giảm từng dòng (nếu có),
         * dòng {@code manual} chỉ mang số giảm tay — cộng hai dòng ra đúng {@code tong.discountAmount},
         * không đếm giảm dòng hai lần. Cả hai dòng mang cùng vân tay của báo giá gộp.
         */
        public List<Breakdown> theoNguon() {
            if (!coKhuyenMai() || !coGiamTay()) {
                return List.of(tong);
            }
            Breakdown t = tong;
            BigDecimal giamKm = t.lineDiscount().add(giamKhuyenMai);
            Breakdown km = new Breakdown(
                    t.baseAmount(), t.eligibleBase(), DiscountSource.PROGRAM,
                    t.promotionId(), t.promotionCode(), t.promotionName(), t.promotionKind(),
                    t.promotionValue(), null,
                    t.lineDiscount(), giamKhuyenMai, giamKm, t.capAmount(), tyLe(giamKm, t.baseAmount()),
                    t.totalGross(), t.totalTax(), t.totalNet(), t.lines(), t.fingerprint(), t.notes());
            Breakdown tay = new Breakdown(
                    t.baseAmount(), t.eligibleBase(), DiscountSource.MANUAL,
                    null, null, null, null, null, t.manualReason(),
                    BigDecimal.ZERO.setScale(2), giamTay, giamTay, t.capAmount(), tyLe(giamTay, t.baseAmount()),
                    t.totalGross(), t.totalTax(), t.totalNet(), t.lines(), t.fingerprint(), t.notes());
            return List.of(km, tay);
        }

        private static BigDecimal tyLe(BigDecimal giam, BigDecimal base) {
            return base.signum() == 0 ? BigDecimal.ZERO.setScale(6)
                    : giam.divide(base, 6, java.math.RoundingMode.HALF_UP);
        }
    }
}
