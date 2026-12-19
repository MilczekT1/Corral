package com.acme.app;

import com.acme.core.PriceCalculator;
import java.math.BigDecimal;

public class Checkout {

    private final PriceCalculator calculator = new PriceCalculator();

    public BigDecimal total(BigDecimal net) {
        return calculator.withTax(net);
    }
}
