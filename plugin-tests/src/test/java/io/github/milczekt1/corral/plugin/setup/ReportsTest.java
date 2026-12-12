package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportsTest {

    private static final String TEST_CLASS = "com.acme.core.architecture.ArchitectureTest";
    private static final String SUREFIRE_DIR = "target/surefire-reports/";
    private static final String CUSTOM_SUREFIRE_DIR = "target/unit-test-reports/";
    private static final String GRADLE_DIR = "build/test-results/test/";

    private static final String SUREFIRE_REPORT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" version="3.0.2" name="%s" tests="3" errors="0" skipped="1" failures="1">
              <properties>
              </properties>
              <testcase name="LoggingRulesGroup &gt; NoSystemOutRule &gt; rule" classname="%s" time="0.259"/>
              <testcase name="LoggingRulesGroup &gt; NoSystemErrRule &gt; rule" classname="%s" time="0.001">
                <skipped/>
              </testcase>
              <testcase name="ConfigurationPropertiesMustUseProjectPrefixRule &gt; rule" classname="%s" time="0.001">
                <failure message="corral.property-prefix is not set. Add it to src/test/resources/corral.properties." type="java.lang.AssertionError"><![CDATA[java.lang.AssertionError: corral.property-prefix is not set. Add it to src/test/resources/corral.properties.
            \tat io.github.milczekt1.corral.settings.RequiredSettings$Unconfigured.check(RequiredSettings.java:87)
            ]]></failure>
              </testcase>
            </testsuite>
            """;

    private static final String GRADLE_REPORT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite name="com.acme.core.architecture.ArchitectureTest" tests="2" skipped="0" failures="0" errors="1" hostname="h" time="0.257">
              <properties/>
              <testcase name="LoggingRulesGroup &gt; NoSystemOutRule &gt; rule" classname="com.acme.core.architecture.ArchitectureTest" time="0.237"/>
              <testcase name="TestingRulesGroup &gt; NoThreadSleepRule &gt; rule" classname="com.acme.core.architecture.ArchitectureTest" time="0.002">
                <error message="java.lang.IllegalStateException: corral.base-package matches no class" type="java.lang.IllegalStateException">java.lang.IllegalStateException: corral.base-package matches no class
            \tat com.acme.Somewhere.run(Somewhere.java:1)
            </error>
              </testcase>
              <system-out><![CDATA[]]></system-out>
              <system-err><![CDATA[]]></system-err>
            </testsuite>
            """;

    @TempDir
    Path root;

    @Test
    void surefireCasesNamedBySimpleClassNameBelongToTheirSuite() {
        writeSurefire(TEST_CLASS, "ArchitectureTest");

        Object result = read("MAVEN", TEST_CLASS).orElseThrow();

        assertThat(component(result, "tests")).isEqualTo(3);
        assertThat(component(result, "skipped")).isEqualTo(1);
        assertThat(component(result, "failures")).isEqualTo(1);
        assertThat(component(result, "errors")).isEqualTo(0);
        assertThat(messages(result)).singleElement().asString()
                .startsWith("corral.property-prefix is not set. Add it to src/test/resources/corral.properties.\n")
                .contains("RequiredSettings$Unconfigured.check");
    }

    @Test
    void anotherSuiteWithTheSameSimpleNameOrALongerNameIsIgnored() {
        writeSurefire("com.acme.other.ArchitectureTest", "ArchitectureTest");
        writeSurefire(TEST_CLASS + "Support", "ArchitectureTestSupport");

        assertThat(read("MAVEN", TEST_CLASS)).isEmpty();
    }

    @Test
    void gradleMessagesLoseTheExceptionType() {
        FixtureRepo.write(root.resolve("core").resolve(GRADLE_DIR + "TEST-" + TEST_CLASS + ".xml"), GRADLE_REPORT);

        Object result = read("GRADLE", TEST_CLASS).orElseThrow();

        assertThat(component(result, "tests")).isEqualTo(2);
        assertThat(component(result, "errors")).isEqualTo(1);
        assertThat(messages(result)).singleElement().asString()
                .startsWith("corral.base-package matches no class\n");
    }

    @Test
    void skippedContainerNamedAfterTheRulesClassBelongsToItsSuite() {
        FixtureRepo.write(root.resolve("core").resolve(SUREFIRE_DIR + "TEST-" + TEST_CLASS + ".xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite version="3.0.2" name="%s" tests="2" errors="0" skipped="1" failures="0">
                  <testcase name="ArchitectureRules &gt; TestingRulesGroup &gt; NoThreadSleepRule &gt; rule" classname="ArchitectureTest" time="0.002"/>
                  <testcase name="LoggingRulesGroup" classname="ArchitectureRules" time="0.0">
                    <skipped/>
                  </testcase>
                </testsuite>
                """.formatted(TEST_CLASS));

        Object result = read("MAVEN", TEST_CLASS).orElseThrow();

        assertThat(component(result, "tests")).isEqualTo(2);
        assertThat(component(result, "skipped")).isEqualTo(1);
    }

    @Test
    void failuresCarryTheTestCaseName() {
        writeSurefire(TEST_CLASS, "ArchitectureTest");

        List<?> failures = (List<?>) invoke("failures", "MAVEN", TEST_CLASS);

        assertThat(failures).singleElement()
                .satisfies(failure -> assertThat(component(failure, "testName"))
                        .isEqualTo("ConfigurationPropertiesMustUseProjectPrefixRule > rule"));
    }

    @Test
    void anotherTestClassesMalformedReportIsNotRead() {
        writeSurefire(TEST_CLASS, "ArchitectureTest");
        FixtureRepo.write(root.resolve("core").resolve(SUREFIRE_DIR + "TEST-com.acme.core.Stale.xml"), "<testsuite");
        FixtureRepo.write(root.resolve("core").resolve(GRADLE_DIR + "TEST-com.acme.core.Stale.xml"), "<testsuite");
        FixtureRepo.write(root.resolve("core").resolve(GRADLE_DIR + "TEST-" + TEST_CLASS + ".xml"), GRADLE_REPORT);

        assertThat(component(read("MAVEN", TEST_CLASS).orElseThrow(), "tests")).isEqualTo(3);
        assertThat(component(read("GRADLE", TEST_CLASS).orElseThrow(), "tests")).isEqualTo(2);
    }

    @Test
    void surefireReportsDirectoryMovedInsideTargetIsRead() {
        writeSurefire(CUSTOM_SUREFIRE_DIR, TEST_CLASS, "ArchitectureTest");

        assertThat(component(read("MAVEN", TEST_CLASS).orElseThrow(), "tests")).isEqualTo(3);
    }

    @Test
    void gradleJunitXmlOutputLocationMovedInsideBuildIsRead() {
        FixtureRepo.write(report("build/unit-test-results/", TEST_CLASS), GRADLE_REPORT);

        assertThat(component(read("GRADLE", TEST_CLASS).orElseThrow(), "tests")).isEqualTo(2);
    }

    @Test
    void copiesFromTwoSurefireExecutionsAreReadTogether() {
        writeSurefire(TEST_CLASS, "ArchitectureTest");
        writeSurefire(CUSTOM_SUREFIRE_DIR, TEST_CLASS, "ArchitectureTest");

        Object result = read("MAVEN", TEST_CLASS).orElseThrow();

        assertThat(component(result, "tests")).isEqualTo(6);
        assertThat(messages(result)).hasSize(2);
    }

    @Test
    void deleteRemovesEveryCopyOfTheClassReport() {
        writeSurefire(TEST_CLASS, "ArchitectureTest");
        writeSurefire(CUSTOM_SUREFIRE_DIR, TEST_CLASS, "ArchitectureTest");
        writeSurefire("com.acme.other.ArchitectureTest", "ArchitectureTest");

        invoke("delete", "MAVEN", TEST_CLASS);

        assertThat(report(SUREFIRE_DIR, TEST_CLASS)).doesNotExist();
        assertThat(report(CUSTOM_SUREFIRE_DIR, TEST_CLASS)).doesNotExist();
        assertThat(report(SUREFIRE_DIR, "com.acme.other.ArchitectureTest")).exists();
    }

    @Test
    void reportOutsideTheBuildDirectoryIsNeitherReadNorDeleted() {
        writeSurefire("src/test/resources/", TEST_CLASS, "ArchitectureTest");

        assertThat(read("MAVEN", TEST_CLASS)).isEmpty();
        invoke("delete", "MAVEN", TEST_CLASS);
        assertThat(report("src/test/resources/", TEST_CLASS)).exists();
    }

    private void writeSurefire(String suite, String className) {
        writeSurefire(SUREFIRE_DIR, suite, className);
    }

    private void writeSurefire(String directory, String suite, String className) {
        FixtureRepo.write(report(directory, suite), SUREFIRE_REPORT.formatted(suite, className, className, className));
    }

    private Path report(String directory, String testClass) {
        return root.resolve("core").resolve(directory + "TEST-" + testClass + ".xml");
    }

    private Optional<?> read(String tool, String testClass) {
        return (Optional<?>) invoke("read", tool, testClass);
    }

    private Object invoke(String method, String tool, String testClass) {
        Object module = construct("Module", "core", root.resolve("core"), true, true, false);
        Object buildTool = Arrays.stream(SetupProgram.type("BuildTool").getEnumConstants())
                .filter(constant -> constant.toString().equals(tool)).findFirst().orElseThrow();
        Object repo = construct("Repo", root, buildTool, List.of(), List.of(module));
        try {
            Method reports = Arrays.stream(SetupProgram.type("Reports").getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(method)).findFirst().orElseThrow();
            reports.setAccessible(true);
            return reports.invoke(null, repo, module, testClass);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object construct(String type, Object... arguments) {
        try {
            Constructor<?> constructor = SetupProgram.type(type).getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object component(Object record, String name) {
        try {
            Method accessor = record.getClass().getDeclaredMethod(name);
            accessor.setAccessible(true);
            return accessor.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<?> messages(Object result) {
        return (List<?>) component(result, "failureMessages");
    }
}
