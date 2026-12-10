package com.acme.orders.core;

import java.math.BigDecimal;

public record Order(String id, BigDecimal total) {
}
