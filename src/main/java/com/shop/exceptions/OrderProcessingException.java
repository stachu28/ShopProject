package com.shop.exceptions;

import com.shop.model.Order;

public class OrderProcessingException extends RuntimeException {
    private final Order order;

    public OrderProcessingException(Order order, String message, Throwable cause) {
        super(message, cause);
        this.order = order;
    }

    public Order getOrder() { return order; }
}