package com.acme.shop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class CartTest {

    @Test
    void addsUpThePrices() throws InterruptedException {
        Cart cart = new Cart();
        cart.add(BigDecimal.ONE);
        Thread.sleep(5);
        cart.add(BigDecimal.TEN);

        assertEquals(new BigDecimal("11"), cart.total());
    }
}
