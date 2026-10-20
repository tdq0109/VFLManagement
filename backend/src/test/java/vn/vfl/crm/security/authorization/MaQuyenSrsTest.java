package vn.vfl.crm.security.authorization;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Bảng tương đương mã cũ → mã SRS v1.0 (GĐ 1). Không cần DB. */
class MaQuyenSrsTest {

    @Test
    @DisplayName("mọi hằng mã quyền đều có trong QUYEN_DANG_KIEM (để bài test catalog quét được)")
    void hangSoDeuCoTrongDanhSach() throws IllegalAccessException {
        Set<String> hangSo = new HashSet<>();
        for (Field f : MaQuyenSrs.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isPublic(m) && Modifier.isStatic(m) && f.getType() == String.class) {
                hangSo.add((String) f.get(null));
            }
        }
        assertThat(hangSo).isNotEmpty();
        assertThat(MaQuyenSrs.QUYEN_DANG_KIEM).containsAll(hangSo);
    }

    @Test
    @DisplayName("mở rộng hai lần như một lần — bảng đã đóng bắc cầu")
    void dongBacCau() {
        for (String ma : MaQuyenSrs.CU_SANG_SRS.keySet()) {
            Set<String> mot = MaQuyenSrs.moRong(List.of(ma));
            assertThat(MaQuyenSrs.moRong(mot)).as(ma).isEqualTo(mot);
        }
    }

    @Test
    @DisplayName("giữ mã cũ thì có mã SRS; giữ mã SRS KHÔNG có mã cũ")
    void motChieu() {
        assertThat(MaQuyenSrs.moRong(List.of("CRM_WRITE")))
                .contains("CRM_WRITE", "LEAD_WORK", "APPOINTMENT_MANAGE", "VISIT_RECORD", "TRIAL_CREATE");
        assertThat(MaQuyenSrs.moRong(List.of("APPOINTMENT_MANAGE")))
                .containsExactly("APPOINTMENT_MANAGE");
        assertThat(MaQuyenSrs.moRong(List.of("SALES_WRITE")))
                .contains("ORDER_CREATE", "ORDER_CONFIRM", "VOUCHER_APPLY");
    }

    @Test
    @DisplayName("mở tài khoản KHÔNG kéo theo gán vai trò (chống leo thang, V10)")
    void khongLeoThang() {
        assertThat(MaQuyenSrs.moRong(List.of("ACCOUNT_MANAGE", "ACCOUNT_VIEW")))
                .doesNotContain("USER_ROLE_MANAGE");
        assertThat(MaQuyenSrs.moRong(List.of("ACCOUNT_ROLE_ASSIGN"))).contains("USER_ROLE_MANAGE");
    }

    @Test
    @DisplayName("không bao giờ suy ra giảm giá tay (quyết định 2)")
    void khongGiamTay() {
        Set<String> tatCa = MaQuyenSrs.moRong(MaQuyenSrs.CU_SANG_SRS.keySet());
        assertThat(tatCa).doesNotContain("DISCOUNT_MANUAL", "CONTRACT_DISCOUNT_MANUAL");
    }
}
