package com.example.crmsync.crm;

import com.example.crmsync.order.Order;

import java.math.BigDecimal;

/** Shape the CRM expects for PUT /crm/v1/deals/{externalId}. Mapping lives here, in one place. */
public record CrmDealPayload(String externalId, String title, BigDecimal amount, String currency, String stage,
                             Contact contact) {

    public record Contact(String name, String email) {
    }

    public static CrmDealPayload from(Order order) {
        return new CrmDealPayload(
                order.getExternalRef(),
                "Order " + order.getExternalRef(),
                BigDecimal.valueOf(order.getAmountMinor()).movePointLeft(2),
                order.getCurrency(),
                order.getStatus().crmStage(),
                new Contact(order.getCustomerName(), order.getCustomerEmail()));
    }
}
