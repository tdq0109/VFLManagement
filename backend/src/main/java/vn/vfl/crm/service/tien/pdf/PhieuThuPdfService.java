package vn.vfl.crm.service.tien.pdf;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Service;
import vn.vfl.crm.dto.tien.PhieuThuViews;
import vn.vfl.crm.service.sales.contract.pdf.PhongChuHopDong;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * In phiếu thu theo mẫu Biên nhận "GD-" CLB đang dùng (PAY-22, SRS v2.2), khổ A5.
 *
 * <p>Giữ bố cục của mẫu giấy: số GD-, ngày, tên hội viên, loại thẻ, SĐT, tên nhân viên, theo HĐ số, ô
 * hình thức thanh toán và ô loại thanh toán, bảng Phí hội viên / Huấn luyện viên riêng / Phí khác / Tổng
 * cộng, chữ ký thu ngân và khách hàng. Chỉnh cho hợp lệ so với mẫu giấy:
 * <ul>
 *   <li>"Cast" → "Cash", "OFFICAL" → "OFFICIAL"; ô Visa/Master ghi rõ "Thẻ (POS)".</li>
 *   <li>Thêm thông tin pháp lý của đơn vị thu tiền (tên, MST, địa chỉ CLB) — chứng từ thu tiền phải nêu
 *       đơn vị lập.</li>
 *   <li>Thêm dòng tiền trước thuế / thuế GTGT (QĐ1: giá chưa VAT) và số tiền bằng chữ.</li>
 *   <li>"Các khoản thanh toán sẽ không được hoàn trả" mâu thuẫn với quy trình hoàn tiền PAY-09 và có thể
 *       vô hiệu với khách hàng là người tiêu dùng — đổi thành "chỉ hoàn theo điều khoản hợp đồng và nội
 *       quy CLB".</li>
 *   <li>Ghi rõ "biên nhận nội bộ, không thay thế hoá đơn GTGT"; bản in lại ghi BẢN SAO; phiếu huỷ ghi ĐÃ HUỶ.</li>
 * </ul>
 */
@Service
public class PhieuThuPdfService {

    private static final DateTimeFormatter NGAY = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final PhongChuHopDong phongChu;

    public PhieuThuPdfService(PhongChuHopDong phongChu) {
        this.phongChu = phongChu;
    }

    public byte[] in(PhieuThuViews.PhieuThu ph) {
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
            b.useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            b.useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            b.withProducer("VFL CRM");
            b.withHtmlContent(html(ph), null);
            b.toStream(out);
            b.run();
        } catch (IOException e) {
            throw new IllegalStateException("Không in được PDF phiếu thu " + ph.soPhieu(), e);
        }
        return out.toByteArray();
    }

    /** XHTML trung gian — tách riêng để kiểm nội dung không phải đọc ngược PDF. */
    String html(PhieuThuViews.PhieuThu ph) {
        StringBuilder h = new StringBuilder(6144);
        h.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<html xmlns=\"http://www.w3.org/1999/xhtml\"><head>")
                .append("<meta charset=\"UTF-8\"/><title>").append(e("Biên nhận " + ph.soPhieu())).append("</title>")
                .append("<style>@page{size:A5;margin:7mm 9mm} body{font-family:'").append(PhongChuHopDong.HO_PHONG)
                .append("';font-size:8.5pt;color:#111} .nho{font-size:8pt;color:#444} .giua{text-align:center}")
                .append(".dau{width:100%} .dau td{vertical-align:top} .thuong{font-size:13pt;font-weight:700;color:#0a7bc2}")
                .append(".so{text-align:right} h1{font-size:14pt;text-align:center;margin:1.5mm 0 0}")
                .append(".en{text-align:center;font-size:9.5pt;margin:0 0 0.5mm}")
                .append(".tt td{padding:0.4mm 0;vertical-align:top} .tt td.n{width:47%;font-weight:700}")
                .append(".o{display:inline-block;width:3mm;height:3mm;border:0.8pt solid #111;text-align:center;")
                .append("line-height:3mm;font-size:8pt;font-weight:700;margin-right:1mm}")
                .append(".chon td{padding:0.4mm 1mm 0.4mm 0;font-size:8pt;vertical-align:top}")
                .append(".bang{width:100%;border-collapse:collapse;margin-top:2mm} .bang td{border:0.8pt solid #111;padding:0.8mm 2mm}")
                .append(".bang td.t{width:45%} .bang .tong td{font-weight:700}")
                .append(".dau-sao{border:1.5pt solid #b00;color:#b00;font-weight:700;text-align:center;padding:1mm;")
                .append("margin:1.5mm 0;letter-spacing:2pt} .ky{width:100%;margin-top:2mm} .ky td{text-align:center;vertical-align:top;width:50%;")
                .append("font-weight:700}</style></head><body>");

        /* Đầu trang: thương hiệu bên trái, số GD- bên phải (như mẫu). */
        h.append("<table class=\"dau\"><tr><td><div class=\"thuong\">").append(e(ph.congTy().ten())).append("</div>")
                .append("<div class=\"nho\">");
        if (ph.congTy().tenPhapLy() != null && !ph.congTy().tenPhapLy().equals(ph.congTy().ten())) {
            h.append(e(ph.congTy().tenPhapLy())).append("<br/>");
        }
        if (ph.congTy().maSoThue() != null) h.append("MST: ").append(e(ph.congTy().maSoThue())).append("<br/>");
        h.append(e(ph.clb().ten()));
        if (ph.clb().diaChi() != null) h.append(" — ").append(e(ph.clb().diaChi()));
        if (ph.clb().dienThoai() != null) h.append(" — ĐT ").append(e(ph.clb().dienThoai()));
        h.append("</div></td><td class=\"so\"><div>BIÊN NHẬN</div><div><b>").append(e(ph.soPhieu()))
                .append("</b></div></td></tr></table>");

        if (ph.banSao()) h.append("<div class=\"dau-sao\">BẢN SAO</div>");
        if ("da-huy".equals(ph.trangThai())) h.append("<div class=\"dau-sao\">PHIẾU ĐÃ HUỶ</div>");

        h.append("<h1>BIÊN NHẬN</h1><div class=\"en\">OFFICIAL RECEIPT</div>");
        h.append("<div class=\"giua\">Ngày / date: ").append(e(ngay(ph.lucThu()))).append("</div>");

        Set<String> khach = new LinkedHashSet<>();
        Set<String> hopDong = new LinkedHashSet<>();
        for (PhieuThuViews.Dong d : ph.dong()) {
            if ("da-huy".equals(d.trangThai()) && !"da-huy".equals(ph.trangThai())) continue;
            if (d.khachHangTen() != null) khach.add(d.khachHangTen());
            if (d.maHopDong() != null) hopDong.add(d.maHopDong());
        }
        h.append("<table class=\"tt\" style=\"width:100%;margin-top:2mm\">");
        dong(h, "TÊN HỘI VIÊN (Customer name):", khach.isEmpty() ? ph.nguoiNopTen() : String.join(", ", khach));
        if (!khach.isEmpty() && !khach.contains(ph.nguoiNopTen())) dong(h, "NGƯỜI NỘP TIỀN (Payer):", ph.nguoiNopTen());
        dong(h, "LOẠI THẺ (Membership type):", ph.loaiThe().isEmpty() ? null : String.join("; ", ph.loaiThe()));
        dong(h, "SỐ ĐIỆN THOẠI (Phone no):", ph.nguoiNopSdt());
        dong(h, "TÊN NHÂN VIÊN (Staff's name):", ph.nguoiThuTen());
        dong(h, "THEO HĐ SỐ (Contract no):", hopDong.isEmpty() ? null : String.join(", ", hopDong));
        if (ph.maGiaoDich() != null) dong(h, "MÃ GIAO DỊCH (Transaction ref):", ph.maGiaoDich());
        h.append("</table>");

        h.append("<table class=\"chon\" style=\"width:100%;margin-top:1mm\"><tr><td style=\"width:30%\"><b>Hình thức thanh toán</b>")
                .append("<br/>Payment methods:</td>");
        o(h, "tien-mat".equals(ph.phuongThuc()), "Tiền mặt", "Cash");
        o(h, "chuyen-khoan".equals(ph.phuongThuc()), "Chuyển khoản", "Bank transfer");
        o(h, "the".equals(ph.phuongThuc()), "Thẻ Visa/Master", "POS");
        h.append("</tr><tr><td></td>");
        o(h, "dat_coc".equals(ph.loaiThanhToan()), "Đặt cọc", "Deposit");
        o(h, "thanh_toan_du".equals(ph.loaiThanhToan()), "Thanh toán đủ", "Pay in full");
        o(h, "thanh_toan_phan_thieu".equals(ph.loaiThanhToan()), "TT phần thiếu", "Pay balance");
        h.append("</tr></table>");

        h.append("<table class=\"bang\">");
        hang(h, "Phí hội viên", "Membership fee", ph.phiHoiVien(), false);
        hang(h, "Huấn luyện viên riêng", "Personal trainer program", ph.phiPt(), false);
        hang(h, "Phí khác", "Other", ph.phiKhac(), false);
        hang(h, "Tổng cộng", "Total", ph.tongTien(), true);
        h.append("<tr><td class=\"t nho\">Trong đó: tiền trước thuế / thuế GTGT<br/>Incl. net amount / VAT</td><td class=\"so nho\">")
                .append(tien(ph.tienTruocThue())).append(" / ").append(tien(ph.tienThue())).append("</td></tr>");
        h.append("<tr><td colspan=\"2\" class=\"nho\">Bằng chữ / In words: <i>").append(e(ph.bangChu())).append("</i></td></tr>");
        h.append("</table>");

        h.append("<p class=\"nho\" style=\"margin:2mm 0 0\">* Lưu ý: Khoản thanh toán chỉ được hoàn trả theo điều khoản của ")
                .append("hợp đồng và nội quy CLB / Refunds are made only as per the contract terms and club rules. ")
                .append("Biên nhận nội bộ, không thay thế hoá đơn GTGT / Internal receipt, not a VAT invoice.</p>");

        h.append("<table class=\"ky\"><tr><td>Nhân viên thu ngân<br/><span class=\"nho\">Cashier (ký, ghi rõ họ tên)</span>")
                .append("<br/><br/><br/>").append(e(ph.nguoiThuTen())).append("</td>")
                .append("<td>Chữ ký khách hàng<br/><span class=\"nho\">Customer (ký, ghi rõ họ tên)</span></td></tr></table>");
        if (ph.banSao()) {
            h.append("<p class=\"nho giua\">BẢN SAO — in lần ").append(ph.soLanIn());
            if (ph.lanInCuoiLuc() != null) h.append(", lúc ").append(e(ngay(ph.lanInCuoiLuc())));
            h.append("</p>");
        }
        h.append("</body></html>");
        return h.toString();
    }

    private static void dong(StringBuilder h, String nhan, String giaTri) {
        h.append("<tr><td class=\"n\">").append(e(nhan)).append("</td><td>")
                .append(e(giaTri == null || giaTri.isBlank() ? "……………" : giaTri)).append("</td></tr>");
    }

    private static void o(StringBuilder h, boolean chon, String vi, String en) {
        h.append("<td><span class=\"o\">").append(chon ? "X" : "&#160;").append("</span><b>").append(e(vi))
                .append("</b><br/>").append(e(en)).append("</td>");
    }

    private static void hang(StringBuilder h, String vi, String en, long soTien, boolean tong) {
        h.append("<tr").append(tong ? " class=\"tong\"" : "").append("><td class=\"t\">").append(e(vi)).append("<br/>")
                .append(e(en)).append("</td><td class=\"so\">").append(soTien == 0 && !tong ? "—" : tien(soTien))
                .append("</td></tr>");
    }

    private static String tien(long v) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v) + " VND";
    }

    private static String ngay(String iso) {
        if (iso == null) return "";
        try {
            return NGAY.format(OffsetDateTime.parse(iso));
        } catch (RuntimeException ex) {
            return iso;
        }
    }

    static String e(String s) {
        return BienNhanPdfService.e(s);
    }
}
