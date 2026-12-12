package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.milczekt1.corral.plugin.setup.SetupProgram.Result;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnforceCommandsTest {

    @TempDir
    Path examples;

    private static final String RULE = "com.acme.architecture.NoCalculatorSuffixRule";

    private static Path repoWithRule() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.write(
                repo.resolve("architecture-rules/src/main/java/com/acme/architecture/NoCalculatorSuffixRule.java"),
                TeamRule.source("com.acme.architecture", "NoCalculatorSuffixRule", "acme.no-calculator-suffix",
                        "noClasses().should().haveSimpleNameEndingWith(\"Calculator\")"));
        FixtureRepo.commit(repo);
        return repo;
    }

    private static Result ruleDryRun(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "rule-dry-run";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    private static void assertRefused(Result result, Path repo, String message) {
        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).startsWith("error: ").contains(message);
        assertThat(FixtureRepo.gitStatus(repo)).isEmpty();
    }

    @Test
    void seedRefusesModulesWithoutARuleId() {
        Path repo = FixtureRepo.copy("maven-shared");

        assertRefused(SetupProgram.run("seed", repo.toString(), "--modules", "core"), repo,
                "--modules needs --rule-id <id>");
    }

    @Test
    void ruleDryRunNeedsARule() {
        Path repo = FixtureRepo.copy("maven-shared");

        assertRefused(ruleDryRun(repo), repo, "rule-dry-run needs --rule");
    }

    @Test
    void ruleDryRunRefusesAClassWithNoSource() {
        Path repo = FixtureRepo.copy("maven-shared");

        assertRefused(ruleDryRun(repo, "--rule", "com.acme.Nope"), repo,
                "is neither a source file in this repository nor a Corral catalog class");
    }

    @Test
    void ruleDryRunRefusesAnUnknownModule() {
        Path repo = repoWithRule();

        assertRefused(ruleDryRun(repo, "--rule", RULE, "--modules", "nope"), repo,
                "unknown module 'nope'; modules with code: core, app");
    }

    @Test
    void ruleDryRunRefusesTheRulesModule() {
        Path repo = repoWithRule();

        assertRefused(ruleDryRun(repo, "--rule", RULE, "--modules", "architecture-rules"), repo,
                "unknown module 'architecture-rules'");
    }

    @Test
    void ruleDryRunRefusesBesideALeftover() {
        Path repo = FixtureRepo.copy("maven-shared");
        FixtureRepo.leftoverDryRunTest(repo, "core");

        Result result = ruleDryRun(repo, "--rule", RULE);

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("run clean");
    }

    private static Result prove(Path repo, String... options) {
        String[] args = new String[options.length + 2];
        args[0] = "prove";
        args[1] = repo.toString();
        System.arraycopy(options, 0, args, 2, options.length);
        return SetupProgram.run(args);
    }

    private static String[] proveOptions(String... extra) {
        String[] base = {"--rule", RULE, "--id", "acme.no-calculator-suffix", "--module", "core"};
        String[] all = new String[base.length + extra.length];
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(extra, 0, all, base.length, extra.length);
        return all;
    }

    private Path example(String directory, String simpleName, String packageName) {
        Path file = examples.resolve(directory).resolve(simpleName + ".java");
        FixtureRepo.write(file, (packageName == null ? "" : "package " + packageName + ";\n\n") + "class " + simpleName
                + " {\n}\n");
        return file;
    }

    @Test
    void proveNeedsAnId() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, "--rule", RULE, "--module", "core", "--flag", "main:" + flag, "--ignore",
                "main:" + ignore), repo, "prove needs --id");
    }

    @Test
    void proveNeedsAMustIgnoreExample() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag)), repo, "at least one --ignore");
    }

    @Test
    void proveRefusesAMissingExampleFile() {
        Path repo = repoWithRule();
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + examples.resolve("Nope.java"), "--ignore",
                "main:" + ignore)), repo, "is not an existing .java file");
    }

    @Test
    void proveRefusesAnExampleThatIsNotJava() {
        Path repo = repoWithRule();
        Path notes = examples.resolve("notes.txt");
        FixtureRepo.write(notes, "package com.acme.core;\n");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + notes, "--ignore", "main:" + ignore)), repo,
                "is not an existing .java file");
    }

    @Test
    void proveRefusesAnExampleWithoutASourceSetTag() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", flag.toString(), "--ignore", "main:" + ignore)), repo,
                "an example is main:<file> or test:<file>");
    }

    @Test
    void proveRefusesAnExampleWithoutAPackage() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", null);
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "main:" + ignore)), repo,
                "has no package declaration");
    }

    @Test
    void proveRefusesTwoExamplesWithOneName() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "TaxCalculator", "com.acme.core.other");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "test:" + ignore)), repo,
                "two examples are named TaxCalculator.java");
    }

    @Test
    void proveRefusesAnExampleNamedLikeTheTrialTest() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "CorralSetupTrialTest", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "main:" + ignore)), repo,
                "example CorralSetupTrialTest.java has the name of the trial test");
    }

    @Test
    void proveRefusesAnExampleInsideTheRepository() {
        Path repo = repoWithRule();
        Path flag = repo.resolve("examples/TaxCalculator.java");
        FixtureRepo.write(flag, "package com.acme.core;\n\nclass TaxCalculator {\n}\n");
        FixtureRepo.commit(repo);
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "main:" + ignore)), repo,
                "example examples/TaxCalculator.java is inside the repository");
    }

    @Test
    void proveRefusesACorralIdForATeamRule() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, "--rule", RULE, "--id", "corral.no-calculator-suffix", "--module", "core",
                "--flag", "main:" + flag, "--ignore", "main:" + ignore), repo,
                "a team rule's id never uses Corral's namespace");
    }

    @Test
    void proveRefusesAnExampleNamedLikeAClassOfTheModule() {
        Path repo = repoWithRule();
        Path flag = example("a", "PriceCalculator", "com.acme.core");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");

        assertRefused(prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "main:" + ignore)), repo,
                "core/src/main/java/com/acme/core/PriceCalculator.java");
    }

    @Test
    void proveRefusesBesideALeftover() {
        Path repo = repoWithRule();
        Path flag = example("a", "TaxCalculator", "com.acme.core");
        Path ignore = example("b", "CalculatorRegistry", "com.acme.core");
        FixtureRepo.write(repo.resolve("core/src/main/java/com/acme/core/TaxCalculator.java"),
                FixtureRepo.markerLine() + "\npackage com.acme.core;\n\nclass TaxCalculator {\n}\n");

        Result result = prove(repo, proveOptions("--flag", "main:" + flag, "--ignore", "main:" + ignore));

        assertThat(result.exitCode()).isEqualTo(2);
        assertThat(result.output()).contains("run clean");
    }
}
