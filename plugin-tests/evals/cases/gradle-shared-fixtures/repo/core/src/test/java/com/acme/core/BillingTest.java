package com.acme.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BillingTest {

    @Test
    void describesTheLegacyName() {
        assertEquals("legacy", new Billing().describe());
    }
}
