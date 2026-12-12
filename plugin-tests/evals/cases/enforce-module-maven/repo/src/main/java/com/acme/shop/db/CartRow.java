package com.acme.shop.db;

public class CartRow {

    private final long id;

    public CartRow(long id) {
        this.id = id;
    }

    public long id() {
        return id;
    }
}
