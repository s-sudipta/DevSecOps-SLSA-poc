package com.absli.poc.policy.service;

import com.absli.poc.policy.dto.CreatePolicyRequest;
import com.absli.poc.policy.exception.PolicyNotFoundException;
import com.absli.poc.policy.model.Policy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

@Service
public class PolicyService {

    private final Map<String, Policy> store = new ConcurrentHashMap<>();
    private final AtomicInteger sequence = new AtomicInteger(1002);

    public PolicyService() {
        Policy p1 = new Policy(
                "ABSLI-1001",
                "Aarav Sharma",
                "DigiShield Plan",
                new BigDecimal("5000000"),
                "ACTIVE",
                LocalDate.of(2025, 1, 15)
        );
        Policy p2 = new Policy(
                "ABSLI-1002",
                "Meera Nair",
                "Vision LifeIncome Plan",
                new BigDecimal("2500000"),
                "ACTIVE",
                LocalDate.of(2025, 6, 10)
        );
        store.put(p1.policyNumber(), p1);
        store.put(p2.policyNumber(), p2);
    }

    public List<Policy> getAllPolicies() {
        return new ArrayList<>(store.values());
    }

    public Policy getPolicyByNumber(String policyNumber) {
        Policy policy = store.get(policyNumber);
        if (policy == null) {
            throw new PolicyNotFoundException(policyNumber);
        }
        return policy;
    }

    public Policy createPolicy(CreatePolicyRequest request) {
        String policyNumber = "ABSLI-" + sequence.incrementAndGet();
        Policy policy = new Policy(
                policyNumber,
                request.holderName(),
                request.planName(),
                request.sumAssured(),
                "ACTIVE",
                LocalDate.now()
        );
        store.put(policyNumber, policy);
        return policy;
    }
}
