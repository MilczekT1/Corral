package com.acme.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class InventoryTest {

    @Test
    void addsUpWhatIsReceived() {
        Inventory inventory = new Inventory();
        inventory.receive("apple", 2);
        inventory.receive("apple", 3);

        assertEquals(5, inventory.available("apple"));
    }
}
