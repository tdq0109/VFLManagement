package vn.vfl.crm.service.auth;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import vn.vfl.crm.security.JwtTokenProvider;

import java.util.concurrent.TimeUnit;

/**
 * Thu hồi phiên đăng nhập theo TÀI KHOẢN.
 *
 * <p>Phiên = một "family" refresh token (mỗi lần đăng nhập một family; refresh xoay token trong
 * cùng family). Đăng xuất chỉ thu hồi family đang dùng. Đổi / đặt lại mật khẩu cần thu hồi MỌI
 * phiên — kể cả phiên mở trước khi có lớp này — nên thu hồi ghi một MỐC THỜI GIAN:
 *
 * <pre>
 *   auth:revoked_before:{userId} = "{epochMs}|{sidGiuLai}"
 * </pre>
 *
 * Mọi refresh token và access token của tài khoản cấp TRƯỚC mốc đó bị từ chối, trừ phiên
 * {@code sidGiuLai} (phiên vừa tự đổi mật khẩu). Refresh token xoay liên tục nên phiên bị thu hồi
 * không sống lại được: token đang cầm được cấp trước mốc. Khoá sống bằng hạn refresh token (7 ngày)
 * — quá hạn đó mọi token cũ đã tự hết hạn.
 *
 * <p>Access token mang claim {@code sid} (family) để giữ đúng phiên hiện tại; token cũ không có
 * {@code sid} thì luôn bị thu hồi khi cấp trước mốc.
 */
@Component
@Slf4j
public class PhienDangNhap {

    static final String REVOKED_BEFORE_PREFIX = "auth:revoked_before:";

    private final StringRedisTemplate redis;
    private final JwtTokenProvider jwt;

    public PhienDangNhap(StringRedisTemplate redis, JwtTokenProvider jwt) {
        this.redis = redis;
        this.jwt = jwt;
    }

    /**
     * Thu hồi mọi phiên của tài khoản cấp tới thời điểm này.
     *
     * @param giuLai sid của phiên được giữ (phiên đang thao tác); null = thu hồi hết
     */
    public void thuHoiTatCa(Long userId, String giuLai) {
        if (userId == null) return;
        String v = System.currentTimeMillis() + "|" + (giuLai == null ? "" : giuLai);
        redis.opsForValue().set(REVOKED_BEFORE_PREFIX + userId, v,
                jwt.getRefreshTokenExpiryMs(), TimeUnit.MILLISECONDS);
        log.info("Thu hồi mọi phiên đăng nhập của tài khoản {}{}", userId,
                giuLai == null ? "" : " (giữ phiên hiện tại)");
    }

    /**
     * Token (access hoặc refresh) của {@code userId}, thuộc phiên {@code sid}, cấp lúc
     * {@code capLucMs}, đã bị thu hồi chưa.
     */
    public boolean biThuHoi(Long userId, String sid, long capLucMs) {
        if (userId == null) return false;
        String v = redis.opsForValue().get(REVOKED_BEFORE_PREFIX + userId);
        if (v == null || v.isEmpty()) return false;
        int i = v.indexOf('|');
        long moc;
        try {
            moc = Long.parseLong(i < 0 ? v : v.substring(0, i));
        } catch (NumberFormatException e) {
            return false;
        }
        String giu = i < 0 ? "" : v.substring(i + 1);
        if (sid != null && !giu.isEmpty() && giu.equals(sid)) return false;
        /* Cùng mili-giây với mốc vẫn tính là bị thu hồi: phiên được giữ đã loại ở trên. */
        return capLucMs <= moc;
    }
}
