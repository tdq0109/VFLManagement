package vn.vfl.crm.dto.sales;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The contract form's body must read with the Jackson 3 mapper that HTTP bodies use. */
class CreateOrderRequestJsonTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    @DisplayName("the body the 'Bán thêm gói' form sends (manual discount, gift sessions, seller) is readable")
    void formBodyReads() {
        String json = """
                {"branchId":3,"customerId":1,"channel":"contract","contractType":"new",
                 "items":[{"productVersionId":66,"quantity":1,"saleType":"new","bonusSessions":1,
                           "requestedStartAt":"2026-12-14T17:00:00.000Z"}],
                 "discountSource":"manual","manualAmount":"400000","manualReason":"test",
                 "quoteDigest":"10f7f2f97ae4661fa711068794cb6c7d6c2e5249a389335ed16d996969950349",
                 "saleBanIds":["14"]}
                """;
        CreateOrderRequest req;
        try {
            req = mapper.readValue(json, CreateOrderRequest.class);
        } catch (Exception e) {
            throw new AssertionError("unreadable: " + e.getMessage(), e);
        }
        assertThat(req.getItems()).singleElement().satisfies(i -> assertThat(i.getBonusSessions()).isEqualTo(1));
        assertThat(req.isImportFromSheet()).isFalse();
    }

    @Test
    @DisplayName("importFromSheet cannot be set from JSON")
    void importFlagIgnored() {
        CreateOrderRequest req = mapper.readValue("{\"branchId\":3,\"importFromSheet\":true}", CreateOrderRequest.class);
        assertThat(req.isImportFromSheet()).isFalse();
    }
}
