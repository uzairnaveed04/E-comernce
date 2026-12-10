package com.example.oder;

import com.example.oder.client.CartServiceClient;
import com.example.oder.client.ProductServiceClient;
import com.example.oder.config.JwtProperties;
import com.example.oder.dto.CartItemSummaryResponse;
import com.example.oder.dto.CartSummaryResponse;
import com.example.oder.dto.ProductSummaryResponse;
import com.example.oder.exception.InsufficientStockException;
import com.example.oder.repository.OrderRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:ordertestdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "app.jwt.secret=Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla",
        "app.jwt.secret-base64=true"
})
class OrderIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private OrderRepository orderRepository;

    @MockitoBean
    private ProductServiceClient productServiceClient;

    @MockitoBean
    private CartServiceClient cartServiceClient;

    private MockMvc mockMvc;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
        orderRepository.deleteAll();
    }

    @Test
    void unauthenticatedRequestShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void placeDirectOrderAndVerifyHistoryOwnershipAndCancel() throws Exception {
        String userToken = generateToken("buyer@example.com", List.of("USER"));
        String otherUserToken = generateToken("other@example.com", List.of("USER"));

        ProductSummaryResponse phone = ProductSummaryResponse.builder()
                .id(10L)
                .name("Pixel Phone")
                .price(new BigDecimal("699.99"))
                .stockQuantity(7)
                .imageUrl("/uploads/phone.png")
                .build();

        when(productServiceClient.reserveStock(eq(10L), eq(3), eq(userToken))).thenReturn(phone);
        when(productServiceClient.releaseStock(eq(10L), eq(3), eq(userToken))).thenReturn(phone);

        // Duplicate productId entries (2 + 1) should be aggregated to quantity=3
        MvcResult createResult = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shippingAddress": "123 Market St, San Francisco, CA",
                                  "notes": "Leave at front door",
                                  "items": [
                                    {"productId": 10, "quantity": 2},
                                    {"productId": 10, "quantity": 1}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderNumber").isNotEmpty())
                .andExpect(jsonPath("$.userEmail").value("buyer@example.com"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalAmount").value(2099.97))
                .andExpect(jsonPath("$.items[0].productName").value("Pixel Phone"))
                .andReturn();

        JsonNode createdJson = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        long orderId = createdJson.get("id").asLong();
        String orderNumber = createdJson.get("orderNumber").asText();

        // Owner can fetch by ID and orderNumber and list in history
        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNumber").value(orderNumber));

        mockMvc.perform(get("/api/orders/number/{orderNumber}", orderNumber)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(orderId));

        // Another non-admin user cannot view or cancel the order
        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherUserToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/orders/{id}/cancel", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherUserToken))
                .andExpect(status().isForbidden());

        // Owner cancels order -> releases stock
        mockMvc.perform(post("/api/orders/{id}/cancel", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        verify(productServiceClient).releaseStock(10L, 3, userToken);

        // Cancelling an already cancelled order returns 409 Conflict
        mockMvc.perform(post("/api/orders/{id}/cancel", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict());
    }

    @Test
    void checkoutFromCartShouldReserveStockAndClearCart() throws Exception {
        String userToken = generateToken("cartbuyer@example.com", List.of("USER"));

        CartSummaryResponse cart = CartSummaryResponse.builder()
                .cartId(1L)
                .userEmail("cartbuyer@example.com")
                .items(List.of(
                        CartItemSummaryResponse.builder().productId(5L).quantity(2).build(),
                        CartItemSummaryResponse.builder().productId(6L).quantity(1).build()
                ))
                .totalItems(3)
                .build();

        ProductSummaryResponse laptop = ProductSummaryResponse.builder()
                .id(5L)
                .name("Laptop")
                .price(new BigDecimal("1000.00"))
                .stockQuantity(8)
                .build();

        ProductSummaryResponse mouse = ProductSummaryResponse.builder()
                .id(6L)
                .name("Mouse")
                .price(new BigDecimal("50.00"))
                .stockQuantity(19)
                .build();

        when(cartServiceClient.getCart(userToken)).thenReturn(cart);
        when(productServiceClient.reserveStock(5L, 2, userToken)).thenReturn(laptop);
        when(productServiceClient.reserveStock(6L, 1, userToken)).thenReturn(mouse);

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shippingAddress": "742 Evergreen Terrace"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalAmount").value(2050.00))
                .andExpect(jsonPath("$.items.length()").value(2));

        verify(cartServiceClient).clearCart(userToken);
    }

    @Test
    void emptyCartCheckoutShouldReturn400() throws Exception {
        String userToken = generateToken("empty@example.com", List.of("USER"));
        when(cartServiceClient.getCart(userToken)).thenReturn(
                CartSummaryResponse.builder().userEmail("empty@example.com").items(List.of()).build()
        );

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shippingAddress": "742 Evergreen Terrace"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cannot place order because your shopping cart is empty"));
    }

    @Test
    void partialStockFailureShouldCompensatePreviouslyReservedStock() throws Exception {
        String userToken = generateToken("saga@example.com", List.of("USER"));

        ProductSummaryResponse first = ProductSummaryResponse.builder()
                .id(1L)
                .name("Keyboard")
                .price(new BigDecimal("120.00"))
                .stockQuantity(4)
                .build();

        when(productServiceClient.reserveStock(1L, 2, userToken)).thenReturn(first);
        when(productServiceClient.reserveStock(2L, 5, userToken))
                .thenThrow(new InsufficientStockException("Insufficient stock for product id: 2"));

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shippingAddress": "101 Main St",
                                  "items": [
                                    {"productId": 1, "quantity": 2},
                                    {"productId": 2, "quantity": 5}
                                  ]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        verify(productServiceClient).releaseStock(1L, 2, userToken);
        assertThat(orderRepository.count()).isZero();
    }

    @Test
    void adminEndpointsRequireAdminRoleAndManageLifecycle() throws Exception {
        String userToken = generateToken("customer@example.com", List.of("USER"));
        String adminToken = generateToken("admin@example.com", List.of("ADMIN"));

        ProductSummaryResponse item = ProductSummaryResponse.builder()
                .id(20L)
                .name("Monitor")
                .price(new BigDecimal("300.00"))
                .stockQuantity(9)
                .build();
        when(productServiceClient.reserveStock(20L, 1, userToken)).thenReturn(item);

        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shippingAddress": "500 Elm St",
                                  "items": [{"productId": 20, "quantity": 1}]
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        long orderId = jsonMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Non-admin blocked from admin endpoints
        mockMvc.perform(get("/api/orders/admin/all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Admin role required"));

        mockMvc.perform(patch("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isForbidden());

        // Admin views all and transitions PENDING -> CONFIRMED -> SHIPPED -> DELIVERED
        mockMvc.perform(get("/api/orders/admin/all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(patch("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(patch("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHIPPED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED"));

        // Shipped order cannot be cancelled
        mockMvc.perform(post("/api/orders/{id}/cancel", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict());

        mockMvc.perform(patch("/api/orders/{id}/status", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    private String generateToken(String subject, List<String> roles) {
        byte[] keyBytes = Decoders.BASE64.decode(jwtProperties.getSecret().trim());
        SecretKey key = Keys.hmacShaKeyFor(keyBytes);
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(subject)
                .claim("roles", roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key, Jwts.SIG.HS384)
                .compact();
    }
}
