package vn.vfl.crm.service.sales.contract.pdf;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;

/**
 * In {@link NoiDungHopDong} ra PDF: Thymeleaf dựng HTML từ {@code templates/contract/hop-dong.html},
 * OpenHTMLtoPDF dàn trang.
 *
 * <p>Lớp này không chạm DB và không biết về quyền: cùng một dữ liệu vào cho cùng một bố cục ra.
 * Việc chọn in lúc nào, lưu ở đâu nằm ở {@link HopDongPdfService}.
 *
 * <h2>Không tải tài nguyên ngoài</h2>
 *
 * Mẫu chỉ được dùng ảnh {@code data:} (chữ ký nằm sẵn trong hợp đồng). Mọi URI khác bị chặn
 * trước khi phân giải: dữ liệu khách hàng đi qua mẫu này, và một {@code <img src="http://...">}
 * lọt vào — từ một trường nào đó chưa được thoát đúng — sẽ biến máy chủ thành công cụ gọi ra
 * ngoài (SSRF).
 */
@Component
public class HopDongPdfRenderer {

    private static final String TIEN_TO_CHU_KY = "data:image/png;base64,";
    /** Khớp giới hạn 2 MB ảnh của FE (chu-ky.ts), cộng phần phình của base64. */
    private static final int CHU_KY_TOI_DA = 3 * 1024 * 1024;

    private final TemplateEngine engine;
    private final PhongChuHopDong phongChu;
    /** Logo ngang The A (03/11, cắt từ mẫu giấy) — {@code templates/contract/logo-ngang.jpg}, nhúng sẵn dạng
        {@code data:} vì mẫu không được tải tài nguyên ngoài. null khi không có tệp. */
    private final String logo;
    /** Logo mờ làm nền trang 1, như mẫu giấy — {@code templates/contract/chu-chim.jpg}. */
    private final String chuChim;

    public HopDongPdfRenderer(PhongChuHopDong phongChu) {
        this.phongChu = phongChu;
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/contract/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(true);
        this.engine = new TemplateEngine();
        this.engine.setTemplateResolver(resolver);
        this.logo = docAnh("logo-ngang.jpg");
        this.chuChim = docAnh("chu-chim.jpg");
    }

    private static String docAnh(String tep) {
        try (var in = HopDongPdfRenderer.class.getClassLoader().getResourceAsStream("templates/contract/" + tep)) {
            if (in == null) return null;
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Khối chữ ký trên bản đã ký.
     *
     * @param hinhThuc  "Ký trên màn hình" / "Ký trên bản giấy"
     * @param luc       thời điểm ký, đã định dạng
     * @param anhChuKy  ảnh chữ ký bên B ({@code data:image/png;base64,...}); null khi ký giấy
     */
    public record ChuKy(String hinhThuc, String luc, String anhChuKy) {
    }

    /**
     * Tuỳ chọn cho một lần in.
     *
     * @param chuKy             null = bản phát hành (chưa ký)
     * @param maBamBanPhatHanh  SHA-256 bản phát hành, in ở chân trang bản đã ký
     * @param dauNuoc           chữ chìm, ví dụ "BẢN XEM TRƯỚC"; null = không có
     * @param ghiChuInBu        dòng cảnh báo "BẢN IN BÙ ..." ở đầu tệp và chân trang; null = bản in đúng lúc
     */
    public record TuyChon(ChuKy chuKy, String maBamBanPhatHanh, String dauNuoc, String ghiChuInBu) {
        public static TuyChon banPhatHanh() {
            return new TuyChon(null, null, null, null);
        }
    }

    public byte[] in(NoiDungHopDong hd, TuyChon tuyChon) {
        return inHtml(dungHtml(hd, tuyChon), "hợp đồng " + hd.soHopDong());
    }

    /**
     * In PHỤ LỤC hợp đồng từ {@code templates/contract/phu-luc.html}.
     *
     * @param chuKy    null = chưa ký; ảnh chữ ký chỉ nhận PNG base64 như hợp đồng
     * @param dauNuoc  chữ chìm (bản xem trước chưa ký); null = không có
     */
    public byte[] inPhuLuc(NoiDungPhuLuc pl, ChuKy chuKy, String dauNuoc) {
        Context ctx = new Context(Locale.forLanguageTag("vi-VN"));
        ctx.setVariable("pl", pl);
        ctx.setVariable("chuKy", chuKy == null ? null
                : new ChuKy(chuKy.hinhThuc(), chuKy.luc(), anhHopLe(chuKy.anhChuKy())));
        ctx.setVariable("dauNuoc", dauNuoc);
        ctx.setVariable("logo", logo);
        ctx.setVariable("chuChim", chuChim);
        return inHtml(engine.process("phu-luc", ctx), "phụ lục " + pl.soPhuLuc());
    }

    /** Dàn trang một HTML đã dựng: phông nhúng, chặn tài nguyên ngoài — dùng chung mọi mẫu. */
    private byte[] inHtml(String html, String tenChungTu) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        try {
            PdfRendererBuilder b = new PdfRendererBuilder();
            b.useFastMode();
            for (PhongChuHopDong.TepPhong tep : phongChu.tepPhong()) {
                byte[] bytes = tep.noiDung();
                b.useFont(() -> new ByteArrayInputStream(bytes), PhongChuHopDong.HO_PHONG,
                        dam(tep.kieu()) ? 700 : 400,
                        nghieng(tep.kieu()) ? FontStyle.ITALIC : FontStyle.NORMAL,
                        true);
            }
            b.useExternalResourceAccessControl(HopDongPdfRenderer::choPhep,
                    ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            b.useExternalResourceAccessControl(HopDongPdfRenderer::choPhep,
                    ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            b.withProducer("The A CRM");
            b.withHtmlContent(html, null);
            b.toStream(out);
            b.run();
        } catch (IOException e) {
            throw new IllegalStateException("Không in được PDF " + tenChungTu, e);
        }
        return out.toByteArray();
    }

    /** HTML trung gian — tách ra để kiểm thử nội dung mẫu mà không phải đọc ngược PDF. */
    String dungHtml(NoiDungHopDong hd, TuyChon tuyChon) {
        TuyChon tc = tuyChon == null ? TuyChon.banPhatHanh() : tuyChon;
        Context ctx = new Context(Locale.forLanguageTag("vi-VN"));
        ctx.setVariable("hd", hd);
        ctx.setVariable("chuKy", tc.chuKy() == null ? null
                : new ChuKy(tc.chuKy().hinhThuc(), tc.chuKy().luc(), anhHopLe(tc.chuKy().anhChuKy())));
        ctx.setVariable("maBamBanPhatHanh", tc.maBamBanPhatHanh());
        ctx.setVariable("dauNuoc", tc.dauNuoc());
        ctx.setVariable("ghiChuInBu", tc.ghiChuInBu());
        ctx.setVariable("logo", logo);
        ctx.setVariable("chuChim", chuChim);
        return engine.process("hop-dong", ctx);
    }

    /**
     * Ảnh chữ ký chỉ được nhúng khi đúng là PNG base64 và giải mã được.
     *
     * <p>{@code signature_ref} là chuỗi FE gửi lên; không kiểm ở đây thì một chuỗi
     * {@code http://...} sẽ đi thẳng vào {@code src} của thẻ ảnh.
     */
    static String anhHopLe(String anh) {
        if (anh == null || !anh.startsWith(TIEN_TO_CHU_KY) || anh.length() > CHU_KY_TOI_DA) {
            return null;
        }
        try {
            byte[] png = Base64.getDecoder().decode(anh.substring(TIEN_TO_CHU_KY.length()));
            // Chữ ký PNG thật bắt đầu bằng 8 byte chữ ký tệp PNG.
            boolean laPng = png.length > 8 && (png[0] & 0xFF) == 0x89 && png[1] == 'P'
                    && png[2] == 'N' && png[3] == 'G';
            return laPng ? anh : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean choPhep(String uri, Object loai) {
        return uri != null && uri.startsWith("data:");
    }

    private static boolean dam(PhongChuHopDong.Kieu k) {
        return k == PhongChuHopDong.Kieu.DAM || k == PhongChuHopDong.Kieu.DAM_NGHIENG;
    }

    private static boolean nghieng(PhongChuHopDong.Kieu k) {
        return k == PhongChuHopDong.Kieu.NGHIENG || k == PhongChuHopDong.Kieu.DAM_NGHIENG;
    }
}
