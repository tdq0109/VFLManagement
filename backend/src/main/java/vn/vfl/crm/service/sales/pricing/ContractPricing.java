package vn.vfl.crm.service.sales.pricing;

import java.math.BigDecimal;
import java.util.List;

/**
 * Kiểu dữ liệu của bộ tính giá hợp đồng.
 *
 * <h2>Quy ước tiền (QĐ1, 13/10/2026 — SRS v2.1 PAY-02, BR-37, AC-020)</h2>
 *
 * <p>Mọi số tiền là {@link BigDecimal}, đơn vị VND. Giá niêm yết ({@code listPriceGross}), đơn giá
 * ({@code unitPriceGross}), base, các khoản giảm và trần 30% là tiền <strong>CHƯA VAT</strong>.
 * Thuế cộng theo dòng: {@code tax = round(net × rate)}, {@code gross = net + tax} — gross là số
 * khách trả. Tên {@code *Gross} giữ lại từ tên cột V0; xem {@link ThueVat}.
 *
 * <p>Trước V39 lớp này coi giá niêm yết là giá đã gồm thuế và tách thuế ra; QĐ1 đổi điều đó.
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
     * @param listPriceGross   giá niêm yết của phiên bản, CHƯA VAT. <strong>Đây</strong> là căn cứ
     *                         tính base, không phải {@code unitPriceGross} — xem
     *                         {@link Breakdown#baseAmount()}
     * @param unitPriceGross   đơn giá thực bán, chưa VAT; ≤ listPriceGross sau khi chuẩn hoá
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
     * @param promotionIds    (31/10) MỌI chương trình áp cho hợp đồng, theo thứ tự người lập chọn.
     *                        {@code promotionId} luôn là phần tử đầu (giữ cho chỗ đọc cũ); một chương
     *                        trình thì danh sách đúng một phần tử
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
            boolean mayApproveBelowFloor,
            List<Long> promotionIds) {

        public Request {
            /* Hai trường nói cùng một chuyện — chuẩn hoá về một: danh sách không trùng, không null;
               promotionId = phần tử đầu. Gửi mỗi promotionId (đường cũ) = danh sách một phần tử. */
            java.util.LinkedHashSet<Long> ds = new java.util.LinkedHashSet<>();
            if (promotionIds != null) {
                promotionIds.stream().filter(java.util.Objects::nonNull).forEach(ds::add);
            }
            if (ds.isEmpty() && promotionId != null) ds.add(promotionId);
            promotionIds = List.copyOf(ds);
            promotionId = promotionIds.isEmpty() ? null : promotionIds.get(0);
        }

        /** Dạng một chương trình — trước 31/10. */
        public Request(Long branchId, ContractType contractType, List<Line> lines, DiscountSource source,
                       Long promotionId, BigDecimal manualAmount, String manualReason,
                       boolean mayDiscountManually, boolean mayApproveBelowFloor) {
            this(branchId, contractType, lines, source, promotionId, manualAmount, manualReason,
                    mayDiscountManually, mayApproveBelowFloor, null);
        }
    }

    /**
     * Phần giảm của MỘT chương trình trong hợp đồng (31/10 — nhiều khuyến mãi, áp nối tiếp).
     *
     * @param program      chương trình
     * @param giam         số tiền chương trình này giảm (0 với chương trình chỉ tặng kèm, hoặc không
     *                     dòng nào thuộc phạm vi)
     * @param eligibleBase phần còn lại của các dòng trong phạm vi lúc chương trình được áp — chương
     *                     trình đầu là giá niêm yết, chương trình sau là phần đã trừ các chương trình trước
     */
    public record KhoanKm(Program program, BigDecimal giam, BigDecimal eligibleBase) {
    }

    /** Chương trình khuyến mãi ở dạng đã đọc ra khỏi DB, đủ để tính và để chụp snapshot. */
    public record Program(
            Long id,
            String code,
            String name,
            /** {@code percent}, {@code amount} hoặc {@code gift} (V48, giảm 0) — từ vựng của schema, xem D-SPEC-03. */
            String kind,
            /** percent: 0..100 (20 = 20%). amount: số tiền VND. */
            BigDecimal value,
            /** id sản phẩm trong phạm vi; rỗng = mọi sản phẩm. */
            List<Long> productIds,
            /** V48: tháng tặng thêm cho mỗi gói trong phạm vi (0 = không). */
            int giftMonths,
            /** V48: buổi PT tặng thêm cho mỗi gói PT trong phạm vi (0 = không). */
            int giftSessions,
            /** V48: vật phẩm tặng kèm, null = không. */
            String giftItem,
            /** V80: gift days added to every package in scope (0 = none). */
            int giftDays) {

        public Program(Long id, String code, String name, String kind, BigDecimal value, List<Long> productIds,
                       int giftMonths, int giftSessions, String giftItem) {
            this(id, code, name, kind, value, productIds, giftMonths, giftSessions, giftItem, 0);
        }

        /** Chương trình chỉ giảm tiền, không kèm quà — dạng có từ trước V48. */
        public Program(Long id, String code, String name, String kind, BigDecimal value,
                       List<Long> productIds) {
            this(id, code, name, kind, value, productIds, 0, 0, null, 0);
        }

        /** Có quà tặng kèm nào không (tháng / buổi / vật phẩm). */
        public boolean coQuaTang() {
            return giftMonths > 0 || giftDays > 0 || giftSessions > 0 || (giftItem != null && !giftItem.isBlank());
        }

        /** Sản phẩm có trong phạm vi chương trình không (phạm vi rỗng = mọi sản phẩm). */
        public boolean apCho(Long productId) {
            return productIds == null || productIds.isEmpty()
                    || (productId != null && productIds.contains(productId));
        }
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
            /** (lineBase − lineDiscount − allocatedDiscount) + VAT — số khách trả của dòng */
            BigDecimal grossAmount,
            BigDecimal taxRate,
            BigDecimal taxAmount,
            /** lineBase − lineDiscount − allocatedDiscount — tiền dòng chưa VAT */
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
            List<String> notes,
            /** 31/10: từng chương trình đã áp, theo thứ tự áp; rỗng khi không có chương trình. */
            List<KhoanKm> khuyenMai) {

        public Breakdown {
            khuyenMai = khuyenMai == null ? List.of() : List.copyOf(khuyenMai);
        }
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
            if (tong.khuyenMai().size() > 1) {
                return theoNguonNhieuKm();
            }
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
                    t.totalGross(), t.totalTax(), t.totalNet(), t.lines(), t.fingerprint(), t.notes(),
                    t.khuyenMai());
            Breakdown tay = dongGiamTay(t);
            return List.of(km, tay);
        }

        private Breakdown dongGiamTay(Breakdown t) {
            return new Breakdown(
                    t.baseAmount(), t.eligibleBase(), DiscountSource.MANUAL,
                    null, null, null, null, null, t.manualReason(),
                    BigDecimal.ZERO.setScale(2), giamTay, giamTay, t.capAmount(), tyLe(giamTay, t.baseAmount()),
                    t.totalGross(), t.totalTax(), t.totalNet(), t.lines(), t.fingerprint(), t.notes(), List.of());
        }

        /**
         * Nhiều chương trình (31/10): mỗi chương trình một dòng {@code program} (V52: duy nhất theo
         * {@code (tenant, order, source, promotion)}). Phần giảm từng dòng (nếu có) nằm ở dòng chương
         * trình ĐẦU — như bản một chương trình — để cộng mọi dòng ra đúng {@code tong.discountAmount},
         * không đếm giảm dòng hai lần. Dòng giảm tay (nếu có) đứng cuối.
         */
        private List<Breakdown> theoNguonNhieuKm() {
            Breakdown t = tong;
            List<Breakdown> out = new java.util.ArrayList<>();
            boolean dau = true;
            for (KhoanKm k : t.khuyenMai()) {
                Program p = k.program();
                BigDecimal giamDong = dau ? t.lineDiscount() : BigDecimal.ZERO.setScale(2);
                BigDecimal cong = giamDong.add(k.giam());
                out.add(new Breakdown(
                        t.baseAmount(), k.eligibleBase(), DiscountSource.PROGRAM,
                        p.id(), p.code(), p.name(), p.kind(), p.value(), null,
                        giamDong, k.giam(), cong, t.capAmount(), tyLe(cong, t.baseAmount()),
                        t.totalGross(), t.totalTax(), t.totalNet(), t.lines(), t.fingerprint(), t.notes(),
                        List.of(k)));
                dau = false;
            }
            if (coGiamTay()) out.add(dongGiamTay(t));
            return List.copyOf(out);
        }

        private static BigDecimal tyLe(BigDecimal giam, BigDecimal base) {
            return base.signum() == 0 ? BigDecimal.ZERO.setScale(6)
                    : giam.divide(base, 6, java.math.RoundingMode.HALF_UP);
        }
    }
}
