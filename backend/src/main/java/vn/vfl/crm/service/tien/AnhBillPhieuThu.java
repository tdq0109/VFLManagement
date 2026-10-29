package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Ảnh bill chuyển khoản / hoá đơn quẹt thẻ đính kèm phiếu thu (phản hồi 29/10: thay ô "mã giao dịch"
 * bằng ảnh bill). Tuỳ chọn, mỗi phiếu tối đa MỘT ảnh — đính kèm lại thì thay ảnh cũ. Lưu trong DB
 * ({@code phieu_thu_anh_bill.du_lieu}, bytea) như PDF hợp đồng: hệ thống chưa có kho tệp riêng.
 *
 * <p>Frontend gửi ảnh dạng data URL ({@code data:image/jpeg;base64,…}) đã thu nhỏ ở trình duyệt
 * (cạnh dài ≤ 1600 px). Ở đây chỉ nhận JPEG / PNG / WebP, ≤ {@link #TOI_DA} byte, và kiểm chữ ký tệp
 * (magic bytes) — không tin phần {@code image/...} do trình duyệt khai.
 *
 * <p>Không có {@code @Transactional}: chạy trong giao dịch của lệnh gọi (thu tiền / đính kèm sau).
 */
@Component
public class AnhBillPhieuThu {

    /** 3 MB sau khi giải base64. */
    public static final int TOI_DA = 3 * 1024 * 1024;

    @PersistenceContext
    private EntityManager em;

    /** Ảnh đã đọc. */
    public record Anh(String loai, byte[] duLieu) {}

    /**
     * Đọc data URL. {@code null} / chuỗi rỗng → null (không đính kèm). Sai định dạng → 400 lỗi ô
     * {@code anhBill}.
     */
    public static Anh doc(String dataUrl) {
        if (dataUrl == null || dataUrl.isBlank()) return null;
        String s = dataUrl.trim();
        int phay = s.indexOf(',');
        if (!s.startsWith("data:") || phay < 0) throw loi("Ảnh bill không đọc được — chọn lại ảnh.");
        String dau = s.substring(5, phay).toLowerCase(Locale.ROOT);
        if (!dau.endsWith(";base64")) throw loi("Ảnh bill không đọc được — chọn lại ảnh.");
        byte[] b;
        try {
            b = Base64.getDecoder().decode(s.substring(phay + 1));
        } catch (IllegalArgumentException e) {
            throw loi("Ảnh bill không đọc được — chọn lại ảnh.");
        }
        if (b.length == 0) throw loi("Ảnh bill trống — chọn lại ảnh.");
        if (b.length > TOI_DA) throw loi("Ảnh bill quá lớn (tối đa 3 MB).");
        String loai = loaiTheoChuKy(b);
        if (loai == null) throw loi("Chỉ nhận ảnh JPG, PNG hoặc WebP.");
        return new Anh(loai, b);
    }

    /** Loại ảnh theo vài byte đầu, null khi không phải JPEG / PNG / WebP. */
    static String loaiTheoChuKy(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private static ProblemException loi(String thongDiep) {
        return ProblemException.field(400, "Ảnh bill không hợp lệ.", "anhBill", thongDiep);
    }

    /** Ghi (hoặc thay) ảnh của phiếu. */
    public void luu(long tenantId, long phieuThuId, Anh anh, long nguoiTai) {
        em.createNativeQuery("""
                        insert into phieu_thu_anh_bill (tenant_id, phieu_thu_id, content_type, kich_thuoc, du_lieu, uploaded_by)
                        values (:t, :ph, :loai, :kt, :dl, :u)
                        on conflict (tenant_id, phieu_thu_id)
                        do update set content_type = excluded.content_type, kich_thuoc = excluded.kich_thuoc,
                                      du_lieu = excluded.du_lieu, uploaded_by = excluded.uploaded_by,
                                      updated_at = now()
                        """)
                .setParameter("t", tenantId).setParameter("ph", phieuThuId).setParameter("loai", anh.loai())
                .setParameter("kt", anh.duLieu().length).setParameter("dl", anh.duLieu()).setParameter("u", nguoiTai)
                .executeUpdate();
    }

    /** Ảnh của phiếu, null khi chưa đính kèm. */
    public Anh lay(long tenantId, long phieuThuId) {
        List<?> r = em.createNativeQuery("""
                        select content_type, du_lieu from phieu_thu_anh_bill where tenant_id = :t and phieu_thu_id = :ph
                        """)
                .setParameter("t", tenantId).setParameter("ph", phieuThuId).getResultList();
        if (r.isEmpty()) return null;
        Object[] x = (Object[]) r.getFirst();
        return new Anh((String) x[0], (byte[]) x[1]);
    }
}
