package com.acme.core;

public class InventoryServiceImpl {

    private final Inventory inventory = new Inventory();

    public int stockOf(String sku) {
        return inventory.available(sku);
    }
}
