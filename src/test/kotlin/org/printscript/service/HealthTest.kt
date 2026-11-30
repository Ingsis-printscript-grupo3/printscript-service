package org.printscript.service

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HealthTest(
    @Autowired private val mockMvc: MockMvc,
) {
    @Test
    fun `health reports the service is up`() {
        mockMvc
            .get("/actuator/health")
            .andExpect {
                status { isOk() }
                jsonPath("$.status") { value("UP") }
            }
    }

    // the path the image HEALTHCHECK points at: liveness ignores dependencies, so a Redis
    // outage does not make Swarm restart a service that is actually fine
    @Test
    fun `liveness reports the service is up`() {
        mockMvc
            .get("/actuator/health/liveness")
            .andExpect {
                status { isOk() }
                jsonPath("$.status") { value("UP") }
            }
    }
}
