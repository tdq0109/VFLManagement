package vn.vfl.crm.service.admin;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.util.ArrayList;
import java.util.List;

/**
 * Bảng đối soát vận hành — §17 của thiết kế.
 *
 * <h2>Vì sao lớp này tồn tại</h2>
 *
 * Mọi lỗi nghiêm trọng của đợt này đều có chung một hình dạng: hệ thống báo thành công trong
 * khi kết quả không có thật, và không ai biết cho tới khi một khách đến quầy. Hợp đồng
 * {@code completed} mà gói {@code pending}; phiếu thu không có dòng phân bổ; gói {@code active}
 * với 0 quyền lợi. Cả ba đều sống hàng tuần trước khi có người tình cờ nhìn thấy.
 *
 * <p>Năm tín hiệu dưới đây biến "có người tình cờ nhìn thấy" thành một con số đọc được bất cứ
 * lúc nào. Mỗi tín hiệu tương ứng một lỗi ĐÃ XẢY RA THẬT, không phải một mối lo giả định.
 *
 * <h2>Đếm trước, danh sách sau</h2>
 *
 * Màn cần con số để biết có vấn đề hay không; danh sách chỉ cần khi có vấn đề. Trả cả hai
 * trong một lượt sẽ quét toàn bộ bảng mỗi lần mở màn kể cả khi mọi thứ sạch.
 */
@Service
@RequiredArgsConstructor
public class DoiSoatService {

    /**
     * Quyền xem bảng đối soát, ở cấp TENANT.
     *
     * <p>Dữ liệu ở đây gộp tiền, hợp đồng và gói của TOÀN tenant, nên một trưởng CLB nhìn thấy
     * số liệu này là nhìn thấy doanh thu của các CLB khác.
     *
     * <p>Bản đầu dùng {@code SETTINGS_MANAGE} kèm một câu khẳng định rằng mã ấy "đã được cấp
     * cho ban giám đốc". Khẳng định đó sai — mã ấy không có trong catalog, nên màn Đối soát
     * KHÔNG THỂ mở cho ai, kể cả tài khoản giữ đủ 44/44 mã. Kiểm thử UI 25/09 phát hiện.
     * {@code RECONCILIATION_VIEW} được khai ở V15 và cấp qua
     * {@code tools/grant_reconciliation_view.sql}.
     */
    private static final String PERM_VIEW = "RECONCILIATION_VIEW";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;

    /**
     * Một tín hiệu đối soát.
     *
     * @param ma      mã ổn định để FE rẽ nhánh và để người ta nhắc tới nó trong báo cáo
     * @param soLuong số bản ghi đang lệch; 0 = sạch
     * @param nghiemTrong tín hiệu này là LỖI (true) hay việc-cần-làm (false)
     */
    public record TinHieu(String ma, long soLuong, boolean nghiemTrong) {}

    /** Toàn bộ bảng đối soát của một tenant. */
    public record BangDoiSoat(List<TinHieu> tinHieu, boolean sach) {}

    public static final String HOP_DONG_HOAN_TAT_GOI_CHUA_SONG = "HOP_DONG_HOAN_TAT_GOI_CHUA_SONG";
    public static final String PHIEU_THU_CHUA_PHAN_BO = "PHIEU_THU_CHUA_PHAN_BO";
    public static final String PHAN_BO_LECH = "PHAN_BO_LECH";
    public static final String GOI_SONG_THIEU_DU_LIEU = "GOI_SONG_THIEU_DU_LIEU";
    public static final String GOI_HEN_QUA_HAN = "GOI_HEN_QUA_HAN";
    public static final String GOI_MAC_KICH_HOAT = "GOI_MAC_KICH_HOAT";

    /**
     * Tên view ứng với mỗi mã.
     *
     * <p>Là một bảng tra CỨNG, không ghép chuỗi từ mã: tên view đi thẳng vào câu SQL, và một
     * giá trị tới từ ngoài mà được ghép vào đó là một lỗ tiêm. Mã không có trong bảng này thì
     * không có truy vấn nào chạy.
     */
    private static String view(String ma) {
        return switch (ma) {
            case HOP_DONG_HOAN_TAT_GOI_CHUA_SONG -> "v_doi_soat_hop_dong_hoan_tat_goi_chua_song";
            case PHIEU_THU_CHUA_PHAN_BO -> "v_doi_soat_phieu_thu_chua_phan_bo";
            case PHAN_BO_LECH -> "v_doi_soat_phan_bo_lech";
            case GOI_SONG_THIEU_DU_LIEU -> "v_doi_soat_goi_song_thieu_du_lieu";
            case GOI_HEN_QUA_HAN -> "v_doi_soat_goi_hen_qua_han";
            case GOI_MAC_KICH_HOAT -> "v_doi_soat_goi_mac_kich_hoat";
            default -> throw new vn.vfl.crm.exception.FieldValidationException("ma",
                    "Tín hiệu đối soát không hợp lệ: " + ma);
        };
    }

    /** Tín hiệu nào là lỗi thật, tín hiệu nào chỉ là việc cần làm. */
    private static boolean nghiemTrong(String ma) {
        /* `GOI_MAC_KICH_HOAT` không phải lỗi hệ thống: nó là danh sách gói đang chờ ai đó sửa
           danh mục hay chính sách. Xếp nó cùng hạng với "phân bổ lệch" sẽ khiến bảng đối soát
           lúc nào cũng đỏ và không ai nhìn nữa. */
        return !GOI_MAC_KICH_HOAT.equals(ma);
    }

    @Transactional(readOnly = true)
    public BangDoiSoat bang() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);
        Long tenantId = principal.getActiveTenantId();

        List<String> ma = List.of(HOP_DONG_HOAN_TAT_GOI_CHUA_SONG, PHIEU_THU_CHUA_PHAN_BO,
                PHAN_BO_LECH, GOI_SONG_THIEU_DU_LIEU, GOI_HEN_QUA_HAN, GOI_MAC_KICH_HOAT);

        List<TinHieu> ra = new ArrayList<>(ma.size());
        boolean sach = true;
        for (String m : ma) {
            long n = dem(tenantId, m);
            ra.add(new TinHieu(m, n, nghiemTrong(m)));
            if (n > 0 && nghiemTrong(m)) sach = false;
        }
        return new BangDoiSoat(List.copyOf(ra), sach);
    }

    /**
     * Chạy tay lượt kích hoạt gói đã hẹn.
     *
     * <p>Quyền là {@code MEMBERSHIP_ACTIVATION_RETRY}, KHÔNG phải quyền xem bảng đối soát: đây
     * là một lệnh GHI đưa gói sang {@code active}, và người được xem số liệu không đương nhiên
     * được thay đổi trạng thái gói. Kiểm ở cấp tenant vì lượt quét chạy cho cả tenant.
     */
    @Transactional
    public vn.vfl.crm.service.membership.MembershipScheduleService.KetQua chayKichHoatDenHan(
            vn.vfl.crm.service.membership.MembershipScheduleService scheduleService) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, "MEMBERSHIP_ACTIVATION_RETRY", null);
        return scheduleService.kichHoatDenHan(principal.getActiveTenantId(), null);
    }

    private long dem(Long tenantId, String ma) {
        Object n = em.createNativeQuery(
                        "SELECT count(*) FROM " + view(ma) + " WHERE tenant_id = :t")
                .setParameter("t", tenantId)
                .getSingleResult();
        return ((Number) n).longValue();
    }

    /**
     * Danh sách bản ghi lệch của MỘT tín hiệu.
     *
     * <p>Trả về dạng bản đồ cột → giá trị thay vì một DTO cho mỗi tín hiệu: sáu view có sáu bộ
     * cột khác nhau, và sáu DTO chỉ để hiển thị một bảng sẽ là sáu chỗ phải sửa mỗi lần thêm
     * một cột chẩn đoán.
     *
     * @param gioiHan số dòng tối đa; đây là màn chẩn đoán, không phải màn duyệt dữ liệu
     */
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<java.util.Map<String, Object>> chiTiet(String ma, int gioiHan) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);

        int n = Math.max(1, Math.min(gioiHan, 200));
        var q = em.createNativeQuery(
                "SELECT * FROM " + view(ma) + " WHERE tenant_id = :t LIMIT " + n);
        q.setParameter("t", principal.getActiveTenantId());
        q.unwrap(org.hibernate.query.NativeQuery.class)
                .setTupleTransformer(new org.hibernate.query.TupleTransformer<java.util.Map<String, Object>>() {
                    @Override
                    public java.util.Map<String, Object> transformTuple(Object[] tuple, String[] aliases) {
                        java.util.Map<String, Object> dong = new java.util.LinkedHashMap<>();
                        for (int i = 0; i < aliases.length; i++) {
                            dong.put(aliases[i], tuple[i] == null ? null : String.valueOf(tuple[i]));
                        }
                        return dong;
                    }
                });
        return q.getResultList();
    }
}
