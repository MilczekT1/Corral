package com.acme.app;

import org.junit.jupiter.api.Test;

class CheckoutTest {

    @Test
    void pays() {
        new Checkout().pay();
    }
}
