package com.example.crmsync.order;

public enum OrderStatus {
    NEW, CONFIRMED, CANCELLED;

    /** CRM deal stage that represents this order status. */
    public String crmStage() {
        return switch (this) {
            case NEW -> "open";
            case CONFIRMED -> "closed_won";
            case CANCELLED -> "closed_lost";
        };
    }
}
