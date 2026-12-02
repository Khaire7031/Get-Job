package com.pdk.job.auth.config;

import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles(value = "staging", inheritProfiles = false)
class StagingEndpointGateTest extends ProductionEndpointGateTest {
}
