package com.acme.architecture;

import com.acme.architecture.naming.NoImplSuffixRule;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.github.milczekt1.corral.groups.LoggingRulesGroup;
import io.github.milczekt1.corral.groups.TestingRulesGroup;

public final class ArchitectureRules {

    @ArchTest
    public static final ArchTests testing = ArchTests.in(TestingRulesGroup.class);

    @ArchTest
    public static final ArchTests logging = ArchTests.in(LoggingRulesGroup.class);

    @ArchTest
    public static final ArchTests naming = ArchTests.in(NoImplSuffixRule.class);

    private ArchitectureRules() {
    }
}
