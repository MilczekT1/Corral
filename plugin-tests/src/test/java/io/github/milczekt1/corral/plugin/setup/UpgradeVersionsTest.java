package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class UpgradeVersionsTest {

    private static Optional<String> refusal(Map<String, String> corralByModule, String pluginVersion) {
        return ((Optional<?>) SetupProgram.call("UpgradeVersions", "refusal", new Class<?>[] {Map.class, String.class},
                corralByModule, pluginVersion)).map(Object::toString);
    }

    @SuppressWarnings("unchecked")
    private static Set<String> from(Map<String, String> corralByModule, String pluginVersion) {
        return (Set<String>) SetupProgram.call("UpgradeVersions", "from", new Class<?>[] {Map.class, String.class},
                corralByModule, pluginVersion);
    }

    private static Optional<String> oldest(Set<String> versions) {
        return ((Optional<?>) SetupProgram.call("UpgradeVersions", "oldest", new Class<?>[] {Set.class}, versions))
                .map(Object::toString);
    }

    @Test
    void aTeamOnTheReleaseOfThePluginsSnapshotIsNewer() {
        assertThat(refusal(Map.of("core", "0.7.2"), "0.7.2-SNAPSHOT")).hasValueSatisfying(message -> assertThat(message)
                .contains("Corral 0.7.2 in core is newer than this plugin's 0.7.2-SNAPSHOT")
                .contains("claude plugin update corral@corral"));
    }

    @Test
    void aTeamOnThePluginsVersionIsAlreadyUpgraded() {
        assertThat(refusal(Map.of("core", "0.7.2-SNAPSHOT", "app", "0.7.2-SNAPSHOT"), "0.7.2-SNAPSHOT"))
                .hasValueSatisfying(message -> assertThat(message).contains("already on Corral 0.7.2-SNAPSHOT"));
    }

    @Test
    void aTeamBelowThePluginHasNoRefusal() {
        assertThat(refusal(Map.of("core", "0.5.0", "app", "0.7.2-SNAPSHOT"), "0.7.2-SNAPSHOT")).isEmpty();
    }

    @Test
    void mixedOldVersionsAreAllFromVersions() {
        assertThat(from(Map.of("core", "0.5.0", "app", "0.6.1", "web", "0.7.2-SNAPSHOT"), "0.7.2-SNAPSHOT"))
                .containsExactlyInAnyOrder("0.5.0", "0.6.1");
    }

    @Test
    void theOldestFromVersionComparesNumbersNotText() {
        assertThat(oldest(new TreeSet<>(Set.of("0.10.0", "0.9.1")))).hasValue("0.9.1");
    }
}
