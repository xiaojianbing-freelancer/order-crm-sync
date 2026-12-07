package com.example.crmsync.order;

import com.example.crmsync.order.OrderDtos.CreateOrderRequest;
import com.example.crmsync.order.OrderDtos.OrderView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderView create(@Valid @RequestBody CreateOrderRequest request) {
        return OrderView.of(service.create(request));
    }

    @GetMapping("/{id}")
    public OrderView get(@PathVariable long id) {
        return OrderView.of(service.get(id));
    }

    @PostMapping("/{id}/confirm")
    public OrderView confirm(@PathVariable long id) {
        return OrderView.of(service.changeStatus(id, OrderStatus.CONFIRMED));
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancel(@PathVariable long id) {
        return OrderView.of(service.changeStatus(id, OrderStatus.CANCELLED));
    }
}
