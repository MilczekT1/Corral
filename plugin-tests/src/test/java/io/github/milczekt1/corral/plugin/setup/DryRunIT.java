package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DryRunIT {

    private static final Set<String> UNSCANNED = Set.of(".git", ".gradle");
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
    void dryRunLeavesNothingBehind() {
        for (Run run : List.of(maven(), gradle())) {
            assertNothingBehind(run.repo());
        }
    }

    private static void assertNothingBehind(Path repo) {
        assertThat(markedFiles(repo)).as(repo.toString()).isEmpty();
        assertThat(directoriesNamed(repo, "corral-setup-dry-run")).as(repo.toString()).isEmpty();
        assertThat(directoriesNamed(repo, "corralsetup")).as(repo.toString()).isEmpty();
        assertThat(FixtureRepo.gitStatus(repo)).as(repo.toString()).isEmpty();
    }

    private static List<Path> markedFiles(Path repo) {
        String marker = "// corral-setup:" + "temporary.";
        return scanned(repo).filter(Files::isRegularFile).filter(file -> read(file).contains(marker)).toList();
    }

    private static List<Path> directoriesNamed(Path repo, String name) {
        return scanned(repo).filter(Files::isDirectory).filter(dir -> dir.getFileName().toString().equals(name)).toList();
    }

    private static Stream<Path> scanned(Path repo) {
        try (Stream<Path> paths = Files.walk(repo)) {
            return paths.filter(path -> {
                for (Path part : repo.relativize(path)) {
                    if (UNSCANNED.contains(part.toString())) {
                        return false;
                    }
                }
                return true;
            }).toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
