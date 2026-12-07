package com.example.crmsync.order;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

public final class OrderDtos {

    private OrderDtos() {
    }

    public record CreateOrderRequest(@NotBlank String customerName,
                                     @NotBlank @Email String customerEmail,
                                     @Min(1) long amountMinor,
                                     @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {
    }

    public record OrderView(Long id, String externalRef, String customerName, String customerEmail,
                            long amountMinor, String currency, OrderStatus status, String crmDealId,
                            Instant crmSyncedAt, Instant createdAt) {
        public static OrderView of(Order o) {
            return new OrderView(o.getId(), o.getExternalRef(), o.getCustomerName(), o.getCustomerEmail(),
                    o.getAmountMinor(), o.getCurrency(), o.getStatus(), o.getCrmDealId(), o.getCrmSyncedAt(),
                    o.getCreatedAt());
        }
    }
}
