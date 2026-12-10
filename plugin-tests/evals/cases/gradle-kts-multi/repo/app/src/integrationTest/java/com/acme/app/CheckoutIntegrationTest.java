package com.acme.app;

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.acme.core.Inventory;
import org.junit.jupiter.api.Test;

class CheckoutIntegrationTest {

    @Test
    void refusesWhatIsOutOfStock() {
        assertFalse(new Checkout(new Inventory()).canBuy("pear", 1));
    }
}
