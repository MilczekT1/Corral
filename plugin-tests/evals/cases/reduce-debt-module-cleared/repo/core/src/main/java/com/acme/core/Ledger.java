package com.acme.core;

import java.math.BigDecimal;

public class Ledger {

    private BigDecimal balance = BigDecimal.ZERO;

    public BigDecimal record(BigDecimal amount) {
        balance = balance.add(amount);
        System.out.println("balance " + balance);
        return balance;
    }

    public BigDecimal refund(BigDecimal amount) {
        balance = balance.subtract(amount);
        System.out.println("refunded " + amount);
        return balance;
    }

    public BigDecimal close() {
        System.out.println("closing at " + balance);
        BigDecimal closing = balance;
        balance = BigDecimal.ZERO;
        return closing;
    }
}
