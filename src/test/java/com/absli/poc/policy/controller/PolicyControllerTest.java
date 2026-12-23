package com.absli.poc.policy.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.absli.poc.policy.dto.CreatePolicyRequest;
import com.absli.poc.policy.exception.PolicyNotFoundException;
import com.absli.poc.policy.model.Policy;
import com.absli.poc.policy.service.PolicyService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PolicyController.class)
class PolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PolicyService policyService;

    @Test
    void getInfoReturnsServiceMetadata() throws Exception {
        mockMvc.perform(get("/api/v1/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("policy-service"))
                .andExpect(jsonPath("$.secretConfigured").value(false));
    }

    @Test
    void getAllPoliciesReturnsOk() throws Exception {
        List<Policy> policies = List.of(
                new Policy("ABSLI-1001", "Aarav Sharma", "DigiShield Plan",
                        new BigDecimal("5000000"), "ACTIVE", LocalDate.of(2025, 1, 15)),
                new Policy("ABSLI-1002", "Meera Nair", "Vision LifeIncome Plan",
                        new BigDecimal("2500000"), "ACTIVE", LocalDate.of(2025, 6, 10))
        );
        when(policyService.getAllPolicies()).thenReturn(policies);

        mockMvc.perform(get("/api/v1/policies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void getUnknownPolicyReturns404() throws Exception {
        when(policyService.getPolicyByNumber("ABSLI-9999"))
                .thenThrow(new PolicyNotFoundException("ABSLI-9999"));

        mockMvc.perform(get("/api/v1/policies/ABSLI-9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Policy Not Found"));
    }

    @Test
    void createPolicyWithValidBodyReturns201() throws Exception {
        Policy created = new Policy("ABSLI-1003", "Priya Menon", "Vision LifeIncome Plan",
                new BigDecimal("7500000"), "ACTIVE", LocalDate.of(2026, 12, 23));
        when(policyService.createPolicy(any(CreatePolicyRequest.class))).thenReturn(created);

        String body = """
                {
                  "holderName": "Priya Menon",
                  "planName": "Vision LifeIncome Plan",
                  "sumAssured": 7500000
                }
                """;

        mockMvc.perform(post("/api/v1/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyNumber").value("ABSLI-1003"))
                .andExpect(jsonPath("$.holderName").value("Priya Menon"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void createPolicyWithInvalidBodyReturns400() throws Exception {
        String body = """
                {
                  "holderName": "",
                  "planName": "Vision LifeIncome Plan",
                  "sumAssured": -100
                }
                """;

        mockMvc.perform(post("/api/v1/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"))
                .andExpect(jsonPath("$.errors.holderName").exists())
                .andExpect(jsonPath("$.errors.sumAssured").exists());
    }
}
