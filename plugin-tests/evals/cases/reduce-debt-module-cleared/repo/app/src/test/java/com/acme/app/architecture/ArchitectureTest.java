package com.acme.app.architecture;

import com.acme.architecture.ArchitectureRules;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.github.milczekt1.corral.rules.testing.testclassnamingconvention.TestClassNamingConventionRule;
import io.github.milczekt1.corral.scope.CurrentModuleLocations;

@AnalyzeClasses(locations = CurrentModuleLocations.class)
class ArchitectureTest {

    @ArchTest
    static final ArchTests rules = ArchTests.in(ArchitectureRules.class);

    @ArchTest
    static final ArchTests testClassNaming = ArchTests.in(TestClassNamingConventionRule.class);
}
