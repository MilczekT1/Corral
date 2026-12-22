package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DebtLinesTest {

    private static final String METHOD_VIOLATION =
            "Method <com.example.consumer.service.NoisyService.announce(java.lang.String)> "
                    + "gets field <java.lang.System.out> in (NoisyService.java:7)";

    private static String fileOf(String violation) {
        return (String) SetupProgram.call("DebtLines", "fileOf", new Class<?>[] {String.class}, violation);
    }

    private static String renamed(String violation, Map<String, String> classRenames) {
        return (String) SetupProgram.call(
                "DebtLines", "renamed", new Class<?>[] {String.class, Map.class}, violation, classRenames);
    }

    @Test
    void fileOfAMethodViolation() {
        assertThat(fileOf(METHOD_VIOLATION)).isEqualTo("com/example/consumer/service/NoisyService.java");
    }

    @Test
    void sameFileNameInTwoPackagesIsTwoFiles() {
        assertThat(fileOf("Method <com.a.Foo.x()> calls method <com.c.Bar.y()> in (Foo.java:1)"))
                .isEqualTo("com/a/Foo.java")
                .isNotEqualTo(fileOf("Method <com.b.Foo.x()> calls method <com.c.Bar.y()> in (Foo.java:1)"));
    }

    @Test
    void aLineWithJoinedPartsNamesOneFile() {
        String line = "Class <com.acme.FooTest> does not end with Test in (FooTest.java:0) and "
                + "Class <com.acme.FooTest> is not annotated in (FooTest.java:0) and "
                + "Class <com.acme.FooTest> has no IT sibling in (FooTest.java:0)";

        assertThat(fileOf(line)).isEqualTo("com/acme/FooTest.java");
    }

    @Test
    void aLineWithNoLocationNamesItsTopLevelClass() {
        assertThat(fileOf("Class <com.acme.Foo$Inner> is bad")).isEqualTo("com/acme/Foo");
    }

    @Test
    void aLineWithNoLocationAndNoCapitalisedNameIsStillAPath() {
        assertThat(fileOf("Class <com.acme.lowercase> is bad")).isEqualTo("com/acme/lowercase");
    }

    @Test
    void aKotlinLocation() {
        assertThat(fileOf("Method <com.acme.Foo.bar()> is bad in (Foo.kt:3)")).isEqualTo("com/acme/Foo.kt");
    }

    @Test
    void aPackageWithAnUpperCaseSegment() {
        assertThat(fileOf("Class <com.Acme.order.Shipment> is bad in (Shipment.java:0)"))
                .isEqualTo("com/Acme/order/Shipment.java");
        assertThat(fileOf("Method <com.Acme.order.Shipment$Line.ship()> is bad in (Shipment.java:4)"))
                .isEqualTo("com/Acme/order/Shipment.java");
    }

    @Test
    void eachLocationOfAMultiLineViolationFollowsItsOwnDetail() {
        String cycle = "Cycle detected: Slice core -> Slice core\\\n"
                + "    - Method <com.acme.core.Pricing.x()> calls method <com.acme.core.Ledger.y()> in (Pricing.java:5)\\\n"
                + "    - Method <com.acme.core.Ledger.y()> calls method <com.acme.core.Pricing.x()> in (Ledger.java:9)";

        assertThat(renamed(cycle, Map.of("com.acme.core.Ledger", "com.acme.core.LedgerService")))
                .isEqualTo("Cycle detected: Slice core -> Slice core\\\n"
                        + "    - Method <com.acme.core.Pricing.x()> calls method <com.acme.core.LedgerService.y()>"
                        + " in (Pricing.java:5)\\\n"
                        + "    - Method <com.acme.core.LedgerService.y()> calls method <com.acme.core.Pricing.x()>"
                        + " in (LedgerService.java:9)");
    }

    @Test
    void renamesTheClassItsNestedClassesAndConstructor() {
        String violation = "Method <com.acme.Foo.bar()> calls constructor <com.acme.Foo.<init>()> "
                + "and class <com.acme.Foo$Inner> in (Foo.java:12)";

        assertThat(renamed(violation, Map.of("com.acme.Foo", "com.acme.FooTest")))
                .isEqualTo("Method <com.acme.FooTest.bar()> calls constructor <com.acme.FooTest.<init>()> "
                        + "and class <com.acme.FooTest$Inner> in (FooTest.java:12)");
    }

    @Test
    void leavesALongerNameAlone() {
        String violation = "Method <com.acme.FooBar.x()> is bad in (FooBar.java:1)";

        assertThat(renamed(violation, Map.of("com.acme.Foo", "com.acme.FooTest"))).isEqualTo(violation);
    }

    @Test
    void aCallerKeepsItsOwnLocation() {
        assertThat(renamed(
                        "Method <com.acme.Bar.x()> calls method <com.acme.Foo.y()> in (Bar.java:5)",
                        Map.of("com.acme.Foo", "com.acme.FooTest")))
                .isEqualTo("Method <com.acme.Bar.x()> calls method <com.acme.FooTest.y()> in (Bar.java:5)");
    }

    @Test
    void anotherPackagesFooIsUntouched() {
        String violation = "Method <com.b.Foo.x()> calls method <com.c.Bar.y()> in (Foo.java:5)";

        assertThat(renamed(violation, Map.of("com.a.Foo", "com.a.FooTest"))).isEqualTo(violation);
    }

    @Test
    void aPackageMove() {
        assertThat(renamed("Method <com.Acme.Util.x()> is bad in (Util.java:2)", Map.of("com.Acme.Util", "com.acme.Util")))
                .isEqualTo("Method <com.acme.Util.x()> is bad in (Util.java:2)");
    }

    @Test
    void renamesAClassUsedAsAParameterType() {
        Map<String, String> renames = Map.of("com.acme.Foo", "com.acme.FooTest");

        assertThat(renamed("Method <com.acme.Bar.x(com.acme.Foo)> is bad in (Bar.java:5)", renames))
                .isEqualTo("Method <com.acme.Bar.x(com.acme.FooTest)> is bad in (Bar.java:5)");
        assertThat(renamed("Method <com.acme.Bar.x(int,com.acme.Foo)> is bad in (Bar.java:5)", renames))
                .isEqualTo("Method <com.acme.Bar.x(int,com.acme.FooTest)> is bad in (Bar.java:5)");
    }

    @Test
    void renamesAnArrayOfTheClass() {
        assertThat(renamed(
                        "Method <com.acme.Bar.x(com.acme.Foo[])> is bad in (Bar.java:5)",
                        Map.of("com.acme.Foo", "com.acme.FooTest")))
                .isEqualTo("Method <com.acme.Bar.x(com.acme.FooTest[])> is bad in (Bar.java:5)");
    }

    @Test
    void everyLocationOfAJoinedLineFollowsTheRename() {
        String line = "Class <com.acme.Foo> is bad in (Foo.java:0) and Class <com.acme.Foo> is worse in (Foo.java:0)";

        assertThat(renamed(line, Map.of("com.acme.Foo", "com.acme.FooTest")))
                .isEqualTo("Class <com.acme.FooTest> is bad in (FooTest.java:0) and "
                        + "Class <com.acme.FooTest> is worse in (FooTest.java:0)");
    }

    @Test
    void renamingTwiceChangesNothingMore() {
        Map<String, String> renames = Map.of("com.acme.Foo", "com.acme.FooTest");
        String once = renamed("Method <com.acme.Foo.bar()> is bad in (Foo.java:12)", renames);

        assertThat(renamed(once, renames)).isEqualTo(once);
    }
}
