package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.service.sales.contract.ContractWorkflow.Command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Máy trạng thái hợp đồng (FL07).
 *
 * <p>Phần lớn các ca ở đây kiểm những đường <strong>không</strong> được phép đi. Một máy trạng
 * thái chỉ có giá trị ở chỗ nó từ chối; phần cho phép thì lệnh nào cũng tự chạy được.
 */
class ContractWorkflowTest {

    @Nested
    @DisplayName("Đường đi đúng của quy trình")
    class DuongDiThuan {

        @Test
        void draftToCompleted() {
            String s = ContractWorkflow.DRAFT;
            s = ContractWorkflow.next(s, Command.CONFIRM_SALE);
            assertThat(s).isEqualTo(ContractWorkflow.AWAITING_PAYMENT);
            s = ContractWorkflow.next(s, Command.ISSUE);
            assertThat(s).isEqualTo(ContractWorkflow.ISSUED);
            s = ContractWorkflow.next(s, Command.SIGN);
            assertThat(s).isEqualTo(ContractWorkflow.SIGNED);
            s = ContractWorkflow.next(s, Command.COMPLETE);
            assertThat(s).isEqualTo(ContractWorkflow.COMPLETED);
        }

        @Test
        @DisplayName("sửa nháp không đẩy tiến trình")
        void updateGiuNguyenDraft() {
            assertThat(ContractWorkflow.next(ContractWorkflow.DRAFT, Command.UPDATE))
                    .isEqualTo(ContractWorkflow.DRAFT);
        }
    }

    @Nested
    @DisplayName("Những đường bị chặn — lý do chúng vắng mặt trong bảng chuyển")
    class DuongBiChan {

        @Test
        @DisplayName("draft không nhảy thẳng sang completed: cấp gói khi chưa thu, chưa ký")
        void khongNhayThangSangCompleted() {
            assertThatThrownBy(() -> ContractWorkflow.next(ContractWorkflow.DRAFT, Command.COMPLETE))
                    .isInstanceOf(StateConflictException.class)
                    .extracting(e -> ((StateConflictException) e).getCode())
                    .isEqualTo("INVALID_TRANSITION");
        }

        @Test
        @DisplayName("không sửa nội dung sau khi đã chốt bán")
        void khongSuaSauConfirmSale() {
            assertThatThrownBy(() ->
                    ContractWorkflow.next(ContractWorkflow.AWAITING_PAYMENT, Command.UPDATE))
                    .isInstanceOf(StateConflictException.class);
        }

        @Test
        @DisplayName("không huỷ sau khi đã phát hành chứng từ ra ngoài")
        void khongHuySauPhatHanh() {
            assertThatThrownBy(() ->
                    ContractWorkflow.next(ContractWorkflow.ISSUED, Command.VOID_CONTRACT))
                    .isInstanceOf(StateConflictException.class);
            assertThatThrownBy(() ->
                    ContractWorkflow.next(ContractWorkflow.SIGNED, Command.VOID_CONTRACT))
                    .isInstanceOf(StateConflictException.class);
        }

        @Test
        @DisplayName("không ký khi chưa phát hành")
        void khongKyKhiChuaPhatHanh() {
            assertThatThrownBy(() ->
                    ContractWorkflow.next(ContractWorkflow.AWAITING_PAYMENT, Command.SIGN))
                    .isInstanceOf(StateConflictException.class);
        }

        @Test
        @DisplayName("hợp đồng đã hoàn tất là điểm dừng: không lệnh nào đi tiếp")
        void completedLaDiemDung() {
            for (Command c : Command.values()) {
                assertThat(ContractWorkflow.allows(ContractWorkflow.COMPLETED, c))
                        .as("lệnh %s không được chạy trên hợp đồng đã hoàn tất", c.wire())
                        .isFalse();
            }
        }

        @Test
        @DisplayName("hợp đồng đã huỷ cũng là điểm dừng")
        void voidLaDiemDung() {
            for (Command c : Command.values()) {
                assertThat(ContractWorkflow.allows(ContractWorkflow.VOID, c)).isFalse();
            }
        }

        @Test
        @DisplayName("thông điệp lỗi nói ra trạng thái nào mới hợp lệ")
        void loiNoiRaTrangThaiHopLe() {
            assertThatThrownBy(() -> ContractWorkflow.next(ContractWorkflow.DRAFT, Command.SIGN))
                    .hasMessageContaining("issued");
        }
    }

    @Nested
    @DisplayName("allowedActions dùng chung nguồn với lệnh")
    class AllowedActions {

        @Test
        @DisplayName("mỗi hành động được liệt kê đều thực sự chạy được")
        void moiHanhDongLietKeDeuChayDuoc() {
            for (String state : new String[]{ContractWorkflow.DRAFT,
                    ContractWorkflow.AWAITING_PAYMENT, ContractWorkflow.ISSUED,
                    ContractWorkflow.SIGNED, ContractWorkflow.COMPLETED, ContractWorkflow.VOID}) {
                for (String action : ContractWorkflow.allowedActions(state)) {
                    Command cmd = java.util.Arrays.stream(Command.values())
                            .filter(c -> c.wire().equals(action))
                            .findFirst().orElseThrow();
                    // Nút hiện ra và lệnh chạy được không bao giờ lệch nhau.
                    assertThat(ContractWorkflow.allows(state, cmd)).isTrue();
                }
            }
        }

        @Test
        void draftChoPhepSuaChotBanVaHuy() {
            assertThat(ContractWorkflow.allowedActions(ContractWorkflow.DRAFT))
                    .containsExactly("update", "confirm-sale", "void");
        }

        @Test
        void completedKhongConHanhDongNao() {
            assertThat(ContractWorkflow.allowedActions(ContractWorkflow.COMPLETED)).isEmpty();
        }
    }

    @Nested
    @DisplayName("Cặp trạng thái chứng từ / tiến trình")
    class CapTrangThai {

        @Test
        @DisplayName("signed và completed đều là chứng từ đã ký")
        void signedVaCompletedDeuLaChungTuDaKy() {
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.SIGNED)).isEqualTo("signed");
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.COMPLETED)).isEqualTo("signed");
        }

        @Test
        @DisplayName("chờ thu và đã phát hành vẫn là chứng từ nháp — chưa ai ký")
        void chuaKyThiVanLaNhap() {
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.AWAITING_PAYMENT))
                    .isEqualTo("draft");
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.ISSUED))
                    .isEqualTo("draft");
        }

        @Test
        void voidAnhXaSangVoid() {
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.VOID)).isEqualTo("void");
        }
    }
    @Nested
    @DisplayName("Đợt C — Chờ kích hoạt / Đã chấm dứt (V35, QĐ10)")
    class DotC {

        @Test
        @DisplayName("COMPLETE chạy được từ awaiting_activation (thử kích hoạt lại)")
        void completeTuChoKichHoat() {
            assertThat(ContractWorkflow.next(ContractWorkflow.AWAITING_ACTIVATION, Command.COMPLETE))
                    .isEqualTo(ContractWorkflow.COMPLETED);
            assertThat(ContractWorkflow.allowedActions(ContractWorkflow.AWAITING_ACTIVATION))
                    .containsExactly("complete");
        }

        @Test
        @DisplayName("không huỷ, không sửa, không ký lại hợp đồng Chờ kích hoạt")
        void choKichHoatChiCoComplete() {
            for (Command c : Command.values()) {
                if (c == Command.COMPLETE) continue;
                assertThat(ContractWorkflow.allows(ContractWorkflow.AWAITING_ACTIVATION, c))
                        .as("lệnh %s", c.wire()).isFalse();
            }
        }

        @Test
        @DisplayName("hợp đồng đã chấm dứt là điểm dừng")
        void terminatedLaDiemDung() {
            for (Command c : Command.values()) {
                assertThat(ContractWorkflow.allows(ContractWorkflow.TERMINATED, c)).isFalse();
            }
            assertThat(ContractWorkflow.laDiemDung(ContractWorkflow.TERMINATED)).isTrue();
            assertThat(ContractWorkflow.laDiemDung(ContractWorkflow.VOID)).isTrue();
            assertThat(ContractWorkflow.laDiemDung(ContractWorkflow.COMPLETED)).isFalse();
        }

        @Test
        @DisplayName("cặp chứng từ khớp ck_contracts_workflow_pair của V35")
        void capChungTuV35() {
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.AWAITING_ACTIVATION))
                    .isEqualTo("signed");
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.TERMINATED))
                    .isEqualTo("terminated");
            assertThat(ContractWorkflow.documentStatusFor(ContractWorkflow.DRAFT)).isEqualTo("draft");
        }
    }
}
