package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FilesCheckTest {

    private static final String RULES = "architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java";

    private static Result check(Path repo, String lines) {
        return SetupProgram.run("check", repo.toString(), "--only", lines);
    }


    @Test
    void afterStatePassesEveryLineThatNeedsNoBuild() {
        Result result = check(FixtureRepo.copy("maven-shared"), "1,3,8,9,11");

        assertThat(result.output()).doesNotContain("FAIL").doesNotContain("UNVERIFIED");
        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).last().isEqualTo("result: 0 failed, 0 unverified, 5 passed");
    }

    @Test
    void unknownCorralKeyFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.typo=x\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(result.details("[3]")).contains("corral.typo");
    }

    @Test
    void exclusionWithoutReasonFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"),
                "corral.exclude.corral.test.class-names-must-end-with-test-or-it=\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(result.details("[3]")).contains("corral.exclude.");
    }

    @Test
    void prefixRuleWithoutPrefixFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(result.details("[3]")).contains("corral.property-prefix");
    }

    @Test
    void validPrefixPassesLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);
        for (String module : new String[] {"core", "app"}) {
            FixtureRepo.write(repo.resolve(module).resolve("src/test/resources/corral.properties"),
                    "corral.property-prefix=acme.shop\ncorral.base-package=com.acme\n");
        }

        assertThat(check(repo, "3").output()).contains("[3] PASS");
    }

    @Test
    void invalidPrefixFailsLine3() {
        Path repo = FixtureRepo.copy("maven-shared");
        wirePrefixRule(repo);
        FixtureRepo.write(repo.resolve("core/src/test/resources/corral.properties"), "corral.property-prefix=Acme\n");

        Result result = check(repo, "3");

        assertThat(result.output()).contains("[3] FAIL");
        assertThat(result.details("[3]")).contains("core").contains("corral.property-prefix");
    }

    private static void wirePrefixRule(Path repo) {
        FixtureRepo.edit(repo.resolve(RULES), text -> text
                .replace("import io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup;",
                        "import io.github.milczekt1.corral.groups.JavaCorrectnessRulesGroup;\n"
                                + "import io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix."
                                + "ConfigurationPropertiesMustUseProjectPrefixRule;")
                .replace("    private ArchitectureRules",
                        "    @ArchTest\n    public static final ArchTests prefix = "
                                + "ArchTests.in(ConfigurationPropertiesMustUseProjectPrefixRule.class);\n\n"
                                + "    private ArchitectureRules"));
    }

    @Test
    void ignorePatternsFileFailsLine8() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit_ignore_patterns.txt"), "foo\n");

        Result result = check(repo, "8");

        assertThat(result.output()).contains("[8] FAIL");
        assertThat(result.details("[8]")).contains("core/src/test/resources/archunit_ignore_patterns.txt");
    }

    @Test
    void markedFileFailsLine11() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path leftover = repo.resolve("core/src/main/java/corralsetup/canary/X.java");
        FixtureRepo.write(leftover, markerLine() + "\npackage corralsetup.canary;\n");

        Result result = check(repo, "11");

        assertThat(result.output()).contains("[11] FAIL");
        assertThat(result.details("[11]")).contains("core/src/main/java/corralsetup/canary/X.java");
    }

    private static String markerLine() {
        return "// corral-setup:" + "temporary. Setup deletes this file; delete it if you find it.";
    }
}
