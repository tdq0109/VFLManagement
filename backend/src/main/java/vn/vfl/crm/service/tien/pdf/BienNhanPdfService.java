package vn.vfl.crm.service.tien.pdf;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Service;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.service.sales.contract.pdf.PhongChuHopDong;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * In biên nhận thu tiền ra PDF khổ A5 (PAY-08).
 *
 * <p>Dựng XHTML ngay trong lớp (không qua mẫu Thymeleaf: thư mục {@code templates/**} thuộc nhóm hợp
 * đồng) rồi dàn trang bằng openhtmltopdf, phông nhúng lấy từ {@link PhongChuHopDong} (chỉ đọc) — phông
 * chuẩn PDF không có dấu tiếng Việt. Mọi chuỗi đều được thoát ký tự trước khi chèn: tên khách là dữ
 * liệu người dùng nhập.
 *
 * <p>In lại ghi "BẢN SAO" ở đầu trang và chân trang (PAY-08). Tiền trước thuế + VAT theo từng mức
 * thuế suất = tổng (QĐ1).
 */
@Service
public class BienNhanPdfService {

    private static final DateTimeFormatter GIO = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final PhongChuHopDong phongChu;
    /** 03/11 — logo ngang và logo mờ của The A, dùng chung tệp với mẫu hợp đồng ({@code templates/contract/}). */
    private final String logo;
    private final String chuChim;

    public BienNhanPdfService(PhongChuHopDong phongChu) {
        this.phongChu = phongChu;
        this.logo = anh("logo-ngang.jpg");
        this.chuChim = anh("chu-chim.jpg");
    }

    private static String anh(String tep) {
        try (var in = BienNhanPdfService.class.getClassLoader().getResourceAsStream("templates/contract/" + tep)) {
            if (in == null) return null;
            return "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException ex) {
            return null;
        }
    }

    public byte[] in(TienViews.BienNhan bn) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
        try {
            PdfRendererBuilder b = new PdfRendererBuilder();
            b.useFastMode();
            for (PhongChuHopDong.TepPhong tep : phongChu.tepPhong()) {
                byte[] bytes = tep.noiDung();
                boolean dam = tep.kieu() == PhongChuHopDong.Kieu.DAM || tep.kieu() == PhongChuHopDong.Kieu.DAM_NGHIENG;
                boolean nghieng = tep.kieu() == PhongChuHopDong.Kieu.NGHIENG
                        || tep.kieu() == PhongChuHopDong.Kieu.DAM_NGHIENG;
                b.useFont(() -> new ByteArrayInputStream(bytes), PhongChuHopDong.HO_PHONG, dam ? 700 : 400,
                        nghieng ? FontStyle.ITALIC : FontStyle.NORMAL, true);
            }
            /* Không tải tài nguyên ngoài nào: chỉ ảnh data: nhúng sẵn (logo của mẫu). */
            b.useExternalResourceAccessControl((uri, type) -> uri != null && uri.startsWith("data:"),
                    ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            b.useExternalResourceAccessControl((uri, type) -> uri != null && uri.startsWith("data:"),
                    ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            b.withProducer("The A CRM");
            b.withHtmlContent(html(bn), null);
            b.toStream(out);
            b.run();
        } catch (IOException e) {
            throw new IllegalStateException("Không in được PDF biên nhận " + bn.soBienNhan(), e);
        }
        return out.toByteArray();
    }

    /**
     * XHTML trung gian — tách riêng để kiểm nội dung không phải đọc ngược PDF.
     *
     * <p>03/11: bố cục theo mẫu biên nhận giấy của The A — logo ngang, logo mờ làm nền, các dòng Tên hội viên /
     * Loại thẻ / SĐT / Nhân viên / Theo HĐ số, ô tích hình thức thanh toán, bảng Phí hội viên / Huấn luyện viên
     * riêng / Phí khác / Tổng cộng. Giữ số biên nhận BN- của hệ thống.
     */
    String html(TienViews.BienNhan bn) {
        StringBuilder h = new StringBuilder(8192);
        h.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head>")
                .append("<meta charset=\"UTF-8\"/><title>").append(e("Biên nhận " + bn.soBienNhan())).append("</title>")
                .append("<style>@page{size:A5;margin:8mm 10mm} body{font-family:'").append(PhongChuHopDong.HO_PHONG)
                .append("';font-size:10pt;color:#000}")
                .append(".nen{background-repeat:no-repeat;background-position:14mm 40mm;background-size:100mm 99mm}")
                .append("table{width:100%;border-collapse:collapse} td{vertical-align:top}")
                .append(".dau td{vertical-align:middle} .dau img{width:46mm;height:16.9mm}")
                .append(".so-bn{text-align:right;font-size:11pt} .so-bn b{font-size:12.5pt}")
                .append("h1{font-size:19pt;text-align:center;margin:1.5mm 0 0}")
                .append(".en{text-align:center;font-size:12.5pt;margin:0}")
                .append(".ngay{text-align:center;font-size:10.5pt;margin:0.5mm 0 2mm}")
                .append(".dong td{padding:0.5mm 0;font-size:10pt} .dong td.n{width:47%} .dong td.n b{font-size:10pt}")
                .append(".ht td{padding:0.8mm 0;font-size:9.5pt;vertical-align:middle} .ht .nhan{width:27%}")
                .append(".o{display:inline-block;width:3.6mm;height:3.6mm;border:0.9pt solid #000;margin-right:1.4mm;vertical-align:-0.8mm}")
                .append(".o.x{background:#1aa8e0;border-color:#1aa8e0}")
                .append(".tien{margin-top:2mm} .tien td{border:0.8pt solid #000;padding:0.7mm 2mm;font-size:9.5pt}")
                .append(".tien td.so{text-align:right;width:52%;vertical-align:bottom} .tien tr.tong td{font-weight:700}")
                .append(".nho{font-size:8pt;color:#333} .giua{text-align:center}")
                .append(".sao{border:1.5pt solid #b00;color:#b00;font-weight:700;text-align:center;padding:1mm;margin:1.5mm 0;letter-spacing:2pt}")
                .append(".ky td{text-align:center;font-weight:700;padding-top:2.5mm;width:50%} .huy{color:#b00;font-weight:700}")
                .append("</style></head><body>");

        h.append("<div class=\"nen\"").append(chuChim == null ? "" : " style=\"background-image:url(" + chuChim + ")\"")
                .append(">");
        h.append("<table class=\"dau\"><tr><td>");
        if (logo != null) {
            h.append("<img src=\"").append(logo).append("\" alt=\"Logo\"/>");
        } else {
            h.append("<b style=\"font-size:16pt\">").append(e(bn.congTy().ten())).append("</b>");
        }
        h.append("</td><td class=\"so-bn\">BIÊN NHẬN<br/><b>").append(e(bn.soBienNhan())).append("</b></td></tr></table>");

        if (bn.banSao()) h.append("<div class=\"sao\">BẢN SAO</div>");
        h.append("<h1>BIÊN NHẬN</h1><p class=\"en\">OFFICIAL RECEIPT</p>");
        h.append("<p class=\"ngay\">Ngày / date: ").append(e(gio(bn.lucThu()))).append("</p>");
        if (bn.daHuy()) h.append("<p class=\"huy giua\">KHOẢN THU ĐÃ HUỶ</p>");

        h.append("<table class=\"dong\">");
        dongMau(h, "TÊN HỘI VIÊN", "Customer Name", bn.nguoiTraTen());
        dongMau(h, "LOẠI THẺ", "Membership Type", bn.noiDung().isEmpty() ? null : String.join("; ", bn.noiDung()));
        dongMau(h, "SỐ ĐIỆN THOẠI", "Phone No", bn.sdt());
        dongMau(h, "TÊN NHÂN VIÊN", "Staff’s name", bn.nhanVienTen() != null ? bn.nhanVienTen() : bn.nguoiThuTen());
        dongMau(h, "THEO HĐ SỐ", null, bn.maHopDong() != null ? bn.maHopDong() : bn.maDon());
        h.append("</table>");

        String pt = bn.phuongThuc();
        String loai = bn.loaiThanhToan();
        h.append("<table class=\"ht\" style=\"margin-top:2mm\"><tr><td class=\"nhan\" rowspan=\"2\"><b>Hình thức thanh toán</b>:")
                .append("<br/>Payment methods:</td>");
        o(h, "tien-mat".equals(pt), "Tiền mặt", "Cash");
        o(h, "chuyen-khoan".equals(pt), "Chuyển khoản", "Bank transfer");
        o(h, "the".equals(pt), "Visa/Master", "POS");
        h.append("</tr><tr>");
        o(h, "dat-coc".equals(loai), "Đặt cọc", "Deposit");
        o(h, "du".equals(loai), "Thanh toán đủ", "Pay in full");
        o(h, "phan-thieu".equals(loai), "TT phần thiếu", "Pay Balance");
        h.append("</tr></table>");
        if ("khac".equals(pt)) {
            h.append("<p class=\"nho\">Phương thức khác").append(bn.maGiaoDich() == null ? "" : " — mã GD " + e(bn.maGiaoDich()))
                    .append("</p>");
        } else if (bn.maGiaoDich() != null) {
            h.append("<p class=\"nho\">Mã giao dịch: ").append(e(bn.maGiaoDich())).append("</p>");
        }

        h.append("<table class=\"tien\">");
        tienMau(h, "Phí hội viên", "Membership Fee", bn.phiHoiVien());
        tienMau(h, "Huấn luyện viên riêng", "Personal trainer program", bn.phiPt());
        tienMau(h, "Phí khác", "Other", bn.phiKhac());
        h.append("<tr class=\"tong\"><td>Tổng cộng<br/>Total</td><td class=\"so\">").append(vnd(bn.soTien()))
                .append("</td></tr></table>");
        StringBuilder thue = new StringBuilder();
        for (TienViews.MucThue m : bn.thue()) {
            if (m.tienThue() == 0) continue;
            String phanTram = java.math.BigDecimal.valueOf(m.thueSuat()).multiply(java.math.BigDecimal.valueOf(100))
                    .setScale(0, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
            thue.append(thue.isEmpty() ? "" : "; ").append("VAT ").append(phanTram).append(": ").append(vnd(m.tienThue()));
        }
        h.append("<p class=\"nho\" style=\"margin:1mm 0 0\">Tổng cộng đã gồm thuế GTGT")
                .append(thue.isEmpty() ? "" : " (" + thue + ")").append(". Phiếu thu ").append(e(bn.soPhieuThu()))
                .append(".</p>");

        h.append("<p style=\"margin:2mm 0 0;font-size:8.5pt\">* Lưu ý: Các khoản thanh toán sẽ không được hoàn trả / Payment non - Refundable</p>");
        h.append("<table class=\"ky\"><tr><td>Nhân viên thu ngân</td><td>Chữ kí khách hàng</td></tr>")
                .append("<tr><td style=\"padding-top:11mm;font-weight:400\">").append(e(bn.nguoiThuTen()))
                .append("</td><td></td></tr></table>");

        h.append("<p class=\"nho giua\" style=\"margin-top:2mm\">Biên nhận nội bộ, không thay thế hoá đơn GTGT.");
        if (bn.banSao()) {
            h.append(" BẢN SAO — in lần ").append(bn.soLanIn()).append(", lúc ").append(e(gio(bn.lanInCuoiLuc())));
        }
        h.append("</p></div></body></html>");
        return h.toString();
    }

    private static void dongMau(StringBuilder h, String nhan, String en, String giaTri) {
        h.append("<tr><td class=\"n\"><b>").append(e(nhan)).append("</b>")
                .append(en == null ? "" : " (" + e(en) + ")").append(":</td><td>")
                .append(e(giaTri == null ? "" : giaTri)).append("</td></tr>");
    }

    private static void o(StringBuilder h, boolean chon, String vi, String en) {
        h.append("<td><span class=\"o").append(chon ? " x" : "").append("\"></span><b>").append(e(vi))
                .append("</b><br/><span style=\"margin-left:5mm\">").append(e(en)).append("</span></td>");
    }

    private static void tienMau(StringBuilder h, String vi, String en, long soTien) {
        h.append("<tr><td>").append(e(vi)).append("<br/>").append(e(en)).append("</td><td class=\"so\">")
                .append(soTien == 0 ? "—" : vnd(soTien)).append("</td></tr>");
    }

    /** "1.250.000 VND" như mẫu giấy. */
    private static String vnd(long v) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v) + " VND";
    }

    private static String gio(String iso) {
        if (iso == null) return "";
        try {
            return GIO.format(OffsetDateTime.parse(iso));
        } catch (RuntimeException ex) {
            return iso;
        }
    }

    /** Thoát ký tự XML. */
    static String e(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> {
                    if (c >= 0x20 || c == '\n' || c == '\t') b.append(c);
                }
            }
        }
        return b.toString();
    }
}
