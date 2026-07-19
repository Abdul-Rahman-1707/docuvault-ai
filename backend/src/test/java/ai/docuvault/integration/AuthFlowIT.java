package ai.docuvault.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end auth flow against real Postgres (pgvector), Kafka, and Redis.
 * Requires Docker. Enable with: RUN_INTEGRATION_TESTS=true mvn verify
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class AuthFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.1"));

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        // Dummy keys: auth flow never calls the model providers.
        registry.add("spring.ai.anthropic.api-key", () -> "test-key");
        registry.add("spring.ai.openai.api-key", () -> "test-key");
    }

    @Autowired
    TestRestTemplate restTemplate;

    @Test
    void registerThenLoginReturnsToken() {
        var registerBody = Map.of(
                "email", "it-user@example.com",
                "password", "s3cure-password",
                "fullName", "Integration Test");
        ResponseEntity<Map> registered = restTemplate.postForEntity("/api/auth/register", registerBody, Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(registered.getBody()).containsKey("token");

        var loginBody = Map.of("email", "it-user@example.com", "password", "s3cure-password");
        ResponseEntity<Map> loggedIn = restTemplate.postForEntity("/api/auth/login", loginBody, Map.class);
        assertThat(loggedIn.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loggedIn.getBody()).containsKey("token");
    }

    @Test
    void protectedEndpointRejectsAnonymousRequests() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/documents", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
