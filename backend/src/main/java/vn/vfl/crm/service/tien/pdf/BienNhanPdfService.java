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
import java.util.Map;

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

    private static final Map<String, String> PHUONG_THUC = Map.of(
            "tien-mat", "Tiền mặt", "chuyen-khoan", "Chuyển khoản", "the", "Thẻ", "khac", "Khác");
    private static final DateTimeFormatter GIO = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final PhongChuHopDong phongChu;

    public BienNhanPdfService(PhongChuHopDong phongChu) {
        this.phongChu = phongChu;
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
            /* Không tải tài nguyên ngoài nào: biên nhận chỉ có chữ. */
            b.useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            b.useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            b.withProducer("VFL CRM");
            b.withHtmlContent(html(bn), null);
            b.toStream(out);
            b.run();
        } catch (IOException e) {
            throw new IllegalStateException("Không in được PDF biên nhận " + bn.soBienNhan(), e);
        }
        return out.toByteArray();
    }

    /** XHTML trung gian — tách riêng để kiểm nội dung không phải đọc ngược PDF. */
    String html(TienViews.BienNhan bn) {
        StringBuilder h = new StringBuilder(4096);
        h.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head>")
                .append("<meta charset=\"UTF-8\"/><title>").append(e("Biên nhận " + bn.soBienNhan())).append("</title>")
                .append("<style>@page{size:A5;margin:10mm 11mm} body{font-family:'").append(PhongChuHopDong.HO_PHONG)
                .append("';font-size:10pt;color:#111} h1{font-size:14pt;text-align:center;margin:4mm 0 1mm}")
                .append(".giua{text-align:center} .nho{font-size:8.5pt;color:#444} .sao{border:1.5pt solid #b00;color:#b00;")
                .append("font-weight:700;text-align:center;padding:1.5mm;margin:2mm 0;letter-spacing:2pt}")
                .append("table{width:100%;border-collapse:collapse} td{padding:1.2mm 0;vertical-align:top}")
                .append("td.n{width:38%;color:#444} .so{text-align:right} .tong td{border-top:0.8pt solid #111;font-weight:700}")
                .append(".ky td{text-align:center;padding-top:4mm} .huy{color:#b00;font-weight:700}</style></head><body>");

        h.append("<div class=\"giua\"><b>").append(e(bn.congTy().ten())).append("</b>");
        if (bn.congTy().tenPhapLy() != null && !bn.congTy().tenPhapLy().equals(bn.congTy().ten())) {
            h.append("<br/><span class=\"nho\">").append(e(bn.congTy().tenPhapLy())).append("</span>");
        }
        if (bn.congTy().maSoThue() != null) {
            h.append("<br/><span class=\"nho\">MST: ").append(e(bn.congTy().maSoThue())).append("</span>");
        }
        h.append("<br/><span class=\"nho\">").append(e(bn.clb().ten()));
        if (bn.clb().diaChi() != null) h.append(" — ").append(e(bn.clb().diaChi()));
        h.append("</span></div>");

        if (bn.banSao()) h.append("<div class=\"sao\">BẢN SAO</div>");
        h.append("<h1>BIÊN NHẬN THU TIỀN</h1>");
        h.append("<div class=\"giua nho\">Số: <b>").append(e(bn.soBienNhan())).append("</b> · ")
                .append(e(gio(bn.lucThu()))).append("</div>");
        if (bn.daHuy()) h.append("<p class=\"huy giua\">KHOẢN THU ĐÃ HUỶ</p>");

        h.append("<table style=\"margin-top:4mm\">");
        dong(h, "Người nộp tiền", bn.nguoiTraTen());
        dong(h, "Hợp đồng / đơn", bn.maHopDong() != null ? bn.maHopDong() + " (" + bn.maDon() + ")" : bn.maDon());
        if (!bn.noiDung().isEmpty()) dong(h, "Nội dung", String.join("; ", bn.noiDung()));
        dong(h, "Phiếu thu", bn.soPhieuThu());
        dong(h, "Phương thức", PHUONG_THUC.getOrDefault(bn.phuongThuc(), bn.phuongThuc())
                + (bn.maGiaoDich() == null ? "" : " — mã GD " + bn.maGiaoDich()));
        dong(h, "Người thu", bn.nguoiThuTen());
        h.append("</table>");

        h.append("<table style=\"margin-top:3mm\">");
        for (TienViews.MucThue m : bn.thue()) {
            String phanTram = java.math.BigDecimal.valueOf(m.thueSuat()).multiply(java.math.BigDecimal.valueOf(100))
                    .setScale(0, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
            h.append("<tr><td>Tiền trước thuế").append(bn.thue().size() > 1 ? " (" + phanTram + ")" : "")
                    .append("</td><td class=\"so\">").append(tien(m.tienTruocThue())).append("</td></tr>");
            h.append("<tr><td>Thuế GTGT ").append(phanTram).append("</td><td class=\"so\">")
                    .append(tien(m.tienThue())).append("</td></tr>");
        }
        h.append("<tr class=\"tong\"><td>TỔNG ĐÃ THU</td><td class=\"so\">").append(tien(bn.soTien()))
                .append("</td></tr></table>");

        h.append("<table class=\"ky\"><tr><td>Người nộp tiền<br/><span class=\"nho\">(ký, ghi rõ họ tên)</span></td>")
                .append("<td>Người thu tiền<br/><span class=\"nho\">(ký, ghi rõ họ tên)</span><br/><br/><br/><br/>")
                .append(e(bn.nguoiThuTen())).append("</td></tr></table>");

        h.append("<p class=\"nho giua\" style=\"margin-top:6mm\">Biên nhận nội bộ, không thay thế hoá đơn GTGT.");
        if (bn.banSao()) {
            h.append(" BẢN SAO — in lần ").append(bn.soLanIn()).append(", lúc ").append(e(gio(bn.lanInCuoiLuc())));
        }
        h.append("</p></body></html>");
        return h.toString();
    }

    private static void dong(StringBuilder h, String nhan, String giaTri) {
        h.append("<tr><td class=\"n\">").append(e(nhan)).append("</td><td>").append(e(giaTri == null ? "—" : giaTri))
                .append("</td></tr>");
    }

    private static String tien(long v) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v) + " ₫";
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
