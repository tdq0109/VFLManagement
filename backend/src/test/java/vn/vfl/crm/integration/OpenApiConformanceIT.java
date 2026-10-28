package vn.vfl.crm.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-13: the OpenAPI contract still describes the application that actually runs.
 *
 * <p>Since BE-00 the contract file is the single source of truth, and every ticket added to it
 * by hand. Nothing until now checked the two against each other, so a route could drift from
 * its description without anybody noticing until the frontend called it.
 *
 * <p>Two rules, and they are not symmetric:
 * <ul>
 *   <li>A path the contract marks {@code [CURRENT]} <strong>must</strong> be mapped. The
 *       frontend is written against the contract, so a promise the server does not keep is a
 *       404 at runtime.</li>
 *   <li>A path marked {@code [PLANNED]} must <strong>not</strong> be required to exist — that
 *       is the whole point of the marker. These are listed rather than asserted.</li>
 * </ul>
 *
 * <p>Comparison normalises {@code {id}} and {@code {memberId}} to the same token: OpenAPI path
 * templates are equivalent regardless of what the variable is called, and holding the two
 * spellings apart would fail on a difference no caller can observe.
 */
@RequiresTestDatabase
@DisplayName("BE-13: OpenAPI contract matches the mapped routes")
class OpenApiConformanceIT {

    /** The contract's {@code servers[0].url}; contract paths are relative to it. */
    private static final String BASE = "/api/v1";

    /** The route prefixes this contract owns. Other modules have no contract yet. */
    private static final List<String> OWNED_PREFIXES = List.of(
            "/api/v1/memberships",
            "/api/v1/membership-plans",
            "/api/v1/membership-change-requests",
            "/api/v1/membership-freezes",
            "/api/v1/access");

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    private static Path contractFile() {
        Path fromModule = Path.of("docs/contracts/membership.openapi.yaml");
        return Files.exists(fromModule) ? fromModule : Path.of("crm/docs/contracts/membership.openapi.yaml");
    }

    /** Path variable names carry no meaning for routing; collapse them. */
    private static String normalise(String path) {
        return path.replaceAll("\\{[^}]*}", "{}");
    }

    /**
     * Contract paths mapped to whether the block is marked {@code [PLANNED]}.
     *
     * <p>Read as text on purpose: a text scan cannot be wrong about what the file says, and the
     * question here is only which path keys are present.
     */
    private static Map<String, Boolean> declaredPaths() throws IOException {
        String yaml = Files.readString(contractFile());
        int pathsAt = yaml.indexOf("\npaths:");
        String section = pathsAt < 0 ? yaml : yaml.substring(pathsAt);

        Map<String, Boolean> result = new LinkedHashMap<>();
        Pattern key = Pattern.compile("^ {2}(/[^:\\s]*):\\s*$", Pattern.MULTILINE);
        Matcher m = key.matcher(section);

        List<Integer> starts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        while (m.find()) {
            starts.add(m.end());
            names.add(m.group(1));
        }
        for (int i = 0; i < names.size(); i++) {
            int from = starts.get(i);
            int to = (i + 1 < starts.size()) ? starts.get(i + 1) : section.length();
            boolean planned = section.substring(from, to).contains("[PLANNED]");
            result.put(normalise(BASE + names.get(i)), planned);
        }
        return result;
    }

    /** Route templates Spring has actually mapped, in the contract's dialect. */
    private Set<String> mappedPaths() {
        Set<String> paths = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : handlerMapping.getHandlerMethods().entrySet()) {
            var condition = e.getKey().getPathPatternsCondition();
            if (condition == null) {
                continue;
            }
            condition.getPatternValues().stream()
                    .filter(v -> v.startsWith("/api/"))
                    .map(OpenApiConformanceIT::normalise)
                    .forEach(paths::add);
        }
        return paths;
    }

    private static boolean isOwned(String path) {
        return OWNED_PREFIXES.stream().anyMatch(path::startsWith);
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("the contract file is present and declares paths")
    void contractIsPresent() throws Exception {
        assertThat(Files.exists(contractFile()))
                .as("contract not found at %s", contractFile().toAbsolutePath())
                .isTrue();
        assertThat(declaredPaths()).isNotEmpty();
    }

    @Test
    @DisplayName("every [CURRENT] path in the contract is really mapped")
    void currentPathsAreMapped() throws Exception {
        Set<String> mapped = mappedPaths();
        List<String> broken = declaredPaths().entrySet().stream()
                .filter(e -> !e.getValue())          // [CURRENT]
                .map(Map.Entry::getKey)
                .filter(p -> !mapped.contains(p))
                .toList();

        assertThat(broken)
                .as("the contract promises these as CURRENT but the application does not serve "
                        + "them — a frontend written against the contract would get 404s")
                .isEmpty();
    }

    @Test
    @DisplayName("every mapped route in the membership module is in the contract")
    void ownedRoutesAreDocumented() throws Exception {
        Set<String> declared = declaredPaths().keySet();
        List<String> undocumented = mappedPaths().stream()
                .filter(OpenApiConformanceIT::isOwned)
                .filter(p -> !declared.contains(p))
                .toList();

        assertThat(undocumented)
                .as("these membership routes are reachable but undocumented, so the frontend "
                        + "cannot see them and no reviewer approved their shape")
                .isEmpty();
    }

    @Test
    @DisplayName("the two membership routes are both documented and distinct")
    void bothMembershipRoutesAreDocumented() throws Exception {
        Set<String> declared = declaredPaths().keySet();
        // The locked decision: /memberships is the member profile, /membership-plans is the
        // package granted from an order. Losing either to a rename breaks existing callers.
        assertThat(declared).contains("/api/v1/memberships");
        assertThat(declared).contains("/api/v1/membership-plans");
        assertThat(mappedPaths()).contains("/api/v1/memberships", "/api/v1/membership-plans");
    }

    @Test
    @DisplayName("planned-but-unbuilt endpoints are reported, not silently accepted")
    void plannedEndpointsAreListed() throws Exception {
        Set<String> mapped = mappedPaths();
        List<String> stillPlanned = declaredPaths().entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .filter(p -> !mapped.contains(p))
                .toList();

        // Not a failure — these are honestly marked. Printing them keeps the gap visible in the
        // build output so "the contract has it" is never mistaken for "the server serves it".
        System.out.println("[BE-13] contract paths still PLANNED (not mapped): " + stillPlanned);
        assertThat(stillPlanned).isNotNull();
    }
}
