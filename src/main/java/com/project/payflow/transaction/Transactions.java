package com.project.payflow.transaction;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "transactions")
public class Transactions {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private BigDecimal amount;
    private Long sourceWalletId;
    private Long destinationWalletId;
    private String transactionType;
    private String status;
    private Instant createdAt;
    private Instant updatedAt;

    public Transactions(){}

    public Transactions(BigDecimal amount, Long sourceWalletId, Long destinationWalletId, String transactionType, String status) {
        this.amount = amount;
        this.sourceWalletId = sourceWalletId;
        this.destinationWalletId = destinationWalletId;
        this.transactionType = transactionType;
        this.status = status;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public BigDecimal getAmount() {
        return amount;
    }


    public Long getSourceWalletId() {
        return sourceWalletId;
    }


    public Long getDestinationWalletId() {
        return destinationWalletId;
    }


    public String getTransactionType() {
        return transactionType;
    }


    public String getStatus() {
        return status;
    }


    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
