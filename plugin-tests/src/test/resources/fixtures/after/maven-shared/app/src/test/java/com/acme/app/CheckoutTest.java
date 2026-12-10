package com.acme.app;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class CheckoutTest {

    @Test
    void totalsAnOrder() throws InterruptedException {
        Thread.sleep(10);
        assertNotNull(new Checkout().total(BigDecimal.TEN));
    }
}
