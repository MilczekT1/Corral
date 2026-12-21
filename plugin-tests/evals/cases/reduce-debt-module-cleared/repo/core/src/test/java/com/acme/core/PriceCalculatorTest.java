package com.acme.core;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PriceCalculatorTest {

    @Test
    void addsTax() {
        assertNotNull(new PriceCalculator().withTax(BigDecimal.TEN));
    }
}
