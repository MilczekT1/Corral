package com.acme.shop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.acme.shop.db.CartRow;
import com.acme.shop.web.CartPage;
import org.junit.jupiter.api.Test;

class CartPageTest {

    @Test
    void titlesThePageWithTheCartId() {
        assertEquals("Cart 7", new CartPage(new CartRow(7)).title());
    }
}
