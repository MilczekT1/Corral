package com.acme.shop.web;

import com.acme.shop.db.CartRow;

public class CartPage {

    private final CartRow row;

    public CartPage(CartRow row) {
        this.row = row;
    }

    public String title() {
        return "Cart " + row.id();
    }
}
