package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FilesCheckIT {

    private static final String FORMAT = "io.github.milczekt1.corral.format.AgentFriendlyFailureDisplayFormat";
    private static final String ARCHUNIT = "src/test/resources/archunit.properties";
    private static final String WORKFLOW = ".github/workflows/build.yml";
    private static final String BUILD_STEP = "      - run: ./mvnw -B verify\n";

    @BeforeAll
    static void corralIsFreshlyInstalled() {
        FixtureRepo.assertFreshCorralInstalled();
    }

    private static Result check(Path repo, String lines) {
        return SetupProgram.run("check", repo.toString(), "--only", lines);
    }


    private static String storeDiffStep(String workflow) {
        int start = workflow.indexOf("      - name: Check the build left");
        return workflow.substring(start);
    }

    private static void append(Path file, String text) {
        FixtureRepo.edit(file, content -> content + text);
    }

    private static void deleteTree(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void afterStatePassesEveryLineWithoutTheArchitectureTests() {
        Result result = check(FixtureRepo.copy("maven-shared"), "1,2,3,7,8,9,10,11,12,13");

        assertThat(result.output()).doesNotContain("FAIL").doesNotContain("UNVERIFIED");
        assertThat(result.exitCode()).isZero();
        assertThat(result.lines()).last().isEqualTo("result: 0 failed, 0 unverified, 10 passed");
    }

    @Test
    void allowStoreCreationFalsePassesLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("core").resolve(ARCHUNIT), "freeze.store.default.allowStoreCreation=false\n");

        assertThat(check(repo, "2").output()).contains("[2] PASS");
    }

    @Test
    void storeTheBuildDoesNotReadFailsLine12() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/src/test/resources/archunit/frozen/stored.rules"),
                "corral.logging.no-system-out=corral.logging.no-system-out\n");

        Result result = check(repo, "12");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[12] FAIL");
        assertThat(result.details("[12]")).contains("core: core/src/test/resources/archunit/frozen holds a freeze store"
                + " (1 rules) that the build does not read; the module's store is core/archunit_store");
    }

    @Test
    void storeInABuildOutputPassesLine12() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/target/test-classes/archunit_store/stored.rules"), "x=y\n");

        assertThat(check(repo, "12").output()).contains("[12] PASS");
    }

    @Test
    void storeAnotherModuleReadsPassesLine12() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=../app/team-store"));
        FixtureRepo.write(repo.resolve("app/team-store/stored.rules"), "corral.logging.no-system-out=x\n");

        assertThat(check(repo, "12").output()).contains("[12] PASS");
    }

    @Test
    void storeAModuleWithoutAClasspathMayReadLeavesLine12Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("core/team-store/stored.rules"), "corral.logging.no-system-out=x\n");
        FixtureRepo.write(repo.resolve("app/src/test/java/com/acme/app/Broken.java"), "class Broken {\n");

        Result result = check(repo, "12");

        assertThat(result.output()).contains("[12] UNVERIFIED");
        assertThat(result.details("[12]")).contains("core: core/team-store holds a freeze store that core does not"
                + " read, and setup cannot tell whether another module does: app: the build did not report its test"
                + " classpath");
    }

    @Test
    void guardWhoseGlobCoversAnotherStorePathPassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=src/test/resources/archunit_store"));

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void guardWithoutAPathspecPassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace(" -- ':(glob)**/archunit_store/**'", ""));
        assertThat(FixtureRepo.read(repo.resolve(WORKFLOW))).contains("changed=$(git status --porcelain)");

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void statusStepThatDoesNotFailLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text),
                "      - name: Show the freeze stores\n        run: git status --porcelain\n"));

        Result result = check(repo, "10");

        assertThat(result.output()).contains("[10] UNVERIFIED");
        assertThat(result.details("[10]")).contains(".github/workflows/build.yml: write the step as Corral documents"
                + " it, or confirm by hand that it exits non-zero when git status --porcelain prints anything");
    }

    @Test
    void emptinessTestThatOnlyEchoesLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), """
                      - name: Check the freeze stores
                        run: |
                          if [ -z "$(git status --porcelain)" ]; then
                            echo clean
                          fi
                """));

        assertThat(check(repo, "10").output()).contains("[10] UNVERIFIED");
    }

    @Test
    void guardIsReadFromItsStepsWorkingDirectory() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(
                "      - name: Check the build left the freeze stores unchanged\n",
                "      - name: Check the build left the freeze stores unchanged\n        working-directory: core\n"));
        Result fromCore = check(repo, "10");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace("':(glob)", "':(top,glob)"));
        Result fromTop = check(repo, "10");

        assertThat(fromCore.output()).contains("[10] FAIL");
        assertThat(fromTop.output()).contains("[10] PASS");
    }

    @Test
    void line10NamesATopPathspecForAStoreOutsideItsModule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT), text -> text.replace(
                "freeze.store.default.path=archunit_store", "freeze.store.default.path=../shared-store"));
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), ""));

        assertThat(check(repo, "10").details("[10]")).contains("':(top,literal)shared-store'");
    }

    @Test
    void guardThatHidesUntrackedFilesFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace("git status --porcelain --",
                "git status --porcelain -uno --"));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void guardOfTheIndexAloneFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace("':(glob)**/archunit_store/**'", "':(glob)**/archunit_store/stored.rules'"));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void guardWhosePathspecMissesAStoreFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace("':(glob)**/archunit_store/**'", "core/archunit_store"));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void line10NamesThePathspecOfTheEffectiveStore() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), ""));

        assertThat(check(repo, "10").details("[10]"))
                .contains("git status --porcelain -- ':(top,glob)**/archunit_store/**'");
    }

    @Test
    void pinnedAllowStoreCreationFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("core").resolve(ARCHUNIT), "freeze.store.default.allowStoreCreation=true\n");

        Result result = check(repo, "2");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[2] FAIL");
        assertThat(result.details("[2]")).contains("core").contains("allowStoreCreation");
    }

    @Test
    void refreezeFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("app").resolve(ARCHUNIT), "freeze.refreeze=true\n");

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(result.details("[2]")).contains("app").contains("freeze.refreeze");
    }

    @Test
    void missingFailureDisplayFormatFailsLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT),
                text -> text.replace("failureDisplayFormat=" + FORMAT + "\n", ""));

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(result.details("[2]")).contains("core").contains("failureDisplayFormat");
    }

    @Test
    void missingArchunitPropertiesFailsLine2() throws IOException {
        Path repo = FixtureRepo.copy("maven-shared");
        Files.delete(repo.resolve("core").resolve(ARCHUNIT));

        Result result = check(repo, "2");

        assertThat(result.output()).contains("[2] FAIL");
        assertThat(result.details("[2]")).contains("core").contains("archunit.properties");
    }

    @Test
    void unparseableArchunitPropertiesDoesNotAbortTheRun() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve("core").resolve(ARCHUNIT), "bad=\\uZZZZ\n");

        Result result = check(repo, "2,10");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[2] FAIL").contains("[10] UNVERIFIED");
        assertThat(result.lines()).last().asString().startsWith("result: ");
    }

    @Test
    void customStoreClassPassesLine2() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve("core").resolve(ARCHUNIT),
                text -> text.replace("io.github.milczekt1.corral.store.EmptyOmittingViolationStore", "com.acme.OwnStore"));

        assertThat(check(repo, "2").output()).contains("[2] PASS");
    }

    @Test
    void colonSyntaxAndCrlfAreReadLikeProperties() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(repo.resolve("app").resolve(ARCHUNIT),
                "freeze.store.default.path : archunit_store\r\n"
                        + "failureDisplayFormat " + FORMAT + "\r\n"
                        + "freeze.store=io.github.milczekt1.corral.store.\\\r\n"
                        + "    EmptyOmittingViolationStore\r\n");

        assertThat(check(repo, "2").output()).contains("[2] PASS");
    }

    @Test
    void gitignoredStoreFailsLine7() {
        Path repo = FixtureRepo.copy("maven-shared");
        append(repo.resolve(".gitignore"), "**/archunit_store/\n");

        Result result = check(repo, "7");

        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("[7] FAIL");
    }

    @Test
    void noGitRepositoryLeavesLine7Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".git"));

        assertThat(check(repo, "7").output()).contains("[7] UNVERIFIED");
    }

    @Test
    void missingStoreDiffStepFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), ""));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void storeDiffBeforeTheBuildFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> {
            String step = storeDiffStep(text);
            return text.replace(step, "").replace(BUILD_STEP, step + BUILD_STEP);
        });

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"./mvnw -B package -DskipTests", "./mvnw -B deploy -Dmaven.test.skip=true",
            "./gradlew build -x test", "./gradlew build --exclude-task test"})
    void buildStepThatSkipsTheTestsFailsLine10(String command) {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(BUILD_STEP, "      - run: " + command + "\n"));
        assertThat(FixtureRepo.read(repo.resolve(WORKFLOW))).contains(command).doesNotContain(BUILD_STEP);

        assertThat(check(repo, "10").output()).as(command).contains("[10] FAIL");
    }

    @Test
    void buildCommandInAStepNameFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace(BUILD_STEP, "      - name: ./mvnw -B verify\n        run: ./mvnw -B compile\n"));

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void buildInARunBlockPassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW),
                text -> text.replace(BUILD_STEP, "      - name: Build\n        run: |\n          ./mvnw -B verify\n"));

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void storeDiffInAnotherJobFailsLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> {
            String step = storeDiffStep(text);
            return text.replace(step, "") + "  guard:\n    runs-on: ubuntu-latest\n    steps:\n" + step;
        });

        assertThat(check(repo, "10").output()).contains("[10] FAIL");
    }

    @Test
    void mavenAllowStoreUpdateFalsePassesLine10() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.edit(repo.resolve(WORKFLOW), text -> text.replace(storeDiffStep(text), "")
                .replace("./mvnw -B verify", "./mvnw -B verify -Darchunit.freeze.store.default.allowStoreUpdate=false"));

        assertThat(check(repo, "10").output()).contains("[10] PASS");
    }

    @Test
    void otherCiLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".github"));
        FixtureRepo.write(repo.resolve("Jenkinsfile"), "pipeline {}\n");

        Result result = check(repo, "10");

        assertThat(result.output()).contains("[10] UNVERIFIED");
        assertThat(result.details("[10]") + result.output()).contains("Jenkinsfile");
    }

    @Test
    void noCiLeavesLine10Unverified() {
        Path repo = FixtureRepo.copy("maven-shared");
        deleteTree(repo.resolve(".github"));

        assertThat(check(repo, "10").output()).contains("[10] UNVERIFIED").contains("no CI found");
    }
}
