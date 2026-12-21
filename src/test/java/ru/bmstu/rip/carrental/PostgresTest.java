package ru.bmstu.rip.carrental;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class PostgresTest {
    @Autowired protected StringRedisTemplate redis;
    @Autowired private EntityManagerFactory entityManagerFactory;

    protected long statementCount() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics().getPrepareStatementCount();
    }

    @DynamicPropertySource
    static void configureRedis(DynamicPropertyRegistry registry) {
        String host = System.getenv("TEST_REDIS_HOST");
        if (host == null || host.isBlank()) {
            var redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
            redis.start();
            registry.add("spring.data.redis.host", redis::getHost);
            registry.add("spring.data.redis.port", redis::getFirstMappedPort);
        } else {
            registry.add("spring.data.redis.host", () -> host);
            registry.add("spring.data.redis.port", () -> System.getenv().getOrDefault("TEST_REDIS_PORT", "6379"));
        }
    }
}
