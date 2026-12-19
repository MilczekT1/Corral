package com.acme.app;

import com.acme.core.Inventory;

public class Checkout {

    private final Inventory inventory;

    public Checkout(Inventory inventory) {
        this.inventory = inventory;
    }

    public boolean canBuy(String sku, int quantity) {
        return inventory.available(sku) >= quantity;
    }
}
