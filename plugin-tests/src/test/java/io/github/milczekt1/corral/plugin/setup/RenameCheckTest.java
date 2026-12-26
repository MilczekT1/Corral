package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RenameCheckTest {

    private static final String CORE_STORE = "core/archunit_store";
    private static final String APP_STORE = "app/archunit_store";
    private static final String APP_SETTINGS = "app/src/test/resources/corral.properties";
    private static final String RULES = "core/src/test/java/com/acme/core/architecture/";
    private static final String RULE = RULES + "NoImplSuffixRule.java";
    private static final String PACKAGE = "com.acme.core.architecture";
    private static final String DEFINITION = "noClasses().should().haveSimpleNameEndingWith(\"Impl\")";
    private static final String VIOLATIONS = "Class <com.acme.core.FooImpl> is named Impl in (FooImpl.java:0)\n";

    private static Path repo(boolean appToo, String appSettings) {
        Map<String, String> stores = new HashMap<>(Map.of(CORE_STORE, "acme.a=acme.a\n"));
        Map<String, String> files = new HashMap<>(Map.of(CORE_STORE + "/acme.a", VIOLATIONS,
                RULE, TeamRule.source(PACKAGE, "NoImplSuffixRule", "acme.a", DEFINITION)));
        if (appToo) {
            stores.put(APP_STORE, "acme.a=acme.a\nacme.b=acme.b\n");
            files.put(APP_STORE + "/acme.a", VIOLATIONS);
            files.put(APP_STORE + "/acme.b", VIOLATIONS);
        }
        if (appSettings != null) {
            files.put(APP_SETTINGS, appSettings);
        }
        return FixtureRepo.withTeamRuleStore("maven-shared", stores, files);
    }

    private static Path repo() {
        return repo(false, null);
    }

    private static SetupProgram.Result run(String command, Path repo) {
        return SetupProgram.run(command, repo.toString(), "--from", "acme.a", "--to", "acme.z");
    }

    private static void moveAndEditTheId(Path repo) {
        assertThat(run("rename-rule", repo).exitCode()).isZero();
        editTheId(repo);
    }

    private static void editTheId(Path repo) {
        FixtureRepo.edit(repo.resolve(RULE), text -> text.replace("\"acme.a\"", "\"acme.z\""));
    }

    private static void assertRefused(SetupProgram.Result result, String text) {
        assertThat(result.exitCode()).as(result.output()).isEqualTo(2);
        assertThat(result.output()).contains("error: " + text);
    }

    @SuppressWarnings("unchecked")
    private static List<String> refusals(Path repo) {
        Object loaded = SetupProgram.call("Repo", "load", new Class<?>[] {Path.class, String.class}, repo, null);
        Path top = (Path) SetupProgram.call("RepoGit", "topLevel", new Class<?>[] {Path.class}, repo);
        return (List<String>) SetupProgram.call("RenameCheck", "refusals",
                new Class<?>[] {Path.class, SetupProgram.type("Repo"), String.class, String.class},
                top, loaded, "acme.a", "acme.z");
    }

    private static final String WARNING = "WARNING: Corral \u2014 archunit_store/stored.rules: %s no rule that is"
            + " registered and live in this run:\n%s\nIf you ran a single rule this is expected.\n";

    private static String unclaimed(String testErr, String id) {
        return SetupProgram.call("RenameCheck", "unclaimed", new Class<?>[] {String.class, String.class}, testErr, id)
                .toString();
    }

    @Test
    void unclaimedFindsTheIdInTheWarning() {
        assertThat(unclaimed("SLF4J(W): x\n" + WARNING.formatted("2 entries name", "  acme.q\n  acme.z"), "acme.z"))
                .isEqualTo("LISTED");
        assertThat(unclaimed(WARNING.formatted("1 entry names", "  acme.z (retired, replaced by acme.y)"), "acme.z"))
                .isEqualTo("LISTED");
        assertThat(unclaimed(WARNING.formatted("1 entry names", "  acme.z").replace("\n", "\r\n"), "acme.z"))
                .isEqualTo("LISTED");
    }

    @Test
    void unclaimedIgnoresOtherIdsAndOtherText() {
        assertThat(unclaimed(WARNING.formatted("1 entry names", "  acme.z-b"), "acme.z")).isEqualTo("NONE");
        assertThat(unclaimed("  acme.z\n", "acme.z")).isEqualTo("NONE");
        assertThat(unclaimed("", "acme.z")).isEqualTo("NONE");
    }

    @Test
    void unclaimedCannotRuleOutAnIdTheWarningCutOff() {
        String listed = "  acme.a\n  acme.b\n  acme.c\n  acme.d\n  acme.e\n  ... and 2 more";

        assertThat(unclaimed(WARNING.formatted("7 entries name", listed), "acme.z")).isEqualTo("MAYBE_HIDDEN");
    }

    private static boolean ranRule(List<String> testCases, String ruleClass) {
        return (boolean) SetupProgram.call("RenameCheck", "ranRule", new Class<?>[] {List.class, String.class},
                testCases, ruleClass);
    }

    @Test
    void ranRuleFindsTheRuleClassAmongATestCasesGroups() {
        assertThat(ranRule(List.of("LoggingRulesGroup > NoSystemOutRule > rule", "NoImplSuffixRule > rule"),
                "NoImplSuffixRule")).isTrue();
        assertThat(ranRule(List.of("ArchitectureRules > TeamRules > NoImplSuffixRule > rule"), "NoImplSuffixRule"))
                .isTrue();
    }

    @Test
    void ranRuleNeedsTheWholeClassName() {
        assertThat(ranRule(List.of("NoImplSuffixRuleV2 > rule", "rule", "noImplSuffixRule"), "NoImplSuffixRule"))
                .isFalse();
    }

    @Test
    void refusesTheSameId() {
        Path repo = repo();

        assertRefused(SetupProgram.run("rename-check", repo.toString(), "--from", "acme.a", "--to", "acme.a"),
                "--from and --to are both acme.a; a rename needs a new id");
    }

    @Test
    void refusesBeforeTheMove() {
        Path repo = repo();
        editTheId(repo);

        assertRefused(run("rename-check", repo),
                "acme.a is still in the freeze store " + CORE_STORE + "; run rename-rule first");
    }

    @Test
    void refusesAnOldIdStillLive() {
        Path repo = repo();
        assertThat(run("rename-rule", repo).exitCode()).isZero();

        SetupProgram.Result result = run("rename-check", repo);

        assertRefused(result, "acme.a is still the id of a RuleDoc in " + RULE);
        assertThat(result.output()).contains("error: no RuleDoc in the sources has the id acme.z");
    }

    @Test
    void refusesANewIdNowhere() {
        Path repo = repo();
        assertThat(run("rename-rule", repo).exitCode()).isZero();
        FixtureRepo.edit(repo.resolve(RULE), text -> text.replace("\"acme.a\"", "\"acme.y\""));

        assertRefused(run("rename-check", repo), "no RuleDoc in the sources has the id acme.z");
    }

    @Test
    void refusesAnotherMentionOfTheOldId() {
        Path repo = repo();
        moveAndEditTheId(repo);
        FixtureRepo.write(repo.resolve(RULES + "NoImplSuffixRuleTest.java"),
                "class NoImplSuffixRuleTest { String id = \"acme.a\"; }\n");

        assertRefused(run("rename-check", repo), "acme.a is still named in " + RULES + "NoImplSuffixRuleTest.java");
    }

    @Test
    void refusesAPredicateChange() {
        Path repo = repo();
        moveAndEditTheId(repo);
        FixtureRepo.edit(repo.resolve(RULE), text -> text.replace("\"Impl\")", "\"Implementation\")"));

        SetupProgram.Result result = run("rename-check", repo);

        assertRefused(result, RULE + ": the rule's source changed beyond its id; run: git -C ");
        assertThat(result.output()).contains("restore --staged --worktree -- '" + RULE + "'");
    }

    @Test
    void acceptsAClassRename() throws IOException {
        Path repo = repo();
        assertThat(run("rename-rule", repo).exitCode()).isZero();
        String renamed = FixtureRepo.read(repo.resolve(RULE)).replace("\"acme.a\"", "\"acme.z\"")
                .replace("NoImplSuffixRule", "NoImplNameRule");
        Files.delete(repo.resolve(RULE));
        FixtureRepo.write(repo.resolve(RULES + "NoImplNameRule.java"), renamed);

        assertThat(refusals(repo)).isEmpty();
    }

    @Test
    void acceptsASignpost() {
        Path repo = repo();
        moveAndEditTheId(repo);
        FixtureRepo.write(repo.resolve("architecture-rules/src/main/java/com/acme/architecture/Retired.java"), """
                package com.acme.architecture;

                public final class Retired {
                    public static final Object renamed =
                            DeprecatedRule.supersededBy("acme.a", "acme.z", "renamed to fit the team's naming");
                }
                """);

        assertThat(refusals(repo)).isEmpty();
    }

    @Test
    void acceptsEveryStoreAndTheExclusion() {
        Path repo = repo(true, "corral.exclude.acme.a=We ship a CLI.\ncorral.exclude.acme.b=x\n");
        moveAndEditTheId(repo);

        assertThat(refusals(repo)).isEmpty();
    }

    @Test
    void acceptsACheckoutWithCrlfLineEndings() {
        Path repo = repo(true, "corral.exclude.acme.a=We ship a CLI.\n");
        git(repo, "config", "core.autocrlf", "true");
        git(repo, "rm", "-q", "-r", "--cached", ".");
        git(repo, "reset", "-q", "--hard");
        assertThat(FixtureRepo.read(repo.resolve(RULE))).contains("\r\n");
        assertThat(FixtureRepo.read(repo.resolve(CORE_STORE + "/stored.rules"))).endsWith("\r\n");
        moveAndEditTheId(repo);

        assertThat(refusals(repo)).isEmpty();
    }

    private static void git(Path repo, String... args) {
        List<String> command = new java.util.ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).directory(repo.toFile()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertThat(process.waitFor()).as(command + ": " + output).isZero();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void refusesAHalfFinishedMove() throws Exception {
        Path repo = repo(true, null);
        moveAndEditTheId(repo);
        new ProcessBuilder("git", "restore", "--", APP_STORE).directory(repo.toFile()).start().waitFor();

        SetupProgram.Result result = run("rename-check", repo);

        assertRefused(result, "acme.a is still in the freeze store " + APP_STORE + "; run rename-rule first");
        assertThat(result.output()).contains("error: rename-rule's move is half done; run: git -C ")
                .contains(CORE_STORE + "/stored.rules");
    }

    @Test
    void refusesAStoreChangedBeyondTheRename() {
        Path repo = repo();
        moveAndEditTheId(repo);
        FixtureRepo.edit(repo.resolve(CORE_STORE + "/acme.z"),
                text -> text + "Class <com.acme.core.BazImpl> is named Impl in (BazImpl.java:0)\n");

        assertRefused(run("rename-check", repo),
                "core: the freeze store changed beyond renaming acme.a to acme.z; run: git -C ");
    }

    @Test
    void refusesAnExclusionChangedBeyondTheRename() {
        Path repo = repo(true, "corral.exclude.acme.a=We ship a CLI.\n");
        moveAndEditTheId(repo);
        FixtureRepo.edit(repo.resolve(APP_SETTINGS), text -> text.replace("CLI", "tool"));

        assertRefused(run("rename-check", repo),
                APP_SETTINGS + " changed beyond renaming corral.exclude.acme.a; run: git -C ");
    }
}
