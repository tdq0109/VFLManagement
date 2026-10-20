package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.service.sales.contract.ContractWorkflow.Command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Từ vựng trạng thái hợp đồng FE ↔ DB (đợt C, mục 2.4 PHAN_CONG): 8 trạng thái + Đã chấm dứt.
 */
class TrangThaiHopDongTest {

    @Test
    @DisplayName("awaiting_activation / completed / terminated ra đúng tên FE mới")
    void tenFeMoi() {
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.AWAITING_ACTIVATION, false))
                .isEqualTo("cho-kich-hoat");
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.COMPLETED, false))
                .isEqualTo("da-kich-hoat");
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.TERMINATED, false))
                .isEqualTo("da-cham-dut");
    }

    @Test
    @DisplayName("signed luôn là Đã ký — Chờ kích hoạt không còn được SUY từ gói")
    void signedKhongConSuy() {
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.SIGNED, false, true)).isEqualTo("da-ky");
    }

    @Test
    @DisplayName("cho-xac-minh vẫn suy từ phiếu pending")
    void choXacMinhVanSuy() {
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.AWAITING_PAYMENT, true))
                .isEqualTo("cho-xac-minh");
        assertThat(TrangThaiHopDong.choFrontend(ContractWorkflow.AWAITING_PAYMENT, false))
                .isEqualTo("cho-thu-tien");
    }

    @Test
    @DisplayName("bộ lọc nhận cả dang-hieu-luc (tên cũ) lẫn da-kich-hoat")
    void boLocNhanTenCu() {
        assertThat(TrangThaiHopDong.workflowChoBoLoc("dang-hieu-luc")).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(TrangThaiHopDong.workflowChoBoLoc("da-kich-hoat")).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(TrangThaiHopDong.workflowChoBoLoc("cho-kich-hoat"))
                .isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
        assertThat(TrangThaiHopDong.workflowChoBoLoc("da-cham-dut")).isEqualTo(ContractWorkflow.TERMINATED);
        assertThat(TrangThaiHopDong.workflowChoBoLoc("la")).isNull();
        assertThat(TrangThaiHopDong.workflowChoBoLoc(null)).isNull();
    }

    @Test
    @DisplayName("lệnh: da-kich-hoat và dang-hieu-luc đều là COMPLETE")
    void lenhKichHoat() {
        assertThat(TrangThaiHopDong.lenhCho("da-kich-hoat")).isEqualTo(Command.COMPLETE);
        assertThat(TrangThaiHopDong.lenhCho("dang-hieu-luc")).isEqualTo(Command.COMPLETE);
    }

    @Test
    @DisplayName("không ai chuyển tay sang Chờ kích hoạt / Đã chấm dứt")
    void khongChuyenTayTrangThaiHeThong() {
        assertThatThrownBy(() -> TrangThaiHopDong.lenhCho("cho-kich-hoat"))
                .isInstanceOf(FieldValidationException.class);
        assertThatThrownBy(() -> TrangThaiHopDong.lenhCho("da-cham-dut"))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    @DisplayName("nút huỷ chỉ hiện khi người xem có mã huỷ đúng bước (ORD-03)")
    void nutHuyTheoQuyen() {
        assertThat(TrangThaiHopDong.hanhDongChoPhep(ContractWorkflow.AWAITING_PAYMENT, false))
                .doesNotContain("da-huy").contains("thu-tien");
        assertThat(TrangThaiHopDong.hanhDongChoPhep(ContractWorkflow.AWAITING_PAYMENT, true))
                .contains("da-huy");
        assertThat(TrangThaiHopDong.hanhDongChoPhep(ContractWorkflow.AWAITING_ACTIVATION, true))
                .containsExactly("da-kich-hoat");
        assertThat(TrangThaiHopDong.hanhDongChoPhep(ContractWorkflow.TERMINATED, true)).isEmpty();
    }

    @Test
    @DisplayName("mã huỷ: nháp nhận mã cũ, đã chốt chỉ ORDER_CANCEL_CONFIRMED")
    void maHuyTheoBuoc() {
        assertThat(QuyenHopDong.huyTheoTrangThai(ContractWorkflow.DRAFT))
                .contains("ORDER_CANCEL_DRAFT", "SALES_WRITE");
        assertThat(QuyenHopDong.huyTheoTrangThai(ContractWorkflow.AWAITING_PAYMENT))
                .containsExactly("ORDER_CANCEL_CONFIRMED");
    }
}
