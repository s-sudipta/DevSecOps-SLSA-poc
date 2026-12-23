package com.absli.poc.policy.controller;

import com.absli.poc.policy.dto.AppInfoResponse;
import com.absli.poc.policy.dto.CreatePolicyRequest;
import com.absli.poc.policy.model.Policy;
import com.absli.poc.policy.service.PolicyService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PolicyController {

    private final PolicyService policyService;
    private final String appName;
    private final String appVersion;
    private final String environment;
    private final String secretKey;

    public PolicyController(
            PolicyService policyService,
            @Value("${spring.application.name}") String appName,
            @Value("${app.version:0.0.1-SNAPSHOT}") String appVersion,
            @Value("${app.environment:local}") String environment,
            @Value("${app.secret-key:}") String secretKey
    ) {
        this.policyService = policyService;
        this.appName = appName;
        this.appVersion = appVersion;
        this.environment = environment;
        this.secretKey = secretKey;
    }

    @GetMapping("/info")
    public AppInfoResponse getInfo() {
        boolean configured = secretKey != null && !secretKey.isBlank();
        return new AppInfoResponse(appName, appVersion, environment, configured);
    }

    @GetMapping("/policies")
    public List<Policy> getAllPolicies() {
        return policyService.getAllPolicies();
    }

    @GetMapping("/policies/{policyNumber}")
    public Policy getPolicy(@PathVariable String policyNumber) {
        return policyService.getPolicyByNumber(policyNumber);
    }

    @PostMapping("/policies")
    public ResponseEntity<Policy> createPolicy(@Valid @RequestBody CreatePolicyRequest request) {
        Policy created = policyService.createPolicy(request);
        URI location = URI.create("/api/v1/policies/" + created.policyNumber());
        return ResponseEntity.created(location).body(created);
    }
}
