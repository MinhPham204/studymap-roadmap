package com.techmap.classes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.server.ServletWebServerFactory;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP business APIs, isolated Mongo/Redis and browser. Gateway identity/profile boundaries are test-only. */
@SpringBootTest(classes = ClassroomBrowserE2ETest.Application.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.servlet.context-path=", "spring.boot.admin.client.enabled=false"})
@EnabledIfEnvironmentVariable(named = "CLASSES_BROWSER_E2E", matches = "true")
@DirtiesContext
class ClassroomBrowserE2ETest {
    static final String DATABASE = "classes_browser_" + UUID.randomUUID().toString().replace("-", "");
    static final String STREAM = DATABASE + "_stream";
    @org.springframework.test.context.DynamicPropertySource static void properties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("notification.stream.key", () -> STREAM);
    }
    @Configuration @EnableWebMvc
    @Import({ClassController.class, ClassGroupController.class, ClassAnnouncementController.class, ClassAuditController.class,
            ClassService.class, ClassGroupService.class, ClassAnnouncementService.class, ClassAuditService.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class, NotificationStreamPublisher.class})
    static class Application {
        @Bean ServletWebServerFactory factory() throws Exception {
            var factory = new TomcatServletWebServerFactory(0); factory.setAddress(java.net.InetAddress.getByName("127.0.0.1")); return factory;
        }
        @Bean DispatcherServlet dispatcherServlet() { return new DispatcherServlet(); }
        @Bean DispatcherServletRegistrationBean registration(DispatcherServlet dispatcher) { return new DispatcherServletRegistrationBean(dispatcher, "/"); }
        @Bean(destroyMethod = "close") MongoClient mongoClient() { return MongoClients.create(Objects.requireNonNull(System.getenv("C1_TEST_MONGO_URI"))); }
        @Bean MongoTemplate mongo(MongoClient client) { return new MongoTemplate(client, DATABASE); }
        @Bean LettuceConnectionFactory redisFactory() {
            return new LettuceConnectionFactory(Objects.requireNonNull(System.getenv("C2_TEST_REDIS_HOST")), Integer.parseInt(Objects.requireNonNull(System.getenv("C2_TEST_REDIS_PORT"))));
        }
        @Bean StringRedisTemplate redis(LettuceConnectionFactory factory) { return new StringRedisTemplate(factory); }
        @Bean ObjectMapper mapper() { return new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS); }
        @Bean WebMvcConfigurer json(ObjectMapper mapper) { return new WebMvcConfigurer() {
            @Override public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
                converters.stream().filter(c -> c instanceof MappingJackson2HttpMessageConverter).forEach(c -> ((MappingJackson2HttpMessageConverter)c).setObjectMapper(mapper));
            }
        }; }
        @Bean IProfileGrpcClient profiles() {
            var client = mock(IProfileGrpcClient.class);
            when(client.getUserProfiles(anyList())).thenReturn(Map.of("teacher-e2e", com.memap.grpc.profile.UserProfileData.newBuilder().setDisplayName("Teacher Lan").build()));
            return client;
        }
    }
    @LocalServerPort int port;
    @Autowired MongoTemplate mongo;
    @Autowired StringRedisTemplate redis;

    @Test void browserUsesRealBusinessApisAndReloadsPersistedData() throws Exception {
        assertThat(mongo.getDb().getName()).isEqualTo(DATABASE);
        Path root = Path.of(System.getProperty("user.dir")).getParent();
        Path change = root.resolve("openspec/changes/improve-classroom-announcements-settings");
        Path harness = root.resolve("memap-frontend/classroom-e2e-check.html");
        Path log = Files.createTempFile("classroom-browser-e2e-", ".log");
        Process process = null;
        boolean ownsHarness = false;
        try {
            if (Files.exists(harness)) throw new IllegalStateException("Refusing to replace an existing browser harness");
            Files.copy(change.resolve("classroom-e2e.html.fixture"), harness);
            ownsHarness = true;
            var builder = new ProcessBuilder("node", change.resolve("browser-e2e.cjs").toString()).directory(root.toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("CLASSES_E2E_API", "http://127.0.0.1:" + port);
            process = builder.start();
            boolean finished = process.waitFor(240, TimeUnit.SECONDS);
            if (!finished) stopBrowser(process);
            String output = Files.readString(log); System.out.println(output);
            assertThat(finished).as("Browser run finished").isTrue();
            assertThat(process.exitValue()).as("Browser log: %s", output).isZero();
            assertThat(output).contains("CLASSES_BROWSER_E2E_PASS");
            var events = redis.opsForStream().range(STREAM, org.springframework.data.domain.Range.unbounded());
            assertThat(events).isNotEmpty();
            assertThat(events).allSatisfy(event -> assertThat(event.getValue().toString()).doesNotContain("E2E private body"));
            assertThat(mongo.findAll(Classroom.class)).hasSize(2);
            assertThat(mongo.findAll(ClassAnnouncement.class)).anySatisfy(a -> assertThat(a.getAuditEvents()).isNotEmpty());
        } finally {
            if (process != null) stopBrowser(process);
            if (ownsHarness) Files.deleteIfExists(harness); Files.deleteIfExists(log);
            mongo.getDb().drop(); redis.delete(STREAM);
        }
    }
    private void stopBrowser(Process process) {
        if (process.isAlive()) { process.descendants().forEach(ProcessHandle::destroyForcibly); process.destroyForcibly(); }
    }
}
