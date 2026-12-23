package com.absli.poc.policy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record CreatePolicyRequest(
        @NotBlank(message = "Holder name is required")
        String holderName,

        @NotBlank(message = "Plan name is required")
        String planName,

        @NotNull(message = "Sum assured is required")
        @Positive(message = "Sum assured must be greater than zero")
        BigDecimal sumAssured
) {
}
