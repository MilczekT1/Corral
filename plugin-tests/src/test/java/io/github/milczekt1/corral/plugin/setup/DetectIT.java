package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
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
    @Tag("gradle")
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

    private static String stopLine(Result result) {
        return result.lines().stream().filter(line -> line.startsWith("STOP:")).findFirst()
                .orElseThrow(() -> new AssertionError("no STOP line in:\n" + result.output()));
    }

    private static void addTestDependency(Path repo, String dependency) {
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("  </dependencies>", dependency + "  </dependencies>"));
    }

    @Test
    void ignorePatternsFileStops() {
        Result result = detect(FixtureRepo.copy("maven-ignore-patterns"));

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("archunit_ignore_patterns.txt").contains("person")
                .contains("corral.ignore-patterns.fail=false");
    }

    @Test
    void javaBelow17Stops() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.edit(repo.resolve("pom.xml"),
                pom -> pom.replace("<maven.compiler.release>17<", "<maven.compiler.release>11<"));

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("Java 11");
    }

    @Test
    void archUnitBelow15Stops() {
        Path repo = FixtureRepo.copy("maven-single");
        addTestDependency(repo, """
                    <dependency>
                      <groupId>com.tngtech.archunit</groupId>
                      <artifactId>archunit-junit5</artifactId>
                      <version>1.4.0</version>
                      <scope>test</scope>
                    </dependency>
                """);

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("1.4.0");
    }

    @Test
    void junit4OnlyStops() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom
                .replace("<groupId>org.junit.jupiter</groupId>", "<groupId>junit</groupId>")
                .replace("<artifactId>junit-jupiter</artifactId>", "<artifactId>junit</artifactId>")
                .replace("<version>5.11.3</version>", "<version>4.13.2</version>"));
        FixtureRepo.write(repo.resolve("src/test/java/com/acme/shop/CartTest.java"), """
                package com.acme.shop;

                import static org.junit.Assert.assertEquals;

                import java.math.BigDecimal;
                import org.junit.Test;

                public class CartTest {

                    @Test
                    public void addsUpThePrices() {
                        Cart cart = new Cart();
                        cart.add(BigDecimal.ONE);
                        assertEquals(BigDecimal.ONE, cart.total());
                    }
                }
                """);

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("JUnit Platform");
    }

    @Test
    void junit4OnlyModuleBesideAJupiterModuleStops() {
        Path repo = FixtureRepo.copy("maven-multi-spring-boot");
        String starterTest = """
                  <dependencies>
                    <dependency>
                      <groupId>org.springframework.boot</groupId>
                      <artifactId>spring-boot-starter-test</artifactId>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>
                """;
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("\n" + starterTest, ""));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).doesNotContain("spring-boot-starter-test");
        FixtureRepo.edit(repo.resolve("app/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>org.springframework.boot</groupId>
                      <artifactId>spring-boot-starter-test</artifactId>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>"""));
        FixtureRepo.edit(repo.resolve("core/pom.xml"), pom -> pom.replace("  </dependencies>", """
                    <dependency>
                      <groupId>junit</groupId>
                      <artifactId>junit</artifactId>
                      <version>4.13.2</version>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>"""));
        assertThat(FixtureRepo.read(repo.resolve("core/pom.xml"))).contains("<artifactId>junit</artifactId>");
        FixtureRepo.write(repo.resolve("core/src/test/java/com/acme/orders/core/OrderTest.java"), """
                package com.acme.orders.core;

                import static org.junit.Assert.assertEquals;

                import java.math.BigDecimal;
                import org.junit.Test;

                public class OrderTest {

                    @Test
                    public void keepsItsTotal() {
                        assertEquals(BigDecimal.TEN, new Order("1", BigDecimal.TEN).total());
                    }
                }
                """);

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(moduleLine(result, "core")).contains("tests=yes").contains("junit-platform=no");
        assertThat(moduleLine(result, "app")).contains("junit-platform=yes");
        assertThat(result.lines()).filteredOn(line -> line.startsWith("STOP:")).as(result.output())
                .singleElement().asString().contains("module core ").contains("junit-vintage-engine");
    }

    @Test
    void jupiterApiAloneRunsOnThePlatform() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.edit(repo.resolve("pom.xml"),
                pom -> pom.replace("<artifactId>junit-jupiter</artifactId>", "<artifactId>junit-jupiter-api</artifactId>"));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("junit-jupiter-api");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(moduleLine(result, ".")).contains("junit-platform=yes");
        assertThat(result.lines()).noneMatch(line -> line.startsWith("STOP:"));
    }

    @Test
    void leftoverDryRunTestStops() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path leftover = FixtureRepo.leftoverDryRunTest(repo, "core");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("core/src/test/java/corralsetup/dryrun/CorralSetupDryRunTest.java")
                .contains("run clean");
        assertThat(result.lines()).doesNotContain("mode: audit");
        assertThat(leftover).exists();
    }

    @Test
    void olderCorralGetsANote() {
        Path repo = FixtureRepo.copy("maven-shared");
        Path pom = repo.resolve("architecture-rules/pom.xml");
        FixtureRepo.edit(pom, text -> text.replace("<version>" + VERSION + "</version>", "<version>0.6.1</version>"));
        assertThat(FixtureRepo.read(pom)).contains("<version>0.6.1</version>").doesNotContain(VERSION);

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("NOTE: module core: Corral 0.6.1 is older than this plugin's " + VERSION
                + "; upgrade first.");
    }

    @Test
    void uncompilableTestsStop() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.write(repo.resolve("src/test/java/Broken.java"), "class Broken {\n");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("the project does not build up to test-compile (the build exited 1)");
        assertThat(result.lines()).anyMatch(line -> line.contains("Broken.java"));
    }

    @Test
    void twoBuildToolsStop() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.write(repo.resolve("settings.gradle"), "rootProject.name = 'shop'\n");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("--build");
    }

    @Test
    void existingArchUnitStoreIsReported() {
        Result result = detect(FixtureRepo.copy("maven-existing-store"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).anyMatch(line -> line.startsWith("existing: ")
                && line.contains("src/test/resources/archunit_store") && line.contains("rules=1"));
        assertThat(result.lines()).anyMatch(line -> line.startsWith("existing: ")
                && line.contains("src/test/java/com/acme/legacy/LegacyArchitectureTest.java"));
        assertThat(result.lines()).contains("mode: setup");
    }

    @Test
    void afterStateIsAuditMode() {
        Result result = detect(FixtureRepo.copy("maven-shared"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("mode: audit",
                "corral-tests: core com.acme.core.architecture.ArchitectureTest");
    }

    @Test
    @Tag("gradle")
    void moduleWithoutTestsGetsANote() {
        Result result = detect(FixtureRepo.copy("gradle-kts-multi"));

        assertThat(result.lines()).anyMatch(line -> line.startsWith("NOTE:") && line.contains(":core")
                && line.contains("gets the JUnit Platform test dependencies the other modules use"));
    }

    @Test
    @Tag("gradle")
    void integrationTestSourceSetIsUnchecked() {
        Result result = detect(FixtureRepo.copy("gradle-kts-multi"));

        assertThat(result.lines()).anyMatch(line -> line.startsWith("UNCHECKED:") && line.contains(":app")
                && line.contains("integrationTest"));
    }

    @Test
    void githubActionsWithoutStoreDiff() {
        Result result = detect(FixtureRepo.copy("maven-single"));

        assertThat(result.lines()).contains("ci: github-actions .github/workflows/build.yml build=yes store-diff=no");
    }

    @Test
    @Tag("gradle")
    void groovyDslIsRecognised() {
        Result result = detect(FixtureRepo.copy("gradle-groovy-single"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.lines()).contains("build: gradle ./gradlew groovy-dsl");
    }

    @Test
    void springBootMultiModuleHasNoStop() {
        Result result = detect(FixtureRepo.copy("maven-multi-spring-boot"));

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(moduleLine(result, "core")).contains("base-package=com.acme.orders.core");
        assertThat(moduleLine(result, "app")).contains("base-package=com.acme.orders.app");
        assertThat(result.lines()).noneMatch(line -> line.startsWith("STOP:"));
    }

    @Test
    void surefire353FromTheSpringBootParentStops() {
        Path repo = FixtureRepo.copy("maven-multi-spring-boot");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("<version>3.5.10</version>", "<version>3.5.0</version>"));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("<version>3.5.0</version>").doesNotContain("surefire");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(result.lines()).filteredOn(line -> line.startsWith("STOP:")).as(result.output())
                .singleElement().asString().contains("maven-surefire-plugin 3.5.3")
                .contains("the tests of modules core, app.").contains("a violation would pass the build")
                .contains("upgrade maven-surefire-plugin to 3.5.4 or later").endsWith("run detect again.");
    }

    @Test
    void surefire353InASingleModuleStops() {
        Path repo = FixtureRepo.copy("maven-single");
        FixtureRepo.edit(repo.resolve("pom.xml"), pom -> pom.replace("<version>3.6.0</version>", "<version>3.5.3</version>"));
        assertThat(FixtureRepo.read(repo.resolve("pom.xml"))).contains("<version>3.5.3</version>");

        Result result = detect(repo);

        assertThat(result.exitCode()).as(result.output()).isEqualTo(3);
        assertThat(stopLine(result)).contains("maven-surefire-plugin 3.5.3").contains("the tests of module .");
    }

    @Test
    void everyFixtureRunsFromAPathWithASpace() {
        for (String fixture : List.of("maven-single", "gradle-kts-multi", "maven-shared")) {
            assertThat(FixtureRepo.copy(fixture).toString()).as(fixture).contains(" ");
        }
    }
}
