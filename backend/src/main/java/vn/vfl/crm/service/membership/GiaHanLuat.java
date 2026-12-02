package vn.vfl.crm.service.membership;

import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.service.thamso.ThamSoGoi;

import java.time.Duration;
import java.util.Map;

/**
 * Luật gia hạn gói — MEM-09 (sửa v2.1 · QĐ11, họp 15/10/2026). Hàm thuần.
 *
 * <ul>
 *   <li>Gia hạn = kéo dài ngày hết hạn của gói đang dùng; KHÁC tái tục (mua gói mới — REN).</li>
 *   <li>Lý do bắt buộc trong danh mục RV-T39: đền bù, chăm sóc khách / tặng, khách mua thêm ngày,
 *       khác.</li>
 *   <li>Miễn phí (đền bù, chăm sóc, khác): Quản lý CLB tự duyệt tới hạn mức RV-T27 (mặc định 7
 *       ngày mỗi lần); vượt thì Ban điều hành duyệt (AC-045).</li>
 *   <li>Có phí (khách mua thêm ngày): đơn phí theo bảng phí gia hạn; ngày chỉ cộng khi đã thu đủ
 *       (AC-104).</li>
 * </ul>
 */
public final class GiaHanLuat {

    private GiaHanLuat() {}

    public static final String CO_PHI = "mua_them";
    /** Ban điều hành duyệt gia hạn vượt hạn mức (mã SRS 8.2). */
    public static final String PERM_BAN_DIEU_HANH = "PACKAGE_EXTEND_APPROVE";

    private static final Map<String, String> VAO =
            Map.of("den-bu", "den_bu", "cham-soc", "cham_soc", "mua-them", "mua_them", "khac", "khac");
    private static final Map<String, String> RA =
            Map.of("den_bu", "den-bu", "cham_soc", "cham-soc", "mua_them", "mua-them", "khac", "khac");

    /** Mã frontend (hoặc mã DB) → mã DB; null nếu thiếu / lạ. */
    public static String lyDoVao(String fe) {
        if (fe == null || fe.isBlank()) return null;
        String v = fe.trim();
        if (RA.containsKey(v)) return v;
        return VAO.get(v);
    }

    public static String lyDoRa(String db) {
        return db == null ? null : RA.get(db);
    }

    /** Số ngày kéo dài = ngày hết hạn đề xuất − ngày hết hạn hiện tại (làm tròn lên). */
    public static int soNgay(MembershipChangeRequest r) {
        if (r.getProposedValidUntil() == null || r.getMembership() == null
                || r.getMembership().getValidUntil() == null) {
            return 0;
        }
        long phut = Duration.between(r.getMembership().getValidUntil(), r.getProposedValidUntil()).toMinutes();
        return (int) Math.max(0, (phut + 24 * 60 - 1) / (24 * 60));
    }

    /**
     * Gia hạn miễn phí (đền bù / chăm sóc / khác). Yêu cầu lập trước V38 không có lý do: không coi
     * là miễn phí, giữ nguyên luật duyệt cũ (không tự duyệt, không xét hạn mức).
     */
    public static boolean mienPhi(MembershipChangeRequest r) {
        return "extension".equals(r.getRequestType()) && r.getExtensionReason() != null
                && !CO_PHI.equals(r.getExtensionReason());
    }

    /** RV-T27: miễn phí, có kéo dài thật (> 0 ngày) và trong hạn mức — Quản lý CLB tự duyệt được. */
    public static boolean tuDuyetDuoc(MembershipChangeRequest r, int hanMuc) {
        if (!mienPhi(r)) return false;
        int n = soNgay(r);
        return n > 0 && n <= hanMuc;
    }

    public static int hanMucTuDuyet(ThamSoGoi thamSo, Long tenantId) {
        return thamSo == null ? ThamSoGoi.MAC_DINH_GIA_HAN_TU_DUYET : thamSo.giaHanTuDuyetToiDa(tenantId);
    }
}
