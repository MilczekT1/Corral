package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class SeedIT {

    private static final String STORE_DIR = "archunit_store";
    private static final String STORE = STORE_DIR + "/stored.rules";

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result seed(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString());
    }

    @Test
    void seedsEveryModuleOnMaven() {
        Path repo = FixtureRepo.copy("maven-shared");

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(repo.resolve("core").resolve(STORE)).isRegularFile();
        assertThat(repo.resolve("app").resolve(STORE)).isRegularFile();
        assertThat(result.lines()).contains(
                "frozen: core corral.logging.no-system-out=1",
                "frozen: core corral.java.no-bigdecimal-double-constructor=1",
                "frozen: app corral.test.no-thread-sleep=1");
        assertThat(result.lines()).anyMatch(line -> line.matches("store: core core/" + STORE_DIR + " \\(\\d+ rules\\)"));
        assertThat(result.lines()).anyMatch(line -> line.matches("store: app app/" + STORE_DIR + " \\(\\d+ rules\\)"));
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
        assertThat(FixtureRepo.gitStatus(repo)).doesNotContain("archunit.properties");
    }

    @Test
    @Tag("gradle")
    void seedsEveryModuleOnGradle() {
        Path repo = FixtureRepo.copy("gradle-kts-per-module");

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(repo.resolve("core").resolve(STORE)).isRegularFile();
        assertThat(repo.resolve("app").resolve(STORE)).isRegularFile();
        assertThat(result.lines()).contains(
                "frozen: :core corral.logging.no-system-out=1",
                "frozen: :app corral.test.no-thread-sleep=1");
    }

    @Test
    void seedReportsARuleThatCannotRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path rules = repo.resolve("architecture-rules/src/main/java/com/acme/architecture/ArchitectureRules.java");
        FixtureRepo.edit(rules, source -> source
                .replace("import com.tngtech.archunit.junit.ArchTests;\n", "import com.tngtech.archunit.junit.ArchTests;\n"
                        + "import io.github.milczekt1.corral.rules.spring.configurationpropertiesmustuseprojectprefix.ConfigurationPropertiesMustUseProjectPrefixRule;\n")
                .replace("    private ArchitectureRules() {", "    @ArchTest\n    public static final ArchTests prefix ="
                        + " ArchTests.in(ConfigurationPropertiesMustUseProjectPrefixRule.class);\n\n"
                        + "    private ArchitectureRules() {"));
        FixtureRepo.commit(repo);

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.output()).contains("corral.property-prefix");
    }

    @Test
    void seedFailsWhenAWiredRuleHasNoStoreEntry() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path store = repo.resolve("core").resolve(STORE).getParent();
        FixtureRepo.write(store.resolve("stored.rules"), "corral.logging.no-system-out=0.txt\n");
        FixtureRepo.write(store.resolve("0.txt"), "");
        FixtureRepo.edit(repo.resolve("core/src/test/resources/archunit.properties"),
                properties -> properties + "freeze.store.default.allowStoreUpdate=false\n");
        FixtureRepo.commit(repo);

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("missing: core corral.java."));
    }

    @Test
    void seedSaysWhenItCouldNotSeeAStoreBeforeTheRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/src/test/resources/archunit.properties"), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=target/team-store"));
        FixtureRepo.commit(repo);

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("unscanned: core core/target/team-store (seed did not see it before the run,"
                + " so frozen: lists every entry with debt)");
    }

    @Test
    void seedFailsWhenAModuleTestDidNotRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("</project>", """
                  <build>
                    <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                          <skipTests>true</skipTests>
                        </configuration>
                      </plugin>
                    </plugins>
                  </build>
                </project>"""));
        FixtureRepo.commit(repo);

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).anyMatch(line -> line.startsWith("not-run: core com.acme.core.architecture.ArchitectureTest ("));
    }

    @Test
    void seedRefusesToRunBesideALeftoverDryRunTest() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.leftoverDryRunTest(repo, "core");

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("core/src/test/java/corralsetup/dryrun/CorralSetupDryRunTest.java")
                .contains("run clean");
        assertThat(repo.resolve("core").resolve(STORE)).doesNotExist();
    }

    @Test
    void seedFailsForAModuleWithoutAnArchitectureTest() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("app/src/test/java/com/acme/app/architecture/ArchitectureTest.java"));
        FixtureRepo.commit(repo);

        Result result = seed(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("no-test: app");
    }

    private static final String TEAM_RULE_ID = "acme.no-calculator-suffix";

    private static Path repoWithTeamRule(boolean wired) {
        Path repo = FixtureRepo.copy("maven-shared");
        Path directory = repo.resolve("architecture-rules/src/main/java/com/acme/architecture");
        FixtureRepo.write(directory.resolve("NoCalculatorSuffixRule.java"),
                TeamRule.source("com.acme.architecture", "NoCalculatorSuffixRule", TEAM_RULE_ID,
                        "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")"));
        if (wired) {
            FixtureRepo.edit(directory.resolve("ArchitectureRules.java"), source -> source.replace(
                    "    private ArchitectureRules() {", "    @ArchTest\n    public static final ArchTests calculators ="
                            + " ArchTests.in(NoCalculatorSuffixRule.class);\n\n    private ArchitectureRules() {"));
        }
        FixtureRepo.commit(repo);
        return repo;
    }

    @Test
    void seedConfirmsATeamRuleInEveryWiringModule() {
        Path repo = repoWithTeamRule(true);

        Result result = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString(), "--rule-id", TEAM_RULE_ID);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("rule: core " + TEAM_RULE_ID + "=1", "rule: app " + TEAM_RULE_ID + "=0");
    }

    @Test
    void seedReportsATeamRuleInAModuleThatShouldNotWireIt() {
        Path repo = repoWithTeamRule(true);

        Result result = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString(), "--rule-id", TEAM_RULE_ID,
                "--modules", "core");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("unexpected: app " + TEAM_RULE_ID);
    }

    @Test
    void seedReportsATeamRuleThatNoModuleRecorded() {
        Path repo = repoWithTeamRule(false);

        Result result = SetupProgram.runProcess(repo, Map.of(), "seed", repo.toString(), "--rule-id", TEAM_RULE_ID,
                "--modules", "core");

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains("missing: core " + TEAM_RULE_ID);
    }
}
