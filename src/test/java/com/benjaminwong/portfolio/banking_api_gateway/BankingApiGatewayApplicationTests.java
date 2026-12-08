package com.benjaminwong.portfolio.banking_api_gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"jwt.secret=integration-test-only-01234567890123456789",
				"logging.level.banking.http.downstream.gateway=INFO",
				"logging.file.name=target/gateway-test-logs/gateway.log",
				"banking.logging.downstream.file-name=target/gateway-test-logs/gateway-downstream.log"})
class BankingApiGatewayApplicationTests {

	private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
	private static final String SPAN = "00f067aa0ba902b7";
	private static final String PARENT = "00-" + TRACE + "-" + SPAN + "-01";
	private static final Path LOGS = Path.of("target/gateway-test-logs");
	private static final DisposableServer AUTH = HttpServer.create().host("127.0.0.1").port(0)
			.handle((request, response) -> {
				if (request.uri().equals("/register")) {
					response.withConnection(connection -> connection.dispose());
					return Mono.empty();
				}
				if ("true".equals(request.requestHeaders().get("X-Test-Success"))) return response.status(200).send();
				return response.status(401).header("Content-Type", "application/json")
					.header("X-Test-Received-Traceparent", request.requestHeaders().get("traceparent", "missing"))
					.sendString(Mono.just("""
							{"serviceId":"auth-service","code":"B-1001","spanId":"auth-span","data":null}
							"""));
			}).bindNow();
	@LocalServerPort int port;

	@DynamicPropertySource static void upstream(DynamicPropertyRegistry registry) {
		registry.add("AUTH_SERVICE_URL", () -> "http://127.0.0.1:" + AUTH.port());
	}

	@AfterAll static void stopUpstream() { AUTH.disposeNow(); }

	@Test
	void gatewayErrorUsesItsOwnIdentityAndActiveSpan() {
		client().get().uri("/users").header("traceparent", PARENT).exchange().expectStatus().isUnauthorized()
				.expectHeader().valueEquals("WWW-Authenticate", "Bearer")
				.expectBody().jsonPath("$.serviceId").isEqualTo("gateway-service")
				.jsonPath("$.traceId").isEqualTo(TRACE).jsonPath("$.spanId").value(span -> assertThat(span).isNotEqualTo(SPAN));
	}

	@Test void forwardsDownstreamErrorAndPropagatesTraceContext() {
		client().post().uri("/auths/login").header("traceparent", PARENT).exchange().expectStatus().isUnauthorized()
				.expectHeader().value("X-Test-Received-Traceparent", value -> assertThat(value).contains(TRACE).isNotEqualTo(PARENT))
				.expectBody().jsonPath("$.serviceId").isEqualTo("auth-service").jsonPath("$.code").isEqualTo("B-1001")
				.jsonPath("$.spanId").isEqualTo("auth-span");
	}

	@Test void upstreamDisconnectBecomesAGatewayError() throws IOException {
		client().post().uri("/auths/register").exchange().expectStatus().isEqualTo(502)
				.expectBody().jsonPath("$.serviceId").isEqualTo("gateway-service").jsonPath("$.code").isEqualTo("HTTP-502");
		assertThat(Files.readString(LOGS.resolve("gateway-downstream.log"))).contains("failure=", "PrematureCloseException");
	}

	@Test void successfulProxyAttemptIsFlushedToTheDownstreamFile() throws IOException {
		String trace = java.util.UUID.randomUUID().toString().replace("-", "");
		client().post().uri("/auths/login?secret=hidden").header("X-Test-Success", "true")
				.header("traceparent", "00-" + trace + "-" + SPAN + "-01")
				.exchange().expectStatus().isOk();
		String downstream = Files.readString(LOGS.resolve("gateway-downstream.log"));
		assertThat(downstream.lines().toList()).anySatisfy(line ->
				assertThat(line).contains("Downstream HTTP attempt completed", "target=\"auth-service\"", "status=\"200\"", trace));
		assertThat(downstream).doesNotContain("secret=hidden");
		assertThat(Files.readString(LOGS.resolve("gateway.log"))).doesNotContain("Downstream HTTP attempt completed");
	}

	private WebTestClient client() { return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build(); }
}
