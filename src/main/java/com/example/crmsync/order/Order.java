package com.example.crmsync.order;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Stable id shared with the CRM; used as the upsert key there. */
    @Column(nullable = false, unique = true)
    private String externalRef;

    @Column(nullable = false)
    private String customerName;

    @Column(nullable = false)
    private String customerEmail;

    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.NEW;

    private String crmDealId;

    private Instant crmSyncedAt;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private Instant updatedAt;

    @Version
    private long version;

    protected Order() {
    }

    public Order(String externalRef, String customerName, String customerEmail, long amountMinor, String currency) {
        this.externalRef = externalRef;
        this.customerName = customerName;
        this.customerEmail = customerEmail;
        this.amountMinor = amountMinor;
        this.currency = currency;
    }

    public void changeStatus(OrderStatus next) {
        if (status == OrderStatus.CANCELLED && next != OrderStatus.CANCELLED) {
            throw new IllegalStateException("Order " + externalRef + " is cancelled");
        }
        status = next;
        updatedAt = Instant.now();
    }

    public void recordCrmSync(String dealId) {
        this.crmDealId = dealId;
        this.crmSyncedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getExternalRef() { return externalRef; }
    public String getCustomerName() { return customerName; }
    public String getCustomerEmail() { return customerEmail; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public OrderStatus getStatus() { return status; }
    public String getCrmDealId() { return crmDealId; }
    public Instant getCrmSyncedAt() { return crmSyncedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
