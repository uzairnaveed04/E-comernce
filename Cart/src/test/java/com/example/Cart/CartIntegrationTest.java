package com.example.Cart;

import com.example.Cart.client.ProductServiceClient;
import com.example.Cart.config.JwtProperties;
import com.example.Cart.dto.ProductSummaryResponse;
import com.example.Cart.exception.ResourceNotFoundException;
import com.example.Cart.exception.ServiceUnavailableException;
import com.example.Cart.repository.CartRepository;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:carttestdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.jwt.secret=Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla",
        "app.jwt.secret-base64=true"
})
class CartIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private CartRepository cartRepository;

    @MockitoBean
    private ProductServiceClient productServiceClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
        cartRepository.deleteAll();
    }

    @Test
    void unauthenticatedAndInvalidJwtRequestsShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication required"));

        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.token.here")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":1,\"quantity\":2}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void fullCartLifecycleAndUserIsolationShouldWork() throws Exception {
        String aliceToken = generateHs384Token("alice@example.com", List.of("USER"));
        String bobToken = generateHs384Token("bob@example.com", List.of("ROLE_USER"));

        when(productServiceClient.getProductById(10L)).thenReturn(
                ProductSummaryResponse.builder()
                        .id(10L)
                        .name("Mechanical Keyboard")
                        .price(new BigDecimal("120.00"))
                        .stockQuantity(5)
                        .imageUrl("/uploads/kb.png")
                        .build()
        );

        // Initial empty cart
        mockMvc.perform(get("/api/cart")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userEmail").value("alice@example.com"))
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0));

        // Add 2 keyboards
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":10,\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productName").value("Mechanical Keyboard"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].subtotal").value(240.00))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.totalAmount").value(240.00));

        // Add 1 more of same product -> increments to 3
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":10,\"quantity\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(3))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalAmount").value(360.00));

        // Bob's cart remains empty (user isolation)
        mockMvc.perform(get("/api/cart")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0));

        // Update quantity to 4
        mockMvc.perform(put("/api/cart/items/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(4))
                .andExpect(jsonPath("$.totalAmount").value(480.00));

        // Validate/refresh cart when price changes to 125.00
        when(productServiceClient.getProductById(10L)).thenReturn(
                ProductSummaryResponse.builder()
                        .id(10L)
                        .name("Mechanical Keyboard")
                        .price(new BigDecimal("125.00"))
                        .stockQuantity(5)
                        .imageUrl("/uploads/kb.png")
                        .build()
        );

        mockMvc.perform(post("/api/cart/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitPrice").value(125.00))
                .andExpect(jsonPath("$.totalAmount").value(500.00));

        // Remove single item
        mockMvc.perform(delete("/api/cart/items/10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalItems").value(0));

        // Clear cart returns 204
        mockMvc.perform(delete("/api/cart")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void errorCasesShouldReturnProperHttpStatuses() throws Exception {
        String userToken = generateHs384Token("buyer@example.com", List.of("USER"));

        // Product not found -> 404
        when(productServiceClient.getProductById(999L))
                .thenThrow(new ResourceNotFoundException("Product not found with id: 999"));

        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":999,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        // Insufficient stock -> 409
        when(productServiceClient.getProductById(20L)).thenReturn(
                ProductSummaryResponse.builder()
                        .id(20L)
                        .name("Mouse")
                        .price(new BigDecimal("45.00"))
                        .stockQuantity(2)
                        .build()
        );

        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":20,\"quantity\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // Product service down -> 503
        when(productServiceClient.getProductById(30L))
                .thenThrow(new ServiceUnavailableException("Product service is unavailable", null));

        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":30,\"quantity\":1}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));

        // Validation error -> 400
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":20,\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.quantity").exists());
    }

    private String generateHs384Token(String subject, List<String> roles) {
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


