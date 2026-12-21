package com.acme.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PricingChecks {

    @Test
    void chargesMoreThanTheNetPrice() throws InterruptedException {
        Thread.sleep(10);
        assertTrue(new Checkout().total(BigDecimal.TEN).compareTo(BigDecimal.TEN) > 0);
    }
}
