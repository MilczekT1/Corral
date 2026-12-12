package com.acme.shop.api;

import com.acme.shop.db.CartRow;

public class CartResource {

    private final CartRow row;

    public CartResource(CartRow row) {
        this.row = row;
    }

    public long cartId() {
        return row.id();
    }
}
