package vn.vfl.crm.service.hoivien.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.TenantRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * P01 is read from configuration, and the point of the switch is that it fails closed.
 *
 * <p>Every case here is a way the settings can be wrong or half-finished. All of them must read
 * as "not configured", because the alternative — guessing a default — is how an operator
 * part-way through typing settings accidentally opens manual member creation.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("P01: manual member creation policy")
class MemberCreationPolicyProviderTest {

    private static final long TENANT = 1L;

    @Mock
    private TenantRepository tenantRepository;

    private MemberCreationPolicyProvider provider;

    @BeforeEach
    void setUp() {
        provider = new MemberCreationPolicyProvider(tenantRepository, new ObjectMapper());
    }

    private void settings(String json) {
        Tenant t = new Tenant();
        t.setId(TENANT);
        t.setSettings(json);
        when(tenantRepository.findById(any())).thenReturn(Optional.of(t));
    }

    // ── fails closed ────────────────────────────────────────────────────

    @Test
    @DisplayName("no tenant reads as unconfigured")
    void noTenant() {
        when(tenantRepository.findById(any())).thenReturn(Optional.empty());
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    @Test
    @DisplayName("null and blank settings read as unconfigured")
    void emptySettings() {
        settings(null);
        assertThat(provider.forTenant(TENANT)).isEmpty();
        settings("   ");
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    @Test
    @DisplayName("settings without the block read as unconfigured")
    void blockAbsent() {
        settings("{\"membership\":{\"freeze\":{\"configured\":true}}}");
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    @Test
    @DisplayName("configured must be explicitly true — omitted is not enough")
    void configuredOmitted() {
        // The dangerous shape: everything filled in except the flag that says "I mean it".
        settings("{\"member\":{\"manualCreation\":{\"allowed\":true,\"allowNewCustomer\":true}}}");
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    @Test
    @DisplayName("configured:false reads as unconfigured")
    void configuredFalse() {
        settings("{\"member\":{\"manualCreation\":{\"configured\":false,\"allowed\":true}}}");
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    @Test
    @DisplayName("unparseable settings read as unconfigured, not as an error")
    void unparseable() {
        settings("{ this is not json");
        assertThat(provider.forTenant(TENANT)).isEmpty();
    }

    // ── configured ──────────────────────────────────────────────────────

    @Test
    @DisplayName("configured and allowed: manual creation is open")
    void allowed() {
        settings("{\"member\":{\"manualCreation\":"
                + "{\"configured\":true,\"allowed\":true,\"allowNewCustomer\":true}}}");

        Optional<MemberCreationPolicy> policy = provider.forTenant(TENANT);

        assertThat(policy).isPresent();
        assertThat(policy.get().allowed()).isTrue();
        assertThat(policy.get().allowNewCustomer()).isTrue();
    }

    @Test
    @DisplayName("configured but allowed:false — present, and the caller must refuse")
    void configuredButClosed() {
        // Deliberately not the same as absent: this records that someone decided to close it,
        // which is worth keeping distinct from "nobody has decided yet".
        settings("{\"member\":{\"manualCreation\":{\"configured\":true,\"allowed\":false}}}");

        Optional<MemberCreationPolicy> policy = provider.forTenant(TENANT);

        assertThat(policy).isPresent();
        assertThat(policy.get().allowed()).isFalse();
    }

    @Test
    @DisplayName("allowNewCustomer defaults to false — the riskier half must be asked for")
    void newCustomerDefaultsClosed() {
        settings("{\"member\":{\"manualCreation\":{\"configured\":true,\"allowed\":true}}}");

        Optional<MemberCreationPolicy> policy = provider.forTenant(TENANT);

        assertThat(policy).isPresent();
        assertThat(policy.get().allowed()).isTrue();
        // Creating a customer along the way is what produced duplicate people before BE-03, so
        // turning member creation on must not turn customer creation on with it.
        assertThat(policy.get().allowNewCustomer()).isFalse();
    }
}
