package com.shop.service;

import com.shop.exceptions.OrderProcessingException;
import com.shop.model.Invoice;
import com.shop.model.Order;

public record OrderResult(Order order, Invoice invoice, OrderProcessingException failure) {

    public static OrderResult success(Order order, Invoice invoice) {
        return new OrderResult(order, invoice, null);
    }

    public static OrderResult failed(OrderProcessingException failure) {
        return new OrderResult(failure.getOrder(), null, failure);
    }

    public boolean isSuccess() {
        return failure == null;
    }
}