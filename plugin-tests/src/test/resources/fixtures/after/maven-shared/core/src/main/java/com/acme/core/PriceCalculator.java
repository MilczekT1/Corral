package com.acme.core;

import java.math.BigDecimal;

public class PriceCalculator {

    public BigDecimal withTax(BigDecimal net) {
        System.out.println("pricing " + net);
        return net.add(net.multiply(new BigDecimal(0.23)));
    }
}
