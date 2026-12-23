package com.absli.poc.policy.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Policy(
        String policyNumber,
        String holderName,
        String planName,
        BigDecimal sumAssured,
        String status,
        LocalDate startDate
) {
}
