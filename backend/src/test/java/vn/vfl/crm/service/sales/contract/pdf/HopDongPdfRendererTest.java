package vn.vfl.crm.service.sales.contract.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * In PDF từ mẫu thật, không chạm DB.
 *
 * <p>Đọc ngược văn bản bằng PDFBox để chắc dấu tiếng Việt thật sự nằm trong tệp: một phông thiếu
 * glyph vẫn cho ra một PDF hợp lệ, chỉ là chữ "Hợp đồng" biến mất.
 */
class HopDongPdfRendererTest {

    private static HopDongPdfRenderer renderer;

    @BeforeAll
    static void setUp() {
        PhongChuHopDong phong = new PhongChuHopDong("");
        boolean coPhong;
        try {
            phong.tepPhong();
            coPhong = true;
        } catch (IllegalStateException e) {
            coPhong = false;
        }
        // Máy không có phông có dấu thì bỏ qua, không đỏ — xem PhongChuHopDong về đường production.
        assumeTrue(coPhong, "Không có phông tiếng Việt trên máy này");
        renderer = new HopDongPdfRenderer(phong);
    }

    static NoiDungHopDong mau() {
        return new NoiDungHopDong(
                "HD-00042", "Đăng ký mới", "20/09/2026", "22/09/2026", "Tầng 1", true,
                new NoiDungHopDong.BenA("The A Fitness", "Công Ty Cổ Phần Fitness Việt Nam",
                        "0312345678", "123 Nguyễn Huệ, Quận 1", "1900 1234", "Trần Quốc Bảo", "Giám đốc",
                        "Chi nhánh Quận 1", "123 Nguyễn Huệ, Quận 1, TP.HCM", null),
                new NoiDungHopDong.BenB("Nguyễn Văn Ấn", "KH-001", "0901234567", "20/05/1995", "Nam",
                        "an@example.com", "456 Lê Lợi, Quận 3", "Nguyễn Thị Bình - 0909876543"),
                List.of(new NoiDungHopDong.Dong(1, "Gói Hội viên Premium 12 tháng", "12 tháng (tặng 1 tháng)",
                        "01/10/2026", "01/11/2027", List.of("Lê Thị Hoa (Vợ)"), 1,
                        "14.000.000 đ", "- 2.000.000 đ", "12.000.000 đ", "12.000.000 đ",
                        "Không bảo lưu quá 30 ngày <script>alert(1)</script>")),
                // QĐ1: niêm yết chưa VAT; 12.000.000 trước thuế + VAT 8% = 12.960.000.
                "14.000.000 đ", "- 2.000.000 đ", "12.960.000 đ", "8%", "960.000 đ",
                "12.960.000 đ", "0 đ", "Mười hai triệu chín trăm sáu mươi nghìn đồng", "Chương trình Hè sôi động (HE26)",
                new NoiDungHopDong.XacNhanNoiBo("Phạm Tư Vấn", "09:20 ngày 20/09/2026", null, null),
                null, "12.000.000 đ", false);
    }

    @Test
    void banPhatHanhCoDauTiengVietVaDuCacPhan() throws Exception {
        byte[] pdf = renderer.in(mau(), HopDongPdfRenderer.TuyChon.banPhatHanh());

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        String text = chu(pdf);
        assertThat(text)
                .contains("HỢP ĐỒNG DỊCH VỤ HỘI VIÊN")
                .contains("HD-00042")
                .contains("Nguyễn Văn Ấn")
                .contains("Công Ty Cổ Phần Fitness Việt Nam")
                .contains("Mười hai triệu chín trăm sáu mươi nghìn đồng")
                .contains("Thành tiền trước thuế")
                .contains("Thuế GTGT (8%)")
                .contains("960.000 đ")
                .contains("PHẦN II — ĐIỀU KHOẢN HỘI VIÊN CHÍNH")
                .contains("PHỤ LỤC 03")
                .contains("BẢN NHÁP NỘI BỘ")
                .contains("Nguyễn Thị Bình - 0909876543");
        // Không có khối chữ ký và không có chân trang bản đã ký.
        assertThat(text).doesNotContain("SHA-256");
    }

    @Test
    void banDaKyNhungAnhChuKyVaMaBamBanPhatHanh() throws Exception {
        String anh = "data:image/png;base64," + Base64.getEncoder().encodeToString(png());
        String maBam = "a".repeat(64);
        byte[] pdf = renderer.in(mau(), new HopDongPdfRenderer.TuyChon(
                new HopDongPdfRenderer.ChuKy("Bên B ký trên màn hình", "10:00 ngày 22/09/2026", anh),
                maBam, null, null));

        String text = chu(pdf);
        assertThat(text).contains("Bên B ký trên màn hình").contains(maBam);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            boolean coAnh = false;
            for (var page : doc.getPages()) {
                for (var name : page.getResources().getXObjectNames()) {
                    if (page.getResources().isImageXObject(name)) coAnh = true;
                }
            }
            assertThat(coAnh).as("ảnh chữ ký được nhúng").isTrue();
        }
    }

    @Test
    void chuoiNguoiDungDuocThoatKhongThanhThe() {
        String html = renderer.dungHtml(mau(), null);
        assertThat(html).doesNotContain("<script>").contains("&lt;script&gt;");
    }

    @Test
    void chuKyKhongPhaiPngDataUriThiBiBo() {
        assertThat(HopDongPdfRenderer.anhHopLe("http://169.254.169.254/latest/meta-data")).isNull();
        assertThat(HopDongPdfRenderer.anhHopLe("data:image/png;base64,@@@")).isNull();
        assertThat(HopDongPdfRenderer.anhHopLe("data:image/png;base64,"
                + Base64.getEncoder().encodeToString("khong phai png".getBytes()))).isNull();
    }

    @Test
    void banXemTruocCoChuChim() throws Exception {
        byte[] pdf = renderer.in(mau(), new HopDongPdfRenderer.TuyChon(null, null, "BẢN XEM TRƯỚC", null));
        assertThat(chu(pdf)).contains("BẢN XEM TRƯỚC");
    }

    /**
     * Mọi ký tự trong mẫu (trừ chú thích) phải có trong phông đóng gói. Thiếu glyph thì PDF vẫn
     * hợp lệ, chỉ là ký tự đó biến mất trên giấy — đúng kiểu lỗi không ai thấy tới khi khách đọc.
     */
    @Test
    void phongDongGoiCoDuKyTuCuaMau() throws Exception {
        String mau = "";
        for (String tep : List.of("templates/contract/hop-dong.html", "templates/contract/phu-luc.html")) {
            try (var in = new org.springframework.core.io.ClassPathResource(tep).getInputStream()) {
                mau += new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                        .replaceAll("(?s)<!--.*?-->", "");
            }
        }
        var res = new org.springframework.core.io.ClassPathResource("fonts/contract/Regular.ttf");
        assertThat(res.exists()).as("phông đóng gói").isTrue();
        try (var font = new org.apache.fontbox.ttf.TTFParser().parse(
                new org.apache.pdfbox.io.RandomAccessReadBuffer(res.getInputStream()))) {
            var cmap = font.getUnicodeCmapLookup();
            StringBuilder thieu = new StringBuilder();
            mau.codePoints().filter(cp -> cp > 0x7E).distinct()
                    .filter(cp -> cmap.getGlyphId(cp) == 0)
                    .forEach(cp -> thieu.append(String.format("U+%04X ", cp)));
            assertThat(thieu.toString()).as("ký tự không có trong phông").isEmpty();
        }
    }

    @Test
    void banInBuMangDongCanhBao() throws Exception {
        byte[] pdf = renderer.in(mau(), new HopDongPdfRenderer.TuyChon(null, null, null,
                "BẢN IN BÙ ngày 25/09/2026: nội dung dựng từ dữ liệu tại thời điểm in bù"));
        assertThat(chu(pdf)).contains("BẢN IN BÙ ngày 25/09/2026");
        assertThat(chu(renderer.in(mau(), HopDongPdfRenderer.TuyChon.banPhatHanh())))
                .doesNotContain("BẢN IN BÙ");
    }

    static NoiDungPhuLuc phuLuc(String loai) {
        boolean cn = "chuyen-nhuong".equals(loai);
        return new NoiDungPhuLuc("HD-00042/PL01", loai,
                cn ? "PHỤ LỤC CHUYỂN NHƯỢNG GÓI HỘI VIÊN" : "PHỤ LỤC GIA HẠN GÓI HỘI VIÊN",
                "26/09/2026", "HD-00042", "22/09/2026", mau().benA(), "Nguyễn Văn Ấn",
                new NoiDungPhuLuc.Goi("MEM-000042", "Gói Premium 12 tháng", "22/09/2026", "22/09/2027"),
                cn ? null : new NoiDungPhuLuc.GiaHan("22/09/2027", "22/12/2027"),
                cn ? new NoiDungPhuLuc.ChuyenNhuong(
                        new NoiDungPhuLuc.Ben("Nguyễn Văn Ấn", "KH-001", "0901234567", null, null),
                        new NoiDungPhuLuc.Ben("Trần Thị Nhận", null, "0907654321", "01/02/1990", null), "Vợ")
                        : null,
                "500.000 đ", "Năm trăm nghìn đồng", "Phí chuyển nhượng", "Khách chuyển công tác", "26/09/2026", true);
    }

    @Test
    void phuLucChuyenNhuongCoDuBenVaChuKy() throws Exception {
        String text = chu(renderer.inPhuLuc(phuLuc("chuyen-nhuong"),
                new HopDongPdfRenderer.ChuKy("Ký trên bản giấy", "10:00 ngày 26/09/2026", null), null));
        assertThat(text).contains("PHỤ LỤC CHUYỂN NHƯỢNG GÓI HỘI VIÊN").contains("HD-00042/PL01")
                .contains("Trần Thị Nhận").contains("BÊN CHUYỂN NHƯỢNG").contains("BÊN NHẬN CHUYỂN NHƯỢNG")
                .contains("Năm trăm nghìn đồng").contains("ĐÃ KÝ");
    }

    @Test
    void phuLucGiaHanXemTruocCoChuChim() throws Exception {
        String text = chu(renderer.inPhuLuc(phuLuc("gia-han"), null, "BẢN XEM TRƯỚC - CHƯA KÝ"));
        assertThat(text).contains("PHỤ LỤC GIA HẠN GÓI HỘI VIÊN").contains("22/12/2027")
                .contains("BẢN XEM TRƯỚC").doesNotContain("BÊN CHUYỂN NHƯỢNG");
    }

    private static String chu(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static byte[] png() throws Exception {
        BufferedImage img = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.drawLine(0, 10, 39, 10);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
