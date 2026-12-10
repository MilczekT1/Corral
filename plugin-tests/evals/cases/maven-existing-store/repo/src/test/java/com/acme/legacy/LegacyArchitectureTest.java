package com.acme.legacy;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

@AnalyzeClasses(packages = "com.acme.legacy")
class LegacyArchitectureTest {

    @ArchTest
    static final ArchRule noAccessToLegacy = FreezingArchRule.freeze(
            noClasses().should().accessClassesThat().haveSimpleName("Legacy"));
}
