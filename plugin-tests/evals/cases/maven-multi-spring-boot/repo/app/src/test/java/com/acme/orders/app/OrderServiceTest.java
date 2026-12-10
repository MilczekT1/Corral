package com.acme.orders.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class OrderServiceTest {

    @Test
    void placesAnOrderWithTheConfiguredLimit() {
        OrdersProperties properties = new OrdersProperties();
        properties.setMaxItems(3);
        OrderService service = new OrderService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "properties", properties);

        assertEquals(3, service.place("1").total().intValue());
    }
}
