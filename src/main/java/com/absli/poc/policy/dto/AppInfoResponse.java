package com.absli.poc.policy.dto;

public record AppInfoResponse(
        String service,
        String version,
        String environment,
        boolean secretConfigured
) {
}
