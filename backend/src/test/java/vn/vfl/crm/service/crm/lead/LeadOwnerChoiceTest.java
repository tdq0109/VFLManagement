package vn.vfl.crm.service.crm.lead;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.dto.lead.LeadViews;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** S-27B: the lead owner list merges Sale and PT coaches. No database needed. */
class LeadOwnerChoiceTest {

    private static LeadViews.NhanVienRutGon nv(String id, String name, String club) {
        return new LeadViews.NhanVienRutGon(id, name, "staff", club);
    }

    @Test
    @DisplayName("Sale đứng trước, PT đứng sau, mỗi nhóm giữ nhãn riêng")
    void saleThenPt() {
        var out = LeadQueryService.nguoiPhuTrach(List.of(nv("1", "An", "10")), List.of(nv("2", "Binh", "10")));

        assertThat(out).extracting(LeadViews.NguoiPhuTrach::id).containsExactly("1", "2");
        assertThat(out).extracting(LeadViews.NguoiPhuTrach::nhom).containsExactly("sale", "pt");
    }

    @Test
    @DisplayName("người vừa là Sale vừa là PT tại cùng CLB chỉ hiện một lần, là Sale")
    void sameClubOnce() {
        var out = LeadQueryService.nguoiPhuTrach(List.of(nv("1", "An", "10")), List.of(nv("1", "An", "10")));

        assertThat(out).hasSize(1);
        assertThat(out.getFirst().nhom()).isEqualTo("sale");
    }

    @Test
    @DisplayName("cùng người ở hai CLB khác nhau thì hiện ở cả hai")
    void otherClubKept() {
        var out = LeadQueryService.nguoiPhuTrach(List.of(nv("1", "An", "10")), List.of(nv("1", "An", "20")));

        assertThat(out).extracting(LeadViews.NguoiPhuTrach::locationId).containsExactly("10", "20");
        assertThat(out).extracting(LeadViews.NguoiPhuTrach::nhom).containsExactly("sale", "pt");
    }
}
