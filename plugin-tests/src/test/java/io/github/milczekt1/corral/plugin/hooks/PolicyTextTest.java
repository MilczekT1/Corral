package io.github.milczekt1.corral.plugin.hooks;

import static io.github.milczekt1.corral.plugin.hooks.HookProgram.constant;
import static io.github.milczekt1.corral.plugin.hooks.HookProgram.type;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.format.AntiFixPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;

class PolicyTextTest {

    @Test
    void everyQuotedClauseIsInAntiFixPolicy() {
        List<?> quoted = (List<?>) constant(type("CommitCheck"), "POLICY_CLAUSES");

        assertThat(quoted).hasSize(5);
        quoted.forEach(clause -> assertThat(AntiFixPolicy.clauses()).contains((String) clause));
    }
}
