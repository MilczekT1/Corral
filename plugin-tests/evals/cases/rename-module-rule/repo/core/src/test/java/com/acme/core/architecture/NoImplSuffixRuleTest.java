package com.acme.core.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class NoImplSuffixRuleTest {

    @Test
    void keepsItsId() {
        assertEquals("acme.no-impl-suffix", NoImplSuffixRule.DOC.id());
    }
}
