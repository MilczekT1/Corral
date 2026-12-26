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
        Map<String, String> files = new HashMap<>(Map.of(CORE_STORE + "/stored.rules", "acme.a=acme.a\n",
                CORE_STORE + "/acme.a", VIOLATIONS, RULE, TeamRule.source(PACKAGE, "NoImplSuffixRule", "acme.a", DEFINITION)));
        if (appToo) {
            files.put(APP_STORE + "/stored.rules", "acme.a=acme.a\nacme.b=acme.b\n");
            files.put(APP_STORE + "/acme.a", VIOLATIONS);
            files.put(APP_STORE + "/acme.b", VIOLATIONS);
        }
        if (appSettings != null) {
            files.put(APP_SETTINGS, appSettings);
        }
        return FixtureRepo.committedCopy("maven-shared", files);
    }

    private static Path repo() {
        return repo(false, null);
    }

    private static SetupProgram.Result run(String command, Path repo) {
        return SetupProgram.run(command, repo.toString(), "--from", "acme.a", "--to", "acme.z");
    }

    private static void move(Path repo) {
        assertThat(run("rename-rule", repo).exitCode()).isZero();
    }

    private static void moveAndEditTheId(Path repo) {
        move(repo);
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

    @SuppressWarnings("unchecked")
    private static List<String> wiringClasses(String testCase, String testClass, String ruleClass) {
        return (List<String>) SetupProgram.call("RenameCheck", "wiringClasses",
                new Class<?>[] {String.class, String.class, String.class}, testCase, testClass, ruleClass);
    }

    private static boolean wires(String source, String rulePackage, String ruleClass) {
        return (boolean) SetupProgram.call("RenameCheck", "wires",
                new Class<?>[] {String.class, String.class, String.class}, source, rulePackage, ruleClass);
    }

    @Test
    void wiringClassesNameTheClassBeforeTheRule() {
        assertThat(wiringClasses("NoImplSuffixRule > rule", "com.acme.core.ArchitectureTest", "NoImplSuffixRule"))
                .containsExactly("com.acme.core.ArchitectureTest");
        assertThat(wiringClasses("ArchitectureRules > TeamRules > NoImplSuffixRule > rule", "com.acme.core.ArchitectureTest",
                "NoImplSuffixRule")).containsExactly("TeamRules");
    }

    @Test
    void wiringClassesNeedTheWholeClassName() {
        assertThat(wiringClasses("NoImplSuffixRuleV2 > rule", "com.acme.core.ArchitectureTest", "NoImplSuffixRule"))
                .isEmpty();
    }

    @Test
    void wiresARuleOfItsOwnPackageOrAnImportedOne() {
        assertThat(wires("package com.acme.a;\nclass T {}\n", "com.acme.a", "NoX")).isTrue();
        assertThat(wires("package com.acme.t;\n\nimport com.acme.a.NoX;\n", "com.acme.a", "NoX")).isTrue();
        assertThat(wires("package com.acme.t;\n\nimport com.acme.a.*;\n", "com.acme.a", "NoX")).isTrue();
        assertThat(wires("package com.acme.t;\nclass T { Object o = com.acme.a.NoX.class; }\n", "com.acme.a", "NoX"))
                .isTrue();
    }

    @Test
    void doesNotWireANamesakeFromAnotherPackage() {
        assertThat(wires("package com.acme.a;\n\nimport io.github.x.NoX;\n", "com.acme.a", "NoX")).isFalse();
        assertThat(wires("package com.acme.t;\nclass T {}\n", "com.acme.a", "NoX")).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCasesNameTheirSuitesTestClass() {
        Path repo = repo();
        FixtureRepo.write(repo.resolve("core/target/surefire-reports/TEST-com.acme.core.architecture.ArchitectureTest.xml"),
                "<testsuite name=\"com.acme.core.architecture.ArchitectureTest\"><testcase name=\"LoggingRulesGroup &gt;"
                        + " NoSystemOutRule &gt; rule\" classname=\"ArchitectureTest\"/></testsuite>\n");
        Object loaded = SetupProgram.call("Repo", "load", new Class<?>[] {Path.class, String.class}, repo, null);
        Object core = ((List<Object>) SetupProgram.component(loaded, "modules")).stream()
                .filter(module -> SetupProgram.component(module, "name").equals("core")).findFirst().orElseThrow();

        List<Object> cases = (List<Object>) SetupProgram.call("Reports", "testCases",
                new Class<?>[] {SetupProgram.type("Repo"), SetupProgram.type("Module")}, loaded, core);

        assertThat(cases).hasSize(1);
        assertThat(SetupProgram.component(cases.get(0), "name")).isEqualTo("LoggingRulesGroup > NoSystemOutRule > rule");
        assertThat(SetupProgram.component(cases.get(0), "testClass")).isEqualTo("com.acme.core.architecture.ArchitectureTest");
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
        move(repo);

        SetupProgram.Result result = run("rename-check", repo);

        assertRefused(result, "acme.a is still the id of a RuleDoc in " + RULE);
        assertThat(result.output()).contains("error: no RuleDoc in the sources has the id acme.z");
    }

    @Test
    void refusesANewIdNowhere() {
        Path repo = repo();
        move(repo);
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
        move(repo);
        String renamed = FixtureRepo.read(repo.resolve(RULE)).replace("\"acme.a\"", "\"acme.z\"")
                .replace("NoImplSuffixRule", "NoImplNameRule");
        Files.delete(repo.resolve(RULE));
        FixtureRepo.write(repo.resolve(RULES + "NoImplNameRule.java"), renamed);

        assertThat(refusals(repo)).isEmpty();
    }

    @Test
    void refusesAnotherRuleTakingTheNewId() throws IOException {
        Path repo = repo();
        FixtureRepo.write(repo.resolve(RULES + "NoImplNameRule.java"),
                TeamRule.source(PACKAGE, "NoImplNameRule", "acme.z", DEFINITION));
        FixtureRepo.commit(repo);
        move(repo);
        Files.delete(repo.resolve(RULE));

        assertThat(refusals(repo)).contains("error: " + RULES + "NoImplNameRule.java: HEAD's version has no RuleDoc"
                + " with the id acme.a; a rename changes one rule's id, not which rule holds it");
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
        FixtureRepo.git(repo, "config", "core.autocrlf", "true");
        FixtureRepo.git(repo, "rm", "-q", "-r", "--cached", ".");
        FixtureRepo.git(repo, "reset", "-q", "--hard");
        assertThat(FixtureRepo.read(repo.resolve(RULE))).contains("\r\n");
        assertThat(FixtureRepo.read(repo.resolve(CORE_STORE + "/stored.rules"))).endsWith("\r\n");
        moveAndEditTheId(repo);

        assertThat(refusals(repo)).isEmpty();
    }

    @Test
    void refusesAHalfFinishedMove() {
        Path repo = repo(true, null);
        moveAndEditTheId(repo);
        FixtureRepo.git(repo, "restore", "--", APP_STORE);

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
