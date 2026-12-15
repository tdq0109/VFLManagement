package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.exception.FieldValidationException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Hợp đồng ghi tối đa 2 sale bán, chia đều; lead vẫn 1 sale phụ trách (phản hồi 30/10/2026). */
class SaleBanHopDongTest {

    private final SaleBanHopDong service = new SaleBanHopDong();

    private static Order donCuaLead(Long saleLead) {
        Lead lead = new Lead();
        if (saleLead != null) {
            Employee e = new Employee();
            e.setId(saleLead);
            lead.setAssignedSale(e);
        }
        Order o = new Order();
        o.setLead(lead);
        return o;
    }

    @Test
    @DisplayName("Không gửi sale bán → lấy sale phụ trách lead")
    void macDinhLaSaleCuaLead() {
        assertThat(service.chuanHoa(1L, donCuaLead(7L), null)).containsExactly(7L);
        assertThat(service.chuanHoa(1L, donCuaLead(7L), List.of(" ", ""))).containsExactly(7L);
    }

    @Test
    @DisplayName("31/10: lead chưa có sale và không gán ai → lỗi, hợp đồng bắt buộc có người bán (không lùi về người lập)")
    void batBuocCoNguoiBan() {
        assertThatThrownBy(() -> service.chuanHoa(1L, donCuaLead(null), List.of()))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("người lập hợp đồng không tự động là người bán");
        Order khongLead = new Order();
        assertThatThrownBy(() -> service.chuanHoa(1L, khongLead, null))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("Quá 2 sale bán → lỗi ô saleBanIds")
    void toiDaHai() {
        assertThatThrownBy(() -> service.chuanHoa(1L, donCuaLead(7L), List.of("7", "1", "2")))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("tối đa 2");
    }

    @Test
    @DisplayName("contract screens may send an empty list on purpose: the customer came on their own, no seller")
    void emptyListMeansNoSeller() {
        assertThat(service.chuanHoa(1L, donCuaLead(7L), List.of(), true)).isEmpty();
        assertThat(service.chuanHoa(1L, new Order(), List.of(), true)).isEmpty();
        assertThat(service.chuanHoa(1L, donCuaLead(7L), null, true))
                .as("no list at all still takes the lead's owner").containsExactly(7L);
    }

    @Test
    @DisplayName("Tỷ lệ tự tính theo số người: 1 người = 1, 2 người = 0,5")
    void tyLeChiaDeu() {
        assertThat(SaleBanHopDong.tyLe(1)).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(SaleBanHopDong.tyLe(2)).isEqualByComparingTo(new BigDecimal("0.5"));
    }
}
