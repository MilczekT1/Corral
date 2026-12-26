package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class RenameTextTest {

    private static final Class<?>[] REWRITE = {String.class, String.class, String.class};

    @SuppressWarnings("unchecked")
    private static Optional<String> shapeProblem(String id) {
        return (Optional<String>) SetupProgram.call("RuleIds", "shapeProblem", new Class<?>[] {String.class}, id);
    }

    private static String storedRules(String text, String from, String to) {
        return (String) SetupProgram.call("RenameText", "storedRules", REWRITE, text, from, to);
    }

    private static String exclusions(String text, String from, String to) {
        return (String) SetupProgram.call("RenameText", "exclusions", REWRITE, text, from, to);
    }

    @Test
    void shapeAcceptsATeamId() {
        assertThat(shapeProblem("acme.logging.no-stdout")).isEmpty();
    }

    @Test
    void shapeRejectsUpperCaseLengthAndDepth() {
        String tooLong = "acme." + "a".repeat(68);
        assertThat(tooLong).hasSize(73);
        assertThat(shapeProblem("Acme.x")).hasValueSatisfying(problem -> assertThat(problem).contains("'Acme.x'"));
        assertThat(shapeProblem(tooLong)).hasValueSatisfying(problem -> assertThat(problem)
                .contains("'" + tooLong + "'").contains("73 characters").contains("72"));
        assertThat(shapeProblem("a.b.c.d.e")).hasValueSatisfying(problem -> assertThat(problem)
                .contains("'a.b.c.d.e'").contains("5 segments").contains("4"));
    }

    @Test
    void storedRulesMovesOnlyTheExactKey() {
        assertThat(storedRules("acme.a=acme.a\nacme.a-b=acme.a-b\nacme.a.b=x\n", "acme.a", "acme.z"))
                .isEqualTo("acme.z=acme.z\nacme.a-b=acme.a-b\nacme.a.b=x\n");
    }

    @Test
    void storedRulesKeepsAUuidFileName() {
        assertThat(storedRules("acme.a=0b1c-uuid\n", "acme.a", "acme.z")).isEqualTo("acme.z=0b1c-uuid\n");
    }

    @Test
    void storedRulesKeepsCrlfAndComments() {
        assertThat(storedRules("#c\r\nacme.a=acme.a\r\n", "acme.a", "acme.z")).isEqualTo("#c\r\nacme.z=acme.z\r\n");
    }

    @Test
    void exclusionsMoveTheKeyAndKeepTheReason() {
        assertThat(exclusions("corral.exclude.acme.a=We ship a CLI.\ncorral.exclude.acme.a-b=x\n", "acme.a", "acme.z"))
                .isEqualTo("corral.exclude.acme.z=We ship a CLI.\ncorral.exclude.acme.a-b=x\n");
    }

    @Test
    void exclusionsKeepAByteOrderMark() {
        assertThat(exclusions("\uFEFFcorral.exclude.acme.a=x\n", "acme.a", "acme.z"))
                .isEqualTo("\uFEFFcorral.exclude.acme.z=x\n");
    }
}
