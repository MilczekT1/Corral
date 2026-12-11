package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DryRunIT {

    private static final String ENTRY_LINE =
            "(group|standalone) \\S+( experimental)?( in \\S+)? (preselected|not-preselected) violations=.*";

    private static Run maven;
    private static Run gradle;

    private record Run(Path repo, Result result) {
    }

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result dryRun(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "dry-run", repo.toString());
    }

    private static synchronized Run maven() {
        if (maven == null) {
            Path repo = FixtureRepo.copy("maven-shared");
            maven = new Run(repo, dryRun(repo));
        }
        return maven;
    }

    private static synchronized Run gradle() {
        if (gradle == null) {
            Path repo = FixtureRepo.copy("gradle-kts-per-module");
            gradle = new Run(repo, dryRun(repo));
        }
        return gradle;
    }

    @Test
    void countsViolationsPerEntryOnMaven() {
        Result result = maven().result();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "group LoggingRulesGroup preselected violations=1 (core=1)",
                "group JavaCorrectnessRulesGroup preselected violations=1 (core=1)",
                "group TestingRulesGroup preselected violations=1 (app=1)",
                "group TestingJunitRulesGroup in TestingRulesGroup not-preselected violations=0",
                "group JacksonRulesGroup experimental not-preselected violations=0",
                "standalone ConfigurationPropertiesMustUseProjectPrefixRule not-preselected violations=unknown"
                        + " (needs corral.property-prefix)");
        assertThat(result.lines().get(result.lines().size() - 1)).startsWith("log: ");
    }

    @Test
    void printsOneLinePerCatalogEntryInCatalogOrder() {
        List<String> catalogNames = SetupProgram.run("catalog").lines().stream()
                .map(line -> line.split("\t")[1])
                .map(className -> className.substring(className.lastIndexOf('.') + 1))
                .toList();
        List<String> lines = maven().result().lines();

        List<String> entryLines = lines.subList(0, lines.size() - 1);
        assertThat(entryLines).allMatch(line -> line.matches(ENTRY_LINE));
        assertThat(entryLines.stream().map(line -> line.split(" ")[1]).toList()).isEqualTo(catalogNames);
    }

    @Test
    void countsViolationsOnGradle() {
        Result result = gradle().result();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "group LoggingRulesGroup preselected violations=1 (:core=1)",
                "group TestingRulesGroup preselected violations=1 (:app=1)");
    }

    @Test
    void springIsPreselectedWhenOnTheClasspath() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>org.springframework</groupId>
                      <artifactId>spring-context</artifactId>
                      <version>7.0.9</version>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>"""));
        FixtureRepo.commit(repo);

        Result result = dryRun(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).anyMatch(line -> line.startsWith("group SpringRulesGroup preselected "));
        assertThat(maven().result().lines()).anyMatch(line -> line.startsWith("group SpringRulesGroup not-preselected "));
        assertNothingBehind(repo);
    }

    @Test
    void aModuleWithoutAStoreLeavesEveryCountUnknown() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("app/pom.xml"), pom -> pom.replace("""
                    <dependency>
                      <groupId>com.acme</groupId>
                      <artifactId>architecture-rules</artifactId>
                      <version>${project.version}</version>
                      <scope>test</scope>
                    </dependency>
                """, ""));
        assertThat(FixtureRepo.read(repo.resolve("app/pom.xml"))).doesNotContain("architecture-rules");
        Files.delete(repo.resolve("app/src/test/java/com/acme/app/architecture/ArchitectureTest.java"));
        FixtureRepo.commit(repo);

        Result result = dryRun(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
        assertThat(result.lines()).contains(
                "group LoggingRulesGroup preselected violations=unknown (no store: app)",
                "group TestingJunitRulesGroup in TestingRulesGroup not-preselected violations=unknown (no store: app)",
                "standalone ConfigurationPropertiesMustUseProjectPrefixRule not-preselected violations=unknown"
                        + " (needs corral.property-prefix)");
        assertThat(result.lines()).filteredOn(line -> line.matches(ENTRY_LINE))
                .allMatch(line -> line.contains("violations=unknown ("));
        assertThat(result.lines()).anyMatch(line -> line.startsWith("no-store: app (")
                && line.contains("io.github.milczekt1:corral-rules is not on its test classpath")
                && line.contains("the build exited 1"));
        assertNothingBehind(repo);
    }

    @Test
    void dryRunRefusesToRunBesideALeftoverCanary() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path canary = repo.resolve("core/src/main/java/corralsetup/canary/CorralSetupCanaryLoggingRulesGroup.java");
        FixtureRepo.write(canary, FixtureRepo.markerLine() + "\npackage corralsetup.canary;\n\n"
                + "public final class CorralSetupCanaryLoggingRulesGroup {\n"
                + "    void run() {\n        System.out.println(\"x\");\n    }\n}\n");

        Result result = dryRun(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("core/src/main/java/corralsetup/canary/CorralSetupCanaryLoggingRulesGroup.java")
                .contains("run clean");
        assertThat(result.lines()).noneMatch(line -> line.matches(ENTRY_LINE));
    }

    @Test
    void dryRunLeavesNothingBehind() {
        for (Run run : List.of(maven(), gradle())) {
            assertThat(run.result().exitCode()).as(run.result().output()).isZero();
            assertThat(run.result().lines()).as(run.result().output()).anyMatch(line -> line.matches(ENTRY_LINE));
            assertNothingBehind(run.repo());
        }
    }

    private static void assertNothingBehind(Path repo) {
        assertThat(FixtureRepo.markedFiles(repo)).as(repo.toString()).isEmpty();
        assertThat(FixtureRepo.directoriesNamed(repo, "corral-setup-dry-run")).as(repo.toString()).isEmpty();
        assertThat(FixtureRepo.directoriesNamed(repo, "corralsetup")).as(repo.toString()).isEmpty();
        assertThat(FixtureRepo.gitStatus(repo)).as(repo.toString()).isEmpty();
    }
}
