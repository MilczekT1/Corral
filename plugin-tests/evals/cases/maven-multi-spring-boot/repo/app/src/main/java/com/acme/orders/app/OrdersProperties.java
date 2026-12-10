package com.acme.orders.app;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orders")
public class OrdersProperties {

    private int maxItems = 10;

    public int getMaxItems() {
        return maxItems;
    }

    public void setMaxItems(int maxItems) {
        this.maxItems = maxItems;
    }
}
