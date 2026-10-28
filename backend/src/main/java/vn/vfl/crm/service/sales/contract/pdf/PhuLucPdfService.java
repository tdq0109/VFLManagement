package vn.vfl.crm.service.sales.contract.pdf;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.ContractAddendum;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Dựng nội dung và in PDF phụ lục hợp đồng. Không chạm DB và không kiểm quyền — bên gọi
 * ({@code ContractAddendumService}) nạp dữ liệu và quyết định lúc nào in.
 */
@Service
@RequiredArgsConstructor
public class PhuLucPdfService {

    private static final DateTimeFormatter NGAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter GIO_NGAY = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");

    private final HopDongPdfService hopDongPdf;
    private final HopDongPdfRenderer renderer;

    public NoiDungPhuLuc dungNoiDung(ContractAddendum a, Contract c, Membership m,
                                     Customer benChuyen, Customer benNhan, String quanHe,
                                     OffsetDateTime hieuLuc) {
        ZoneId tz = HopDongPdfService.muiGioCua(c);
        boolean chuyenNhuong = ContractAddendum.CHUYEN_NHUONG.equals(a.getAddendumType());
        BigDecimal phi = a.getFeeAmount() == null ? BigDecimal.ZERO : a.getFeeAmount();
        Customer chuHopDong = c.getOrder() == null ? null : c.getOrder().getCustomer();
        return new NoiDungPhuLuc(
                a.getAddendumNo(),
                chuyenNhuong ? "chuyen-nhuong" : "gia-han",
                chuyenNhuong ? "PHỤ LỤC CHUYỂN NHƯỢNG GÓI HỘI VIÊN" : "PHỤ LỤC GIA HẠN GÓI HỘI VIÊN",
                ngay(a.getCreatedAt() == null ? OffsetDateTime.now() : a.getCreatedAt(), tz),
                c.getContractNo(),
                ngay(c.getSignedAt(), tz),
                hopDongPdf.dungBenA(c),
                chuHopDong == null ? null : chuHopDong.getFullName(),
                new NoiDungPhuLuc.Goi(
                        m.getMembershipNo(),
                        m.getOrderItem() == null ? null : m.getOrderItem().getDescriptionSnapshot(),
                        ngay(m.getValidFrom(), tz),
                        ngay(m.getValidUntil(), tz)),
                chuyenNhuong ? null : new NoiDungPhuLuc.GiaHan(ngay(a.getOldValidUntil(), tz),
                        ngay(a.getNewValidUntil(), tz)),
                chuyenNhuong ? new NoiDungPhuLuc.ChuyenNhuong(ben(benChuyen), ben(benNhan), quanHe) : null,
                HopDongPdfService.tien(phi),
                phi.signum() > 0 ? SoThanhChu.dong(phi.setScale(0, RoundingMode.HALF_UP).longValueExact()) : null,
                a.getFeeReason(),
                a.getReason(),
                ngay(hieuLuc, tz),
                hopDongPdf.banNhapNoiBo(c));
    }

    /**
     * @param chuKyAnh  ảnh chữ ký PNG base64 khi ký trên màn; null khi ký giấy hoặc chưa ký
     * @param daKy      false = bản xem trước (chữ chìm, không khối chữ ký)
     */
    public byte[] in(NoiDungPhuLuc nd, boolean daKy, String cheDoKy, OffsetDateTime kyLuc,
                     String chuKyAnh, Contract c) {
        if (!daKy) {
            return renderer.inPhuLuc(nd, null, "BẢN XEM TRƯỚC - CHƯA KÝ");
        }
        boolean trenMan = "on_screen".equals(cheDoKy);
        String luc = kyLuc == null ? null : kyLuc.atZoneSameInstant(HopDongPdfService.muiGioCua(c)).format(GIO_NGAY);
        return renderer.inPhuLuc(nd, new HopDongPdfRenderer.ChuKy(
                trenMan ? "Ký trên màn hình" : "Ký trên bản giấy", luc, trenMan ? chuKyAnh : null), null);
    }

    private static NoiDungPhuLuc.Ben ben(Customer k) {
        if (k == null) return new NoiDungPhuLuc.Ben("—", null, null, null, null);
        return new NoiDungPhuLuc.Ben(k.getFullName(), k.getCustomerCode(), k.getPhone(),
                k.getDateOfBirth() == null ? null : k.getDateOfBirth().format(NGAY), k.getAddress());
    }

    private static String ngay(OffsetDateTime t, ZoneId tz) {
        return t == null ? null : t.atZoneSameInstant(tz).format(NGAY);
    }
}
