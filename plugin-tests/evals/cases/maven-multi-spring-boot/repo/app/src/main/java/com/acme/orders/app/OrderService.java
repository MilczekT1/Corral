package com.acme.orders.app;

import com.acme.orders.core.Order;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    @Autowired
    private OrdersProperties properties;

    public Order place(String id) {
        return new Order(id, BigDecimal.valueOf(properties.getMaxItems()));
    }
}
