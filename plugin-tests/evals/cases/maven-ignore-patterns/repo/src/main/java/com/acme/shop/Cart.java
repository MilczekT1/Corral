package com.acme.shop;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class Cart {

    private final List<BigDecimal> prices = new ArrayList<>();

    public void add(BigDecimal price) {
        System.out.println("adding " + price);
        prices.add(price);
    }

    public BigDecimal total() {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal price : prices) {
            total = total.add(price);
        }
        return total;
    }

    public BigDecimal discount() {
        return total().multiply(new BigDecimal(0.1));
    }
}
