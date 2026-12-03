package vn.vfl.crm.service.sales.pricing;

import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.KetQuaCongDon;
import vn.vfl.crm.service.sales.pricing.ContractPricing.KhoanKm;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Line;
import vn.vfl.crm.service.sales.pricing.ContractPricing.LineBreakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Request;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Tính tiền hợp đồng: base, khoản giảm, trần 30%, phân bổ xuống dòng và tách thuế.
 *
 * <h2>Một bộ tính, hai lối vào</h2>
 *
 * Lớp này là <strong>nơi duy nhất</strong> quyết định số tiền của một hợp đồng. Màn Hợp đồng và
 * bước "Chốt đăng ký" của màn Lead gọi cùng nó. Trước đây {@code LeadHopDongService} tự tính
 * theo cách riêng — và cách riêng đó ghi {@code net_amount = gross + tax}, đặt cả
 * {@code discount_rate} lẫn {@code discount_amount} cho cùng một khoản giảm, và không biết tới
 * trần 30% nào. Hai bộ tính tiền trong một hệ thống là hai câu trả lời cho cùng một câu hỏi.
 *
 * <h2>Trần 30% và các đường lách</h2>
 *
 * Trần là <em>tổng</em> khoản giảm so với <em>giá niêm yết</em>:
 *
 * <pre>
 *   baseAmount     = Σ (quantity × listPriceGross)          ← giá NIÊM YẾT
 *   lineDiscount   = Σ (quantity × (listPrice − unitPrice)) ← hạ đơn giá cũng là giảm
 *   sourceDiscount = chương trình HOẶC nhập tay             ← D09: một nguồn
 *   discount       = lineDiscount + sourceDiscount
 *   yêu cầu:  discount ≤ round(baseAmount × 0,30)
 * </pre>
 *
 * Ba đường lách bị chặn bởi chính công thức này, không phải bởi điều kiện thêm vào:
 *
 * <ol>
 *   <li><strong>Hạ đơn giá rồi vẫn giảm 30%.</strong> Base lấy từ giá niêm yết nên hạ đơn giá
 *       không thu nhỏ base; phần hạ đó lại được cộng vào {@code discount}. Giảm hai lần vẫn
 *       chỉ có một trần.</li>
 *   <li><strong>Giảm từng dòng thay vì giảm tổng.</strong> Cùng lý do: mọi khoản giảm ở mọi
 *       cấp đều chảy vào một con số duy nhất.</li>
 *   <li><strong>Chương trình cộng thêm nhập tay.</strong> {@code Request.source} là một giá
 *       trị enum, không phải danh sách. Gửi kèm dữ liệu của nguồn kia bị từ chối ở
 *       {@link #kiemNguon}.</li>
 * </ol>
 *
 * Voucher chưa được nối vào đây — cố ý. Xem ghi chú 4 của V6.
 *
 * <h2>Thuế (QĐ1)</h2>
 *
 * Giá niêm yết, base, mọi khoản giảm và trần 30% đều là tiền CHƯA VAT (PAY-02: "Σ (giá niêm yết
 * chưa VAT − khuyến mại − voucher − giảm tay) + VAT"). Thuế cộng theo từng dòng sau phân bổ giảm,
 * qua {@link ThueVat}; {@code totalGross} là số khách trả.
 *
 * <h2>Làm tròn</h2>
 *
 * VND đồng nguyên, {@code HALF_UP}. Phân bổ khoản giảm xuống các dòng theo tỷ trọng base của
 * dòng; phần dư do làm tròn dồn vào <em>dòng cuối cùng còn nhận được</em> để
 * {@code Σ lines.grossAmount ≡ totalGross} — bằng nhau tuyệt đối, không phải xấp xỉ.
 */
public final class ContractPricingCalculator {

    /** Trần tổng khoản giảm trên giá trị hợp đồng trước giảm. Không quyền nào vượt được. */
    public static final BigDecimal CAP_RATE = new BigDecimal("0.30");

    /** VND: làm tròn về đồng nguyên rồi mới đặt scale 2 cho khớp numeric(18,2). */
    private static final int TIEN_SCALE = 2;

    private ContractPricingCalculator() {
    }

    /** Làm tròn về đồng nguyên VND, trả về scale 2. */
    static BigDecimal vnd(BigDecimal v) {
        return v.setScale(0, RoundingMode.HALF_UP).setScale(TIEN_SCALE, RoundingMode.UNNECESSARY);
    }

    /**
     * Tính giá.
     *
     * @param req     yêu cầu đã giải quyết xong tham chiếu danh mục
     * @param program chương trình đã đọc và đã qua kiểm điều kiện áp dụng; null khi
     *                {@code source != PROGRAM}. Lớp này KHÔNG tự kiểm hiệu lực/phạm vi CLB —
     *                đó là việc của {@code PromotionEligibilityService}, nơi có DB và đồng hồ
     * @throws ProblemException 422 khi input không hợp lệ, 409 khi vượt trần
     */
    public static Breakdown tinh(Request req, Program program) {
        Objects.requireNonNull(req, "request");
        List<Line> lines = req.lines();
        if (lines == null || lines.isEmpty()) {
            throw ProblemException.badRequest("Hợp đồng phải có ít nhất một dòng gói.");
        }

        List<String> notes = new ArrayList<>();

        // ── 1. Base và khoản giảm của từng dòng ──────────────────────────────────────────
        DongDaTinh d = tinhDong(req, program == null ? List.of() : List.of(program));
        BigDecimal base = d.base();
        BigDecimal lineDiscount = d.lineDiscount();
        BigDecimal eligibleBase = d.eligibleBase();
        List<BigDecimal> lineBases = d.lineBases();
        List<BigDecimal> lineDiscounts = d.lineDiscounts();

        // ── 2. Khoản giảm cấp hợp đồng ───────────────────────────────────────────────────
        kiemNguon(req);
        BigDecimal sourceDiscount = switch (req.source()) {
            case NONE -> BigDecimal.ZERO.setScale(TIEN_SCALE);
            case MANUAL -> {
                if (!req.mayDiscountManually()) {
                    throw new ProblemException(403,
                            "Nhập trực tiếp số tiền giảm cần quyền CONTRACT_DISCOUNT_MANUAL.");
                }
                yield vnd(req.manualAmount());
            }
            case PROGRAM -> giamChuongTrinh(program, eligibleBase, notes);
        };

        // ── 3. Trần 30% trên TỔNG khoản giảm ─────────────────────────────────────────────
        BigDecimal discount = vnd(lineDiscount.add(sourceDiscount));
        BigDecimal cap = vnd(base.multiply(CAP_RATE));
        kiemTran(base, discount, discount, cap, null, CAP_RATE);

        List<KhoanKm> km = req.source() == DiscountSource.PROGRAM && program != null
                ? List.of(new KhoanKm(program, sourceDiscount, eligibleBase)) : List.of();
        return ketQua(req, km, lines, base, eligibleBase, lineDiscount, sourceDiscount,
                discount, cap, lineBases, lineDiscounts, notes,
                req.source() == DiscountSource.MANUAL ? req.manualReason() : null, req.source(), "");
    }

    /**
     * Tính giá có CỘNG DỒN khoản giảm — đợt C (PAY-02, ORD-01, PAY-10/PAY-11, QĐ2 họp 15/10).
     *
     * <h3>Khác {@link #tinh} ở đâu</h3>
     * <ul>
     *   <li>Chương trình khuyến mại VÀ số tiền giảm tay đi cùng nhau được (D09 hết hiệu lực). Thứ
     *       tự áp: khuyến mại → voucher → giảm tay. Giảm tay là số tiền tuyệt đối nên thứ tự không
     *       đổi con số; nó quyết định cách đọc: "trần còn lại cho giảm tay" là sau KM và voucher.</li>
     *   <li>Trần 30% tính trên {@code giảm dòng + KM + voucher + giảm tay}. Voucher KHÔNG trừ vào
     *       giá hợp đồng (giả định G11) nhưng phần đã tiêu cho đơn chiếm trần — nếu không thì KM 20%
     *       + voucher 10% + giảm tay 10% lọt được 40%. Vượt trần: 409 {@code DISCOUNT_CAP_EXCEEDED}.</li>
     *   <li>Thiếu lý do giảm tay: 400 {@code REASON_REQUIRED} (ORD-01).</li>
     * </ul>
     *
     * <h3>Tương thích</h3>
     * {@code source = NONE} vẫn không được kèm dữ liệu giảm; {@code PROGRAM} bắt buộc có
     * chương trình, {@code MANUAL} bắt buộc có số tiền. Không có voucher và chỉ một nguồn thì kết quả
     * — kể cả vân tay — trùng hệt {@link #tinh}: preview cũ còn trong tay người dùng vẫn khớp.
     *
     * @param voucherDaTieu tổng giảm của các lượt voucher CHƯA ĐẢO đã tiêu cho đơn; null = 0
     */
    public static KetQuaCongDon tinhCongDon(Request req, Program program, BigDecimal voucherDaTieu) {
        return tinhCongDon(req, program == null ? List.of() : List.of(program), voucherDaTieu);
    }

    /**
     * Bản cộng dồn với NHIỀU chương trình khuyến mãi (31/10/2026).
     *
     * <h3>Áp nối tiếp</h3>
     * Các chương trình phần trăm áp trước (theo thứ tự chọn), mỗi chương trình tính trên phần CÒN LẠI
     * của các dòng thuộc phạm vi nó sau những chương trình đã áp: 10% rồi 5% trên 10.000.000 là
     * 1.000.000 + 450.000, không phải 1.500.000. Sau đó tới chương trình số tiền cố định, mỗi chương
     * trình không vượt phần còn lại trong phạm vi của nó. Chương trình chỉ tặng kèm giảm 0 đồng.
     *
     * <p>Trần 30% vẫn là trần của TỔNG (giảm dòng + mọi KM + voucher + giảm tay) — vượt là 409 như cũ.
     * Một chương trình thì con số, ghi chú và vân tay trùng hệt bản trước 31/10.
     *
     * @param programs chương trình đã đọc và qua kiểm điều kiện, CÙNG thứ tự với
     *                 {@code req.promotionIds()}
     */
    public static KetQuaCongDon tinhCongDon(Request req, List<Program> programs, BigDecimal voucherDaTieu) {
        return tinhCongDon(req, programs, voucherDaTieu, CAP_RATE, CAP_RATE);
    }

    /**
     * Stacked pricing with the company's limits. The total discount may go up to {@code ceilingRate}
     * of the list price, but only a manual discount can take it past {@code selfApplyRate}: that
     * excess goes through approval ({@code DuyetGiamTayService}), which hangs off the manual row.
     * Without a manual discount the total stays within {@code selfApplyRate} (409 as before).
     */
    public static KetQuaCongDon tinhCongDon(Request req, List<Program> programs, BigDecimal voucherDaTieu,
                                            BigDecimal selfApplyRate, BigDecimal ceilingRate) {
        Objects.requireNonNull(req, "request");
        List<Program> dsKm = programs == null ? List.of()
                : programs.stream().filter(Objects::nonNull).toList();
        List<Line> lines = req.lines();
        if (lines == null || lines.isEmpty()) {
            throw ProblemException.badRequest("Hợp đồng phải có ít nhất một dòng gói.");
        }

        List<String> notes = new ArrayList<>();
        DongDaTinh d = tinhDong(req, dsKm);

        DiscountSource s = req.source() == null ? DiscountSource.NONE : req.source();
        boolean coProgram = !req.promotionIds().isEmpty();
        boolean coManual = req.manualAmount() != null && req.manualAmount().signum() != 0;
        kiemNguonCongDon(s, coProgram, coManual, req);

        // KM → voucher → giảm tay (PAY-02).
        List<KhoanKm> khoanKm = List.of();
        if (coProgram) {
            if (dsKm.size() != req.promotionIds().size()) {
                throw ProblemException.badRequest("Chương trình khuyến mãi không áp dụng được.");
            }
            khoanKm = giamNoiTiep(dsKm, req.lines(), d.lineBases(), notes);
        }
        BigDecimal giamKm = vnd(khoanKm.stream().map(KhoanKm::giam)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal giamVoucher = voucherDaTieu == null || voucherDaTieu.signum() <= 0
                ? BigDecimal.ZERO.setScale(TIEN_SCALE) : vnd(voucherDaTieu);
        BigDecimal giamTay = coManual ? vnd(req.manualAmount()) : BigDecimal.ZERO.setScale(TIEN_SCALE);

        BigDecimal sourceDiscount = vnd(giamKm.add(giamTay));
        BigDecimal discount = vnd(d.lineDiscount().add(sourceDiscount));
        BigDecimal chiuTran = vnd(discount.add(giamVoucher));
        BigDecimal rate = coManual ? ceilingRate : selfApplyRate;
        BigDecimal cap = vnd(d.base().multiply(ceilingRate));
        kiemTran(d.base(), discount, chiuTran, vnd(d.base().multiply(rate)), giamVoucher, rate);

        DiscountSource nguon = coProgram ? DiscountSource.PROGRAM
                : coManual ? DiscountSource.MANUAL : DiscountSource.NONE;
        String themVanTay = giamVoucher.signum() > 0 ? ";v=" + giamVoucher.toPlainString() : "";
        Breakdown tong = ketQua(req, khoanKm, lines, d.base(), d.eligibleBase(), d.lineDiscount(),
                sourceDiscount, discount, cap, d.lineBases(), d.lineDiscounts(), notes,
                coManual ? req.manualReason() : null, nguon, themVanTay);
        return new KetQuaCongDon(tong, giamKm, giamVoucher, giamTay, chiuTran);
    }

    /** Kết quả bước 1 (base và giảm từng dòng) — chung cho {@link #tinh} và {@link #tinhCongDon}. */
    private record DongDaTinh(BigDecimal base, BigDecimal lineDiscount, BigDecimal eligibleBase,
                              List<BigDecimal> lineBases, List<BigDecimal> lineDiscounts) {
    }

    private static DongDaTinh tinhDong(Request req, List<Program> programs) {
        List<Line> lines = req.lines();
        ProblemException.Errors errors = new ProblemException.Errors();

        BigDecimal base = BigDecimal.ZERO;
        BigDecimal lineDiscount = BigDecimal.ZERO;
        BigDecimal eligibleBase = BigDecimal.ZERO;

        List<BigDecimal> lineBases = new ArrayList<>();
        List<BigDecimal> lineDiscounts = new ArrayList<>();

        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            String o = "dong[" + i + "]";

            if (l.quantity() <= 0) {
                errors.add(o, "Số lượng phải từ 1.");
                lineBases.add(BigDecimal.ZERO);
                lineDiscounts.add(BigDecimal.ZERO);
                continue;
            }
            BigDecimal list = nonNegative(l.listPriceGross(), o, "Giá niêm yết không hợp lệ.", errors);
            BigDecimal unit = nonNegative(l.unitPriceGross(), o, "Đơn giá không hợp lệ.", errors);
            if (list == null || unit == null) {
                lineBases.add(BigDecimal.ZERO);
                lineDiscounts.add(BigDecimal.ZERO);
                continue;
            }

            /* Bán TRÊN giá niêm yết: đây không phải khoản giảm âm. Một discount_amount âm làm
               hỏng mọi báo cáo doanh thu và lọt qua mọi kiểm "≤ trần". Base lấy theo đơn giá
               thực để hợp đồng vẫn đúng tiền, phần giảm là 0. */
            BigDecimal moc = unit.compareTo(list) > 0 ? unit : list;

            BigDecimal qty = BigDecimal.valueOf(l.quantity());
            BigDecimal lineBase = vnd(moc.multiply(qty));
            BigDecimal giamDong = vnd(moc.subtract(unit).multiply(qty));

            if (l.floorPriceGross() != null
                    && unit.compareTo(l.floorPriceGross()) < 0
                    && !req.mayApproveBelowFloor()) {
                errors.add(o, "Đơn giá dưới giá sàn " + l.floorPriceGross().toPlainString()
                        + "; cần quyền duyệt bán dưới giá sàn.");
            }

            base = base.add(lineBase);
            lineDiscount = lineDiscount.add(giamDong);
            lineBases.add(lineBase);
            lineDiscounts.add(giamDong);

            /* Nhiều chương trình: base thuộc phạm vi của ÍT NHẤT một chương trình (mỗi dòng đếm một lần). */
            final Long sp = l.productId();
            if (programs.stream().anyMatch(p -> trongPhamVi(p, sp))) {
                eligibleBase = eligibleBase.add(lineBase);
            }
        }
        errors.throwIfAny("Dòng hợp đồng chưa hợp lệ.");

        return new DongDaTinh(vnd(base), vnd(lineDiscount), vnd(eligibleBase), lineBases, lineDiscounts);
    }

    /**
     * Áp các chương trình NỐI TIẾP (31/10): phần trăm trước, theo thứ tự chọn; rồi số tiền cố định;
     * chương trình chỉ tặng kèm giảm 0. Mỗi chương trình tính trên phần còn lại của các dòng trong
     * phạm vi nó; số nó giảm được trừ khỏi phần còn lại của từng dòng theo tỷ trọng (phanBo), để
     * chương trình sau thấy đúng phần đã bị trừ trên chính các dòng của nó.
     *
     * <p>Một chương trình: phần còn lại ban đầu là base niêm yết nên kết quả trùng
     * {@link #giamChuongTrinh} — gọi thẳng hàm đó để ghi chú cũng trùng.
     *
     * @return các khoản theo THỨ TỰ ÁP
     */
    private static List<KhoanKm> giamNoiTiep(List<Program> programs, List<Line> lines,
                                             List<BigDecimal> lineBases, List<String> notes) {
        List<Program> thuTu = new ArrayList<>();
        programs.stream().filter(p -> "percent".equals(p.kind())).forEach(thuTu::add);
        programs.stream().filter(p -> !"percent".equals(p.kind())).forEach(thuTu::add);

        List<BigDecimal> conLai = new ArrayList<>(lineBases);
        List<KhoanKm> out = new ArrayList<>(thuTu.size());
        for (Program p : thuTu) {
            List<BigDecimal> trongSo = new ArrayList<>(lines.size());
            BigDecimal phamVi = BigDecimal.ZERO;
            for (int i = 0; i < lines.size(); i++) {
                BigDecimal w = trongPhamVi(p, lines.get(i).productId()) ? conLai.get(i) : BigDecimal.ZERO;
                trongSo.add(w);
                phamVi = phamVi.add(w);
            }
            phamVi = vnd(phamVi);
            BigDecimal giam = giamChuongTrinh(p, phamVi, notes);
            List<BigDecimal> tru = phanBo(giam, trongSo);
            for (int i = 0; i < conLai.size(); i++) {
                conLai.set(i, conLai.get(i).subtract(tru.get(i)));
            }
            out.add(new KhoanKm(p, giam, phamVi));
        }
        return List.copyOf(out);
    }

    /** Số giảm của chương trình trên phần base thuộc phạm vi của nó. */
    private static BigDecimal giamChuongTrinh(Program program, BigDecimal eligibleBase, List<String> notes) {
        if (program == null) {
            throw ProblemException.badRequest("Chương trình khuyến mãi không áp dụng được.");
        }
        if (eligibleBase.signum() == 0) {
            notes.add("Không dòng gói nào thuộc phạm vi chương trình " + program.code() + ".");
            return BigDecimal.ZERO.setScale(TIEN_SCALE);
        }
        return switch (program.kind()) {
            /* V48: chương trình chỉ tặng kèm không giảm tiền. Quà (tháng / buổi / vật phẩm) được chụp
               xuống dòng đơn ở OrderService, không đi qua bảng giá. */
            case "gift" -> BigDecimal.ZERO.setScale(TIEN_SCALE);
            /* Phần trăm tính trên phần base THUỘC PHẠM VI chương trình, nhưng trần vẫn
               là trần của TOÀN hợp đồng — hai con số khác nhau, kiểm cả hai.

               `value` là 0..100, không phải 0..1 — xem ck_promotions_value ở V6 và
               D-SPEC-03. Chia 100 ở đây, một lần, thay vì để mỗi chỗ gọi tự nhớ. */
            case "percent" -> vnd(eligibleBase.multiply(program.value())
                    .divide(new BigDecimal("100"), 10, RoundingMode.HALF_UP));
            case "amount" -> {
                BigDecimal v = vnd(program.value());
                /* Chương trình số tiền cố định không được vượt chính phần base mà nó
                   áp lên, nếu không hợp đồng âm tiền trước cả khi chạm trần. */
                if (v.compareTo(eligibleBase) > 0) {
                    notes.add("Chương trình " + program.code() + " giảm "
                            + v.toPlainString() + " nhưng phạm vi chỉ có "
                            + eligibleBase.toPlainString() + "; lấy theo phạm vi.");
                    yield eligibleBase;
                }
                yield v;
            }
            default -> throw ProblemException.badRequest(
                    "Kiểu giảm giá không hợp lệ: " + program.kind());
        };
    }

    /**
     * Trần 30% trên tổng khoản giảm. {@code chiuTran} = {@code discount} (+ voucher đã tiêu ở bản
     * cộng dồn). {@code voucher} khác null nghĩa là gọi từ {@link #tinhCongDon}: lỗi vượt trần mang mã
     * {@code DISCOUNT_CAP_EXCEEDED} (PAY-02); bản cũ giữ nguyên lỗi không mã.
     */
    private static void kiemTran(BigDecimal base, BigDecimal discount, BigDecimal chiuTran, BigDecimal cap,
                                 BigDecimal voucher, BigDecimal capRate) {
        if (discount.signum() < 0) {
            throw ProblemException.badRequest("Số tiền giảm không được âm.");
        }
        if (base.signum() == 0) {
            /* Base 0 thì không có gì để chia và không có gì để giảm. KHÔNG tính effectiveRate
               (chia cho 0), KHÔNG mặc nhiên cho qua. Gói miễn phí đi đường cấp gói có duyệt,
               không đi đường giảm giá. */
            if (discount.signum() > 0) {
                throw ProblemException.badRequest(
                        "Giá trị hợp đồng bằng 0 nên không áp được khoản giảm nào. "
                                + "Gói miễn phí phải đi qua nguồn cấp gói đã duyệt.");
            }
        } else if (chiuTran.compareTo(cap) > 0) {
            String msg = "Tổng giảm " + chiuTran.toPlainString() + " vượt trần "
                    + capRate.movePointRight(2).stripTrailingZeros().toPlainString() + "% của giá trị hợp đồng "
                    + "trước giảm (" + base.toPlainString() + "), tối đa " + cap.toPlainString()
                    + (voucher != null && voucher.signum() > 0
                    ? " (đã tính voucher " + voucher.toPlainString() + " đã tiêu cho đơn)." : ".");
            if (voucher == null) {
                throw new ProblemException(409, msg);
            }
            throw new ProblemException(409, msg, null, "DISCOUNT_CAP_EXCEEDED");
        }
        if (discount.compareTo(base) > 0) {
            throw ProblemException.badRequest("Số tiền giảm vượt giá trị hợp đồng.");
        }
    }

    /** Bước 4: phân bổ khoản giảm cấp hợp đồng xuống dòng, tách thuế, dựng kết quả + vân tay. */
    private static Breakdown ketQua(Request req, List<KhoanKm> khoanKm, List<Line> lines,
                                    BigDecimal base, BigDecimal eligibleBase, BigDecimal lineDiscount,
                                    BigDecimal sourceDiscount, BigDecimal discount, BigDecimal cap,
                                    List<BigDecimal> lineBases, List<BigDecimal> lineDiscounts,
                                    List<String> notes, String manualReason, DiscountSource nguon,
                                    String themVanTay) {
        BigDecimal effectiveRate = base.signum() == 0
                ? BigDecimal.ZERO.setScale(6)
                : discount.divide(base, 6, RoundingMode.HALF_UP);

        // ── 4. Phân bổ khoản giảm cấp hợp đồng xuống dòng ────────────────────────────────
        //
        // Chỉ sourceDiscount cần phân bổ; lineDiscount đã thuộc về dòng sinh ra nó.
        List<BigDecimal> allocated = phanBo(sourceDiscount, lineBases);

        List<LineBreakdown> out = new ArrayList<>(lines.size());
        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            BigDecimal lineBase = lineBases.get(i);
            BigDecimal giamDong = lineDiscounts.get(i);
            BigDecimal phanBo = allocated.get(i);

            /* QĐ1 / PAY-02: mọi số ở trên là tiền CHƯA VAT. Tiền dòng sau giảm là net; thuế
               CỘNG lên net theo thuế suất của dòng (AC-020: 10.000.000 → trả 10.800.000). */
            BigDecimal chuaThue = vnd(lineBase.subtract(giamDong).subtract(phanBo));
            if (chuaThue.signum() < 0) {
                /* Không thể xảy ra khi discount ≤ base, nhưng nếu quy tắc phân bổ đổi về sau
                   thì đây là chỗ nó dừng lại, không phải một CHECK của DB lúc 2 giờ sáng. */
                throw ProblemException.badRequest(
                        "Phân bổ khoản giảm làm dòng " + (i + 1) + " âm tiền.");
            }
            BigDecimal rate = l.taxRate() == null ? BigDecimal.ZERO : l.taxRate();
            ThueVat.Dong tien = ThueVat.tuChuaThue(chuaThue, rate);
            BigDecimal gross = tien.gross();
            BigDecimal tax = tien.tax();
            BigDecimal net = tien.net();

            out.add(new LineBreakdown(
                    i + 1, l.productVersionId(), l.quantity(),
                    l.listPriceGross(), l.unitPriceGross(),
                    lineBase, giamDong, phanBo,
                    gross, rate, tax, net));

            totalGross = totalGross.add(gross);
            totalTax = totalTax.add(tax);
        }

        totalGross = totalGross.setScale(TIEN_SCALE, RoundingMode.UNNECESSARY);
        totalTax = totalTax.setScale(TIEN_SCALE, RoundingMode.UNNECESSARY);
        BigDecimal totalNet = totalGross.subtract(totalTax);

        Program program = khoanKm.isEmpty() ? null : khoanKm.get(0).program();
        Breakdown bd = new Breakdown(
                base, eligibleBase, nguon,
                program == null ? null : program.id(),
                program == null ? null : program.code(),
                program == null ? null : program.name(),
                program == null ? null : program.kind(),
                program == null ? null : program.value(),
                manualReason,
                lineDiscount, sourceDiscount, discount, cap, effectiveRate,
                totalGross, totalTax, totalNet,
                List.copyOf(out), "", List.copyOf(notes), khoanKm);

        return new Breakdown(
                bd.baseAmount(), bd.eligibleBase(), bd.source(), bd.promotionId(),
                bd.promotionCode(), bd.promotionName(), bd.promotionKind(), bd.promotionValue(),
                bd.manualReason(), bd.lineDiscount(), bd.sourceDiscount(), bd.discountAmount(),
                bd.capAmount(), bd.effectiveRate(), bd.totalGross(), bd.totalTax(), bd.totalNet(),
                bd.lines(), themVanTay.isEmpty() ? fingerprint(req, bd) : bam(fingerprintInput(req, bd) + themVanTay),
                bd.notes(), bd.khuyenMai());
    }

    /**
     * Kiểm dữ liệu nguồn giảm của bản cộng dồn. Giữ đúng các lỗi cũ cho trường hợp một nguồn;
     * thêm: thiếu lý do giảm tay → 400 {@code REASON_REQUIRED}; giảm tay cần {@code DISCOUNT_MANUAL}.
     */
    private static void kiemNguonCongDon(DiscountSource s, boolean coProgram, boolean coManual, Request req) {
        switch (s) {
            case NONE -> {
                if (coProgram || coManual) {
                    throw ProblemException.badRequest(
                            "Không chọn nguồn giảm thì không được gửi kèm chương trình hoặc số tiền giảm.");
                }
            }
            case PROGRAM -> {
                if (!coProgram) {
                    throw ProblemException.field(422, "Thiếu chương trình khuyến mãi.",
                            "promotionId", "Chọn chương trình.");
                }
            }
            case MANUAL -> {
                if (req.manualAmount() == null || req.manualAmount().signum() <= 0) {
                    throw ProblemException.field(422, "Số tiền giảm không hợp lệ.",
                            "manualAmount", "Nhập số tiền giảm lớn hơn 0.");
                }
            }
        }
        if (coManual) {
            if (req.manualAmount().signum() < 0) {
                throw ProblemException.field(422, "Số tiền giảm không hợp lệ.",
                        "manualAmount", "Nhập số tiền giảm lớn hơn 0.");
            }
            if (req.manualReason() == null || req.manualReason().isBlank()) {
                throw new ProblemException(400, "Thiếu lý do giảm giá.",
                        java.util.Map.of("manualReason", List.of("Nhập lý do giảm giá.")), "REASON_REQUIRED");
            }
            if (!req.mayDiscountManually()) {
                throw new ProblemException(403,
                        "Nhập trực tiếp số tiền giảm cần quyền DISCOUNT_MANUAL (mã cũ CONTRACT_DISCOUNT_MANUAL).");
            }
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Trợ giúp
    // ════════════════════════════════════════════════════════════════════

    /** D09 — đúng một nguồn giảm, và nguồn đó phải đủ dữ liệu của chính nó. */
    private static void kiemNguon(Request req) {
        DiscountSource s = req.source() == null ? DiscountSource.NONE : req.source();
        boolean coProgram = req.promotionId() != null;
        boolean coManual = req.manualAmount() != null && req.manualAmount().signum() != 0;

        switch (s) {
            case NONE -> {
                if (coProgram || coManual) {
                    throw ProblemException.badRequest(
                            "Không chọn nguồn giảm thì không được gửi kèm chương trình hoặc số tiền giảm.");
                }
            }
            case PROGRAM -> {
                if (!coProgram) {
                    throw ProblemException.field(422, "Thiếu chương trình khuyến mãi.",
                            "promotionId", "Chọn chương trình.");
                }
                if (coManual) {
                    throw ProblemException.badRequest(
                            "Phase 1 chỉ cho một nguồn giảm mỗi hợp đồng (D09): "
                                    + "chọn chương trình HOẶC nhập số tiền, không cộng dồn.");
                }
            }
            case MANUAL -> {
                if (coProgram) {
                    throw ProblemException.badRequest(
                            "Phase 1 chỉ cho một nguồn giảm mỗi hợp đồng (D09): "
                                    + "chọn chương trình HOẶC nhập số tiền, không cộng dồn.");
                }
                if (req.manualAmount() == null || req.manualAmount().signum() <= 0) {
                    throw ProblemException.field(422, "Số tiền giảm không hợp lệ.",
                            "manualAmount", "Nhập số tiền giảm lớn hơn 0.");
                }
                if (req.manualReason() == null || req.manualReason().isBlank()) {
                    throw ProblemException.field(422, "Thiếu lý do giảm giá.",
                            "manualReason", "Nhập lý do giảm giá.");
                }
            }
        }
    }

    /** Phạm vi sản phẩm rỗng = áp cho mọi sản phẩm. */
    private static boolean trongPhamVi(Program p, Long productId) {
        List<Long> ids = p.productIds();
        return ids == null || ids.isEmpty() || (productId != null && ids.contains(productId));
    }

    /**
     * Chia {@code tong} theo tỷ trọng {@code weights}; phần dư do làm tròn dồn vào dòng cuối
     * cùng có trọng số dương.
     *
     * <p>Dồn vào dòng cuối CÓ TRỌNG SỐ chứ không phải dòng cuối danh sách: một dòng base 0
     * không được nhận khoản giảm, nếu không nó thành âm tiền.
     */
    static List<BigDecimal> phanBo(BigDecimal tong, List<BigDecimal> weights) {
        List<BigDecimal> out = new ArrayList<>(weights.size());
        BigDecimal tongWeight = weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (tong.signum() == 0 || tongWeight.signum() == 0) {
            for (int i = 0; i < weights.size(); i++) {
                out.add(BigDecimal.ZERO.setScale(TIEN_SCALE));
            }
            return out;
        }
        BigDecimal daChia = BigDecimal.ZERO;
        int cuoiCoWeight = -1;
        for (int i = 0; i < weights.size(); i++) {
            if (weights.get(i).signum() > 0) cuoiCoWeight = i;
        }
        for (int i = 0; i < weights.size(); i++) {
            BigDecimal w = weights.get(i);
            if (w.signum() <= 0 || i == cuoiCoWeight) {
                out.add(BigDecimal.ZERO.setScale(TIEN_SCALE));
                continue;
            }
            BigDecimal phan = vnd(tong.multiply(w).divide(tongWeight, 10, RoundingMode.HALF_UP));
            out.add(phan);
            daChia = daChia.add(phan);
        }
        // Dòng cuối nhận phần còn lại: tổng phân bổ khớp chính xác, không xấp xỉ.
        out.set(cuoiCoWeight, vnd(tong.subtract(daChia)));
        return out;
    }

    private static BigDecimal nonNegative(BigDecimal v, String field, String msg,
                                          ProblemException.Errors errors) {
        if (v == null || v.signum() < 0) {
            errors.add(field, msg);
            return null;
        }
        return v;
    }

    /**
     * Dấu vân tay của bộ input đã sinh ra kết quả này.
     *
     * <p>Lệnh xác nhận gửi lại giá trị nhận được từ preview. Khác nghĩa là có gì đó đã đổi giữa
     * hai lần — bỏ một dòng, sửa số lượng, sửa chương trình — và số tiền cũ không còn hiệu lực.
     * BE tính lại và trả 409 chứ không dùng lại kết quả cũ.
     *
     * <p>Băm cả input LẪN các con số kết quả: nếu chương trình bị sửa giữa preview và confirm,
     * input giống hệt nhưng discount khác, và chỉ băm input sẽ không phát hiện ra.
     */
    static String fingerprint(Request req, Breakdown bd) {
        return bam(fingerprintInput(req, bd));
    }

    private static String fingerprintInput(Request req, Breakdown bd) {
        StringBuilder sb = new StringBuilder();
        sb.append("b=").append(req.branchId())
                .append(";t=").append(req.contractType())
                .append(";s=").append(req.source())
                /* Một chương trình: giữ đúng chuỗi cũ (preview cũ vẫn khớp). Nhiều: mọi id theo thứ tự. */
                .append(";p=").append(req.promotionIds().size() > 1
                        ? req.promotionIds().stream().map(String::valueOf)
                                .collect(java.util.stream.Collectors.joining(","))
                        : String.valueOf(req.promotionId()))
                .append(";m=").append(req.manualAmount() == null ? "" : vnd(req.manualAmount()).toPlainString());
        for (Line l : req.lines()) {
            sb.append(";l=").append(l.productVersionId())
                    .append('x').append(l.quantity())
                    .append('@').append(l.unitPriceGross() == null ? "" : l.unitPriceGross().toPlainString())
                    .append('/').append(l.listPriceGross() == null ? "" : l.listPriceGross().toPlainString());
        }
        sb.append(";base=").append(bd.baseAmount().toPlainString())
                .append(";disc=").append(bd.discountAmount().toPlainString())
                .append(";gross=").append(bd.totalGross().toPlainString());
        return sb.toString();
    }

    private static String bam(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }
}
