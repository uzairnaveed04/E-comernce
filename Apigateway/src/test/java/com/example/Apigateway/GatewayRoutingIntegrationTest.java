package com.example.Apigateway;

import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewayRoutingIntegrationTest {

    private static final String SHARED_SECRET =
            "Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla";

    private static HttpServer userServer;
    private static HttpServer productServer;
    private static HttpServer cartServer;
    private static HttpServer orderServer;
    private static HttpServer paymentServer;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private RouteLocator routeLocator;

    @BeforeAll
    static void startMockServices() throws IOException {
        userServer = startEchoServer("user-service");
        productServer = startEchoServer("product-service");
        cartServer = startEchoServer("cart-service");
        orderServer = startEchoServer("order-service");
        paymentServer = startEchoServer("payment-service");
    }

    @AfterAll
    static void stopMockServices() {
        stopServer(userServer);
        stopServer(productServer);
        stopServer(cartServer);
        stopServer(orderServer);
        stopServer(paymentServer);
    }

    @DynamicPropertySource
    static void registerServiceUrls(DynamicPropertyRegistry registry) {
        registry.add("app.jwt.secret", () -> SHARED_SECRET);
        registry.add("app.jwt.secret-base64", () -> "true");
        registry.add("app.services.user-url", () -> "http://localhost:" + userServer.getAddress().getPort());
        registry.add("app.services.product-url", () -> "http://localhost:" + productServer.getAddress().getPort());
        registry.add("app.services.cart-url", () -> "http://localhost:" + cartServer.getAddress().getPort());
        registry.add("app.services.order-url", () -> "http://localhost:" + orderServer.getAddress().getPort());
        registry.add("app.services.payment-url", () -> "http://localhost:" + paymentServer.getAddress().getPort());
    }

    @Test
    void loadsAllConfiguredRoutes() {
        List<String> routeIds = routeLocator.getRoutes()
                .map(Route::getId)
                .collectList()
                .block();

        assertThat(routeIds).containsExactlyInAnyOrder(
                "user-auth-route",
                "user-users-route",
                "product-service-route",
                "cart-service-route",
                "order-service-route",
                "payment-service-route",
                "user-openapi-route",
                "product-openapi-route",
                "cart-openapi-route",
                "order-openapi-route",
                "payment-openapi-route"
        );
    }

    @Test
    void allowsPublicRoutesWithoutToken() {
        webTestClient.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"email\":\"user@example.com\",\"password\":\"secret\"}")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-Request-Id")
                .expectBody()
                .jsonPath("$.service").isEqualTo("user-service")
                .jsonPath("$.path").isEqualTo("/api/auth/login");

        webTestClient.get()
                .uri("/api/products/search?q=phone")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("product-service")
                .jsonPath("$.path").isEqualTo("/api/products/search");

        webTestClient.get()
                .uri("/api/categories")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("product-service")
                .jsonPath("$.path").isEqualTo("/api/categories");
    }

    @Test
    void rejectsProtectedRoutesWhenTokenMissingOrInvalid() {
        webTestClient.get()
                .uri("/api/cart")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.message").isEqualTo("Authentication required");

        webTestClient.post()
                .uri("/api/products")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401);

        webTestClient.post()
                .uri("/api/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.message").isEqualTo("Invalid or expired JWT token");

        String expiredToken = createToken("alice@example.com", List.of("ROLE_USER"), -60);
        webTestClient.get()
                .uri("/api/payments")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void routesAuthenticatedRequestsAndPropagatesUserHeaders() {
        String token = createToken("alice@example.com", List.of("ROLE_USER", "ROLE_ADMIN"), 300);

        assertProtectedRoute("/api/users/me", "user-service", token);
        assertProtectedRoute("/api/cart", "cart-service", token);
        assertProtectedRoute("/api/orders", "order-service", token);
        assertProtectedRoute("/api/payments", "payment-service", token);
    }

    @Test
    void rewritesOpenApiDocsPathToDownstreamService() {
        webTestClient.get()
                .uri("/v3/api-docs/payment-service")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("payment-service")
                .jsonPath("$.path").isEqualTo("/v3/api-docs");
    }

    @Test
    void exposesGatewayServicesOverview() {
        webTestClient.get()
                .uri("/api/gateway/services")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.gateway").isEqualTo("api-gateway")
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.services.user-service").exists()
                .jsonPath("$.services.product-service").exists()
                .jsonPath("$.services.cart-service").exists()
                .jsonPath("$.services.order-service").exists()
                .jsonPath("$.services.payment-service").exists();
    }

    @Test
    void returns404JsonErrorForUnknownRoute() {
        webTestClient.get()
                .uri("/api/unknown-service")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + createToken("alice@example.com", List.of("ROLE_USER"), 300))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_FOUND)
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(404)
                .jsonPath("$.path").isEqualTo("/api/unknown-service");
    }

    @Test
    void returns503JsonErrorWhenDownstreamPortIsClosed() throws IOException {
        HttpServer tempCart = cartServer;
        int port = tempCart.getAddress().getPort();
        tempCart.stop(0);
        try {
            webTestClient.get()
                    .uri("/api/cart")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + createToken("alice@example.com", List.of("ROLE_USER"), 300))
                    .exchange()
                    .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                    .expectHeader().contentType(MediaType.APPLICATION_JSON)
                    .expectBody()
                    .jsonPath("$.status").isEqualTo(503)
                    .jsonPath("$.path").isEqualTo("/api/cart");
        } finally {
            cartServer = startEchoServerOnPort("cart-service", port);
        }
    }

    private void assertProtectedRoute(String path, String expectedService, String token) {
        webTestClient.get()
                .uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-Request-Id")
                .expectBody()
                .jsonPath("$.service").isEqualTo(expectedService)
                .jsonPath("$.path").isEqualTo(path)
                .jsonPath("$.authUser").isEqualTo("alice@example.com")
                .jsonPath("$.authRoles").isEqualTo("ROLE_USER,ROLE_ADMIN")
                .jsonPath("$.hasAuthHeader").isEqualTo(true);
    }

    private static String createToken(String subject, List<String> roles, long ttlSeconds) {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SHARED_SECRET));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(subject)
                .claim("roles", roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key, Jwts.SIG.HS384)
                .compact();
    }

    private static HttpServer startEchoServer(String serviceName) throws IOException {
        return startEchoServerOnPort(serviceName, 0);
    }

    private static HttpServer startEchoServerOnPort(String serviceName, int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String authUser = exchange.getRequestHeaders().getFirst("X-Auth-User");
            String authRoles = exchange.getRequestHeaders().getFirst("X-Auth-Roles");
            boolean hasAuthHeader = exchange.getRequestHeaders().containsKey(HttpHeaders.AUTHORIZATION);
            String json = String.format(
                    "{\"service\":\"%s\",\"path\":\"%s\",\"authUser\":\"%s\",\"authRoles\":\"%s\",\"hasAuthHeader\":%s}",
                    serviceName,
                    path,
                    authUser != null ? authUser : "",
                    authRoles != null ? authRoles : "",
                    hasAuthHeader
            );
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private static void stopServer(HttpServer server) {
        if (server != null) {
            server.stop(0);
        }
    }
}
