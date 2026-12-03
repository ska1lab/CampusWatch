package com.campuswatch.module.infra.health;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.module.infra.controller.health.HealthController;
import com.campuswatch.module.infra.controller.health.vo.HealthResponse;
import com.campuswatch.module.infra.service.health.HealthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HealthService healthService;

    @Test
    void returnsHealthContractPayloadWhenUp() throws Exception {
        when(healthService.check())
                .thenReturn(
                        new HealthResponse(
                                "UP",
                                "campuswatch-backend",
                                "2026-11-30T15:00:00Z",
                                "UP"));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("campuswatch-backend"))
                .andExpect(jsonPath("$.timestamp").value("2026-11-30T15:00:00Z"))
                .andExpect(jsonPath("$.database").value("UP"));
    }

    @Test
    void returnsDegradedPayloadWhenDatabaseDown() throws Exception {
        when(healthService.check())
                .thenReturn(
                        new HealthResponse(
                                "DEGRADED",
                                "campuswatch-backend",
                                "2026-11-30T15:00:00Z",
                                "DOWN"));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.database").value("DOWN"));
    }
}
