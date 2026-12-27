package com.acme.architecture.naming;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.github.milczekt1.corral.DocumentedRule;
import io.github.milczekt1.corral.doc.RuleDoc;

public final class NoImplSuffixRule implements DocumentedRule {

    static final RuleDoc DOC = RuleDoc.builder()
            .id("acme.no-impl-suffix")
            .why("A class named after its interface plus Impl says nothing about what it does.")
            .howToFix("Name the class after what makes this implementation different.")
            .build();

    static final ArchRule DEFINITION = noClasses().that().resideInAPackage("com.acme..")
            .should().haveSimpleNameEndingWith("Impl");

    @ArchTest
    public static final ArchRule rule = new NoImplSuffixRule().guard();

    private NoImplSuffixRule() {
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
