package com.project.payflow.wallet.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record WalletWithdrawalRequest(
        @NotNull @Positive Long customerId,
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount
) {}
