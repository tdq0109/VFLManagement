package vn.vfl.crm.service.membership.freeze;

import vn.vfl.crm.entity.membership.Membership;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Luật bảo lưu theo SRS v2.1 (đợt C, việc 19) — hàm thuần, không đọc DB, để kiểm thử thẳng.
 *
 * <ul>
 *   <li>RV-T14: mỗi lần 7–30 ngày.</li>
 *   <li>RV-T15: mỗi gói tối đa 2 lần, tổng 60 ngày — theo SNAPSHOT của gói lúc bán
 *       ({@code max_freeze_count_snapshot}, {@code max_freeze_days_snapshot}); gói cũ không có
 *       snapshot dùng giá trị SRS; P04 của công ty ({@code maxCountOverride}/{@code maxDaysOverride})
 *       vẫn được ưu tiên nếu đã cấu hình.</li>
 *   <li>MEM-04/MEM-06: ngày được cộng = số ngày THỰC khoá, đếm theo ngày lịch giờ CLB, đầu khoảng
 *       tính, cuối khoảng không tính (khoá 05/11, mở 20/11 ⇒ 15 ngày — AC-044).</li>
 * </ul>
 *
 * <h2>Quy ước khoảng khoá</h2>
 * {@code starts_at} = 00:00 ngày bắt đầu khoá, {@code ends_at} = 00:00 ngày MỞ LẠI (ngày sau ngày
 * khoá cuối). Khoá "05/11–04/12" lưu thành [05/11 00:00, 05/12 00:00) = 30 ngày. Mở sớm thì
 * {@code ends_at} được kéo về lúc mở, nên khoảng lưu lại luôn là khoảng đã khoá THẬT.
 */
public final class LuatBaoLuu {

    private LuatBaoLuu() {
    }

    public static final ZoneId GIO_CLB = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final int NGAY_TOI_THIEU_MOI_LAN = 7;
    public static final int NGAY_TOI_DA_MOI_LAN = 30;
    public static final int SO_LAN_MAC_DINH = 2;
    public static final int TONG_NGAY_MAC_DINH = 60;

    public static LocalDate ngay(OffsetDateTime t) {
        return t.atZoneSameInstant(GIO_CLB).toLocalDate();
    }

    /** Số ngày lịch của khoảng {@code [tu, den)}; không âm. */
    public static long soNgay(OffsetDateTime tu, OffsetDateTime den) {
        if (tu == null || den == null) {
            return 0;
        }
        return Math.max(0, ChronoUnit.DAYS.between(ngay(tu), ngay(den)));
    }

    public static int soLanToiDa(Membership m, Optional<FreezePolicy> p04) {
        return p04.map(FreezePolicy::maxCountOverride)
                .or(() -> Optional.ofNullable(m.getMaxFreezeCountSnapshot()))
                .orElse(SO_LAN_MAC_DINH);
    }

    public static int tongNgayToiDa(Membership m, Optional<FreezePolicy> p04) {
        return p04.map(FreezePolicy::maxDaysOverride)
                .or(() -> Optional.ofNullable(m.getMaxFreezeDaysSnapshot()))
                .orElse(TONG_NGAY_MAC_DINH);
    }

    /** Không khoá lùi ngày: ngày bắt đầu (giờ CLB) phải từ hôm nay trở đi. */
    public static boolean khongLui(OffsetDateTime tu, OffsetDateTime bayGio) {
        return !ngay(tu).isBefore(ngay(bayGio));
    }
}
