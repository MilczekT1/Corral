package com.acme.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.acme.core.Inventory;
import org.junit.jupiter.api.Test;

class CheckoutTest {

    @Test
    void buysWhatIsInStock() throws InterruptedException {
        Inventory inventory = new Inventory();
        inventory.receive("apple", 3);
        Thread.sleep(5);

        assertTrue(new Checkout(inventory).canBuy("apple", 2));
    }
}
