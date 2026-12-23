package com.absli.poc.policy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.absli.poc.policy.dto.CreatePolicyRequest;
import com.absli.poc.policy.exception.PolicyNotFoundException;
import com.absli.poc.policy.model.Policy;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PolicyServiceTest {

    private PolicyService policyService;

    @BeforeEach
    void setUp() {
        policyService = new PolicyService();
    }

    @Test
    void returnsSeededPolicies() {
        assertThat(policyService.getAllPolicies()).hasSize(2);
    }

    @Test
    void findsExistingPolicy() {
        Policy policy = policyService.getPolicyByNumber("ABSLI-1001");
        assertThat(policy.holderName()).isEqualTo("Aarav Sharma");
        assertThat(policy.status()).isEqualTo("ACTIVE");
    }

    @Test
    void throwsWhenPolicyNotFound() {
        assertThatThrownBy(() -> policyService.getPolicyByNumber("ABSLI-9999"))
                .isInstanceOf(PolicyNotFoundException.class);
    }

    @Test
    void createsNewPolicy() {
        CreatePolicyRequest request = new CreatePolicyRequest(
                "Rohan Verma",
                "DigiShield Plan",
                new BigDecimal("10000000")
        );

        Policy created = policyService.createPolicy(request);

        assertThat(created.policyNumber()).isEqualTo("ABSLI-1003");
        assertThat(created.holderName()).isEqualTo("Rohan Verma");
        assertThat(policyService.getAllPolicies()).hasSize(3);
    }
}
