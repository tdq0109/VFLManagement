package vn.vfl.crm.service.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import vn.vfl.crm.security.JwtTokenProvider;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Thu hồi phiên theo tài khoản: mốc thời gian + phiên được giữ. Redis giả bằng một Map. */
@DisplayName("Thu hồi phiên đăng nhập theo tài khoản")
class PhienDangNhapTest {

    private final Map<String, String> kho = new HashMap<>();
    private PhienDangNhap phien;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> kho.get(i.<String>getArgument(0)));
        doAnswer(i -> kho.put(i.getArgument(0), i.getArgument(1)))
                .when(ops).set(anyString(), anyString(), anyLong(), eq(TimeUnit.MILLISECONDS));
        JwtTokenProvider jwt = mock(JwtTokenProvider.class);
        when(jwt.getRefreshTokenExpiryMs()).thenReturn(7L * 24 * 3600 * 1000);
        phien = new PhienDangNhap(redis, jwt);
    }

    @Test
    @DisplayName("chưa thu hồi gì thì mọi token còn dùng được")
    void chuaThuHoi() {
        assertThat(phien.biThuHoi(5L, "a", System.currentTimeMillis())).isFalse();
    }

    @Test
    @DisplayName("tự đổi mật khẩu: phiên hiện tại giữ, phiên khác cấp trước mốc bị thu hồi, phiên mới sau mốc dùng được")
    void giuPhienHienTai() throws Exception {
        long truoc = System.currentTimeMillis() - 1000;
        phien.thuHoiTatCa(5L, "hien-tai");

        assertThat(phien.biThuHoi(5L, "hien-tai", truoc)).as("phiên đang đổi mật khẩu").isFalse();
        assertThat(phien.biThuHoi(5L, "may-khac", truoc)).as("thiết bị khác").isTrue();
        assertThat(phien.biThuHoi(5L, null, truoc)).as("token cũ không có sid").isTrue();
        assertThat(phien.biThuHoi(5L, "dang-nhap-lai", System.currentTimeMillis() + 1000))
                .as("đăng nhập lại sau khi đổi").isFalse();
        assertThat(phien.biThuHoi(6L, "may-khac", truoc)).as("tài khoản khác không ảnh hưởng").isFalse();
    }

    @Test
    @DisplayName("quản trị đặt lại mật khẩu / khoá: thu hồi TẤT CẢ, kể cả phiên đang mở")
    void thuHoiTatCa() {
        long truoc = System.currentTimeMillis() - 1000;
        phien.thuHoiTatCa(5L, null);

        assertThat(phien.biThuHoi(5L, "bat-ky", truoc)).isTrue();
        assertThat(phien.biThuHoi(5L, null, truoc)).isTrue();
    }
}
