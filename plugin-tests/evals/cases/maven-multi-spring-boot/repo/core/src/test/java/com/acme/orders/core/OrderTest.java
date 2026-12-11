package com.acme.orders.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class OrderTest {

    @Test
    void keepsItsTotal() {
        assertEquals(BigDecimal.TEN, new Order("1", BigDecimal.TEN).total());
    }
}
