package com.project.payflow.wallet.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record WalletTransferRequest(
        @NotNull @Positive Long fromCustomerId,
        @NotNull @Positive Long toCustomerId,
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount
) {}
