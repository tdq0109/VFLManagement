package vn.vfl.crm.service.auth;

import org.junit.jupiter.api.Test;
import vn.vfl.crm.dto.auth.TokenResponse;
import vn.vfl.crm.entity.platform.Branch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UserProfileServiceLocationTest {

    @Test
    void locationSummaryCarriesReceivingAccountForVietQr() {
        Branch branch = Branch.builder()
                .id(12L)
                .code("Q7")
                .name("VFL Quận 7")
                .bankBin("970436")
                .bankAccountNo("123456789")
                .bankAccountName("CONG TY VFL")
                .build();

        TokenResponse.LocationSummary result = UserProfileService.locationSummary(branch);

        assertEquals("12", result.getId());
        assertEquals("Q7", result.getShortName());
        assertEquals("970436", result.getTaiKhoanNhanTien().getBin());
        assertEquals("123456789", result.getTaiKhoanNhanTien().getSoTaiKhoan());
        assertEquals("CONG TY VFL", result.getTaiKhoanNhanTien().getTenChuTaiKhoan());
    }

    @Test
    void locationSummaryOmitsReceivingAccountWhenClubIsNotConfigured() {
        Branch branch = Branch.builder().id(13L).code("TD").name("VFL Thủ Đức").build();

        TokenResponse.LocationSummary result = UserProfileService.locationSummary(branch);

        assertNull(result.getTaiKhoanNhanTien());
    }
}
