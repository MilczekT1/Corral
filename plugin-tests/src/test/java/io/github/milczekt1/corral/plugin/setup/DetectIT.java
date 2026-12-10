package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DetectIT {

    private static final String VERSION = System.getProperty("corral.version");

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result detect(Path repo) {
        return SetupProgram.runProcess(repo, Map.of(), "detect", repo.toString());
    }

    private static String moduleLine(Result result, String module) {
        return result.lines().stream().filter(line -> line.startsWith("module: " + module + " ")).findFirst()
                .orElseThrow(() -> new AssertionError("no module line for " + module + " in:\n" + result.output()));
    }

    @Test
    void mavenSingleModuleFacts() {
        Result result = detect(FixtureRepo.copy("maven-single"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "build: maven ./mvnw",
                "module: . code=yes tests=yes rules-module=no java=17 junit-platform=yes archunit=- corral=-"
                        + " base-package=com.acme.shop",
                "base-package: com.acme.shop");
        assertThat(result.lines()).anyMatch(line -> line.startsWith("log: "));
    }

    @Test
    void gradleKotlinMultiModuleFacts() {
        Result result = detect(FixtureRepo.copy("gradle-kts-multi"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains(
                "build: gradle ./gradlew kotlin-dsl",
                "module: : code=no tests=no rules-module=no java=- junit-platform=no archunit=- corral=- base-package=-",
                "module: :core code=yes tests=no rules-module=no java=17 junit-platform=yes archunit=- corral=-"
                        + " base-package=com.acme.core",
                "module: :app code=yes tests=yes rules-module=no java=17 junit-platform=yes archunit=- corral=-"
                        + " base-package=com.acme.app",
                "base-package: com.acme");
    }

    @Test
    void afterStateHasCorralInEveryModule() {
        Result result = detect(FixtureRepo.copy("maven-shared"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(moduleLine(result, "core")).contains("corral=" + VERSION);
        assertThat(moduleLine(result, "app")).contains("corral=" + VERSION);
        assertThat(moduleLine(result, "architecture-rules")).contains("rules-module=yes");
    }

    @Test
    void everyFixtureRunsFromAPathWithASpace() {
        for (String fixture : List.of("maven-single", "gradle-kts-multi", "maven-shared")) {
            assertThat(FixtureRepo.copy(fixture).toString()).as(fixture).contains(" ");
        }
    }
}
