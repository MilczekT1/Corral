package com.acme.orders.core;

import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class OrderIds {

    public String next() {
        return UUID.randomUUID().toString();
    }
}
