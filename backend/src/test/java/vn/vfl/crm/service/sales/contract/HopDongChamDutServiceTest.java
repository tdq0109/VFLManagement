package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** CRM-12 / MEM-10 / G8 — hợp đồng Đã chấm dứt khi MỌI gói đã huỷ. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HopDongChamDutServiceTest {

    private static final Long TENANT = 1L;
    private static final Long ORDER = 700L;
    private static final Long CONTRACT = 600L;

    @Mock private ContractRepository contractRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private MembershipRepository membershipRepository;
    @Mock private AuditService auditService;

    @InjectMocks private HopDongChamDutService service;

    private Contract contract;

    @BeforeEach
    void setUp() {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        Order order = new Order();
        order.setId(ORDER);
        contract = Contract.builder().id(CONTRACT).tenant(tenant).order(order).contractNo("HD-00001")
                .status("signed").workflowStatus(ContractWorkflow.COMPLETED)
                .completedAt(OffsetDateTime.now().minusDays(10)).build();
        given(contractRepository.findByTenantIdAndOrderId(TENANT, ORDER)).willReturn(List.of(contract));
        given(contractRepository.khoaDeGhi(TENANT, CONTRACT)).willReturn(Optional.of(contract));
        OrderItem a = new OrderItem();
        a.setId(801L);
        OrderItem b = new OrderItem();
        b.setId(802L);
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(a, b));
    }

    private void goi(long itemId, String status) {
        Membership m = new Membership();
        m.setId(itemId + 1000);
        m.setStatus(status);
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(eq(TENANT), eq(itemId)))
                .willReturn(List.of(m));
    }

    @Test
    @DisplayName("mọi gói đã huỷ ⇒ terminated, giữ completed_at, ghi người và lý do")
    void moiGoiHuyThiChamDut() {
        goi(801L, "cancelled");
        goi(802L, "cancelled");
        OffsetDateTime daKichHoat = contract.getCompletedAt();

        assertThat(service.chamDutNeuMoiGoiDaHuy(TENANT, ORDER, 55L, "Khách huỷ")).isTrue();

        assertThat(contract.getWorkflowStatus()).isEqualTo(ContractWorkflow.TERMINATED);
        assertThat(contract.getStatus()).isEqualTo("terminated");
        assertThat(contract.getTerminatedAt()).isNotNull();
        assertThat(contract.getTerminatedBy()).isEqualTo(55L);
        assertThat(contract.getTerminationReason()).isEqualTo("Khách huỷ");
        assertThat(contract.getCompletedAt()).isEqualTo(daKichHoat);
    }

    @Test
    @DisplayName("G8: huỷ một gói trong combo KHÔNG chấm dứt hợp đồng")
    void comboHuyMotPhan() {
        goi(801L, "cancelled");
        goi(802L, "active");

        assertThat(service.chamDutNeuMoiGoiDaHuy(TENANT, ORDER, 55L, "x")).isFalse();
        assertThat(contract.getWorkflowStatus()).isEqualTo(ContractWorkflow.COMPLETED);
        verify(contractRepository, never()).save(any());
    }

    @Test
    @DisplayName("gọi lại khi đã chấm dứt ⇒ false, không ghi gì")
    void goiLaiIdempotent() {
        contract.setWorkflowStatus(ContractWorkflow.TERMINATED);
        contract.setStatus("terminated");

        assertThat(service.chamDutNeuMoiGoiDaHuy(TENANT, ORDER, 55L, "x")).isFalse();
        verify(contractRepository, never()).save(any());
    }

    @Test
    @DisplayName("hợp đồng chưa ký (issued) ⇒ không chấm dứt")
    void chuaKyKhongChamDut() {
        contract.setWorkflowStatus(ContractWorkflow.ISSUED);
        contract.setStatus("draft");
        goi(801L, "cancelled");
        goi(802L, "cancelled");

        assertThat(service.chamDutNeuMoiGoiDaHuy(TENANT, ORDER, 55L, "x")).isFalse();
    }

    @Test
    @DisplayName("không có gói nào ⇒ false")
    void khongCoGoi() {
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(eq(TENANT), anyLong()))
                .willReturn(List.of());

        assertThat(service.chamDutNeuMoiGoiDaHuy(TENANT, ORDER, 55L, "x")).isFalse();
    }
}
