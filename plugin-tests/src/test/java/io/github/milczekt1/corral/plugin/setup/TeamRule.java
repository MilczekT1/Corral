package io.github.milczekt1.corral.plugin.setup;

final class TeamRule {

    private TeamRule() {
    }

    static String source(String packageName, String className, String id, String definition) {
        return """
                package %1$s;

                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import io.github.milczekt1.corral.DocumentedRule;
                import io.github.milczekt1.corral.doc.RuleDoc;

                public final class %2$s implements DocumentedRule {

                    static final RuleDoc DOC = RuleDoc.builder()
                            .id("%3$s")
                            .why("The team rule %3$s is broken.")
                            .howToFix("Change the code so %3$s holds.")
                            .build();

                    static final ArchRule DEFINITION = %4$s;

                    @ArchTest
                    public static final ArchRule rule = new %2$s().guard();

                    private %2$s() {
                    }

                    @Override
                    public ArchRule definition() {
                        return DEFINITION;
                    }

                    @Override
                    public RuleDoc doc() {
                        return DOC;
                    }
                }
                """.formatted(packageName, className, id, definition);
    }
}
