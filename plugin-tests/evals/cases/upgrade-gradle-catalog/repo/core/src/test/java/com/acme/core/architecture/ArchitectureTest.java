package com.acme.core.architecture;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.github.milczekt1.corral.groups.LoggingRulesGroup;
import io.github.milczekt1.corral.groups.TestingRulesGroup;
import io.github.milczekt1.corral.scope.CurrentModuleLocations;

@AnalyzeClasses(locations = CurrentModuleLocations.class)
class ArchitectureTest {

    @ArchTest
    static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);

    @ArchTest
    static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);
}
