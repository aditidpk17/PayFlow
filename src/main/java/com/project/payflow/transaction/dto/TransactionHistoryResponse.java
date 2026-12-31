package com.project.payflow.transaction.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionHistoryResponse (
     Long transactionId,
     String type,
     BigDecimal amount,
     String status,
     Instant createdAt
) {}
