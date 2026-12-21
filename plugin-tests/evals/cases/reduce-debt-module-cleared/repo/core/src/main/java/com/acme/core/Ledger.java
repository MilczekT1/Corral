package com.acme.core;

import java.math.BigDecimal;

public class Ledger {

    private BigDecimal balance = BigDecimal.ZERO;

    public BigDecimal record(BigDecimal amount) {
        balance = balance.add(amount);
        System.out.println("balance " + balance);
        return balance;
    }
}
