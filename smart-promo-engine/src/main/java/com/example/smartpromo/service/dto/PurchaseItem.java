package com.example.smartpromo.service.dto;

import java.math.BigDecimal;

public class PurchaseItem {

    private final String productId;
    private final int quantity;
    private final BigDecimal price;

    public PurchaseItem(String productId, int quantity, BigDecimal price) {
        this.productId = productId;
        this.quantity = quantity;
        this.price = price;
    }

    public String getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getPrice() {
        return price;
    }
}

