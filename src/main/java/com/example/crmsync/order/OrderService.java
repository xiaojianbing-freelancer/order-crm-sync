package com.example.crmsync.order;

import com.example.crmsync.order.OrderDtos.CreateOrderRequest;
import com.example.crmsync.outbox.OutboxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final OutboxService outbox;

    public OrderService(OrderRepository orders, OutboxService outbox) {
        this.orders = orders;
        this.outbox = outbox;
    }

    /**
     * The order row and its outbox event are written in ONE local transaction. There is no remote call
     * here, so a CRM outage can never lose an order or block checkout.
     */
    @Transactional
    public Order create(CreateOrderRequest req) {
        String ref = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Order order = orders.save(new Order(ref, req.customerName(), req.customerEmail(), req.amountMinor(),
                req.currency()));
        outbox.enqueueUpsert(order);
        return order;
    }

    @Transactional
    public Order changeStatus(long id, OrderStatus status) {
        Order order = get(id);
        order.changeStatus(status);
        outbox.enqueueUpsert(order);
        return order;
    }

    /** Status changes coming FROM the CRM are applied without a new outbox event, to avoid sync loops. */
    @Transactional
    public boolean applyCrmStage(String externalRef, OrderStatus status) {
        return orders.findByExternalRef(externalRef).map(order -> {
            if (order.getStatus() != status) {
                order.changeStatus(status);
            }
            return true;
        }).orElse(false);
    }

    @Transactional(readOnly = true)
    public Order get(long id) {
        return orders.findById(id).orElseThrow(() -> new NoSuchElementException("Order " + id + " not found"));
    }
}
