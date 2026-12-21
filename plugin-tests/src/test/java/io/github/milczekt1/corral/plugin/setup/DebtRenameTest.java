package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DebtRenameTest {

    @SuppressWarnings("unchecked")
    private static Optional<String> chain(Map<String, String> classRenames) {
        return (Optional<String>) SetupProgram.call("DebtRename", "chain", new Class<?>[] {Map.class}, classRenames);
    }

    @Test
    void separateRenamesAreNoChain() {
        assertThat(chain(Map.of("com.a.Foo", "com.a.FooTest", "com.a.Bar", "com.b.Bar"))).isEmpty();
    }

    @Test
    void aRenameIntoAnotherRenamedClassIsAChain() {
        assertThat(chain(Map.of("com.a.A", "com.a.B", "com.a.B", "com.a.C")))
                .contains("com.a.A -> com.a.B and com.a.B -> com.a.C");
    }

    @Test
    void aSwapIsAChain() {
        assertThat(chain(Map.of("com.a.A", "com.a.B", "com.a.B", "com.a.A"))).isPresent();
    }
}
