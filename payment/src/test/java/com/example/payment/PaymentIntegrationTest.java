package com.example.payment;

import com.example.payment.client.OrderServiceClient;
import com.example.payment.config.JwtProperties;
import com.example.payment.dto.OrderSummaryResponse;
import com.example.payment.exception.ServiceUnavailableException;
import com.example.payment.repository.PaymentRepository;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:paymenttestdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "app.jwt.secret=Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla",
        "app.jwt.secret-base64=true"
})
class PaymentIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private PaymentRepository paymentRepository;

    @MockitoBean
    private OrderServiceClient orderServiceClient;

    private MockMvc mockMvc;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
        paymentRepository.deleteAll();
    }

    @Test
    void unauthenticatedRequestShouldReturn401() throws Exception {
        mockMvc.perform(get("/api/payments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void processCardPaymentShouldSucceedSyncOrderEnforceOwnershipAndRejectDuplicate() throws Exception {
        String userToken = generateToken("buyer@example.com", List.of("USER"));
        String otherUserToken = generateToken("other@example.com", List.of("USER"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(100L)
                .orderNumber("ORD-ABC123456789")
                .userEmail("buyer@example.com")
                .status("PENDING")
                .totalAmount(new BigDecimal("299.99"))
                .build();

        when(orderServiceClient.getOrderById(100L, userToken)).thenReturn(order);
        when(orderServiceClient.updateOrderStatus(100L, "CONFIRMED")).thenReturn(true);

        MvcResult createResult = mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", "idem-order-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 100,
                                  "paymentMethod": "CARD",
                                  "cardNumber": "4111-1111-1111-4242"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentReference").isNotEmpty())
                .andExpect(jsonPath("$.orderId").value(100))
                .andExpect(jsonPath("$.orderNumber").value("ORD-ABC123456789"))
                .andExpect(jsonPath("$.userEmail").value("buyer@example.com"))
                .andExpect(jsonPath("$.amount").value(299.99))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.cardLast4").value("4242"))
                .andExpect(jsonPath("$.orderSynced").value(true))
                .andReturn();

        JsonNode created = jsonMapper.readTree(createResult.getResponse().getContentAsString());
        long paymentId = created.get("id").asLong();
        String paymentRef = created.get("paymentReference").asText();

        verify(orderServiceClient).updateOrderStatus(100L, "CONFIRMED");

        // Idempotent retry with same Idempotency-Key returns existing payment without re-charging
        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .header("Idempotency-Key", "idem-order-100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 100,
                                  "paymentMethod": "CARD",
                                  "cardNumber": "4111-1111-1111-4242"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(paymentId))
                .andExpect(jsonPath("$.paymentReference").value(paymentRef));

        verify(orderServiceClient, times(1)).getOrderById(100L, userToken);

        // Duplicate payment attempt for same order without idempotency key returns 409 Conflict
        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 100,
                                  "paymentMethod": "UPI",
                                  "upiId": "buyer@okaxis"
                                }
                                """))
                .andExpect(status().isConflict());

        // Owner can query by id, reference, orderId, and history
        mockMvc.perform(get("/api/payments/{id}", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value(paymentRef));

        mockMvc.perform(get("/api/payments/reference/{ref}", paymentRef)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(paymentId));

        mockMvc.perform(get("/api/payments/order/{orderId}", 100L)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        // Another non-admin user cannot view or refund the payment
        mockMvc.perform(get("/api/payments/{id}", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherUserToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/payments/{id}/refund", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherUserToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void failedPaymentShouldAllowRetryAndEventuallySucceed() throws Exception {
        String userToken = generateToken("retry@example.com", List.of("USER"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(200L)
                .orderNumber("ORD-RETRY200")
                .userEmail("retry@example.com")
                .status("PENDING")
                .totalAmount(new BigDecimal("75.00"))
                .build();

        when(orderServiceClient.getOrderById(200L, userToken)).thenReturn(order);
        when(orderServiceClient.updateOrderStatus(200L, "CONFIRMED")).thenReturn(true);

        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 200,
                                  "paymentMethod": "CARD",
                                  "cardNumber": "4111111111110000"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.orderSynced").value(false))
                .andExpect(jsonPath("$.failureReason").isNotEmpty());

        verify(orderServiceClient, never()).updateOrderStatus(200L, "CONFIRMED");

        // Retry with valid card succeeds
        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 200,
                                  "paymentMethod": "CARD",
                                  "cardNumber": "4111111111111111"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderSynced").value(true));

        assertThat(paymentRepository.findByOrderIdOrderByCreatedAtDesc(200L)).hasSize(2);
    }

    @Test
    void nonPendingOrderShouldReturn409Conflict() throws Exception {
        String userToken = generateToken("cancelled@example.com", List.of("USER"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(300L)
                .orderNumber("ORD-CANCELLED")
                .userEmail("cancelled@example.com")
                .status("CANCELLED")
                .totalAmount(new BigDecimal("49.00"))
                .build();

        when(orderServiceClient.getOrderById(300L, userToken)).thenReturn(order);

        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 300,
                                  "paymentMethod": "WALLET"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Order cannot be paid in status: CANCELLED"));
    }

    @Test
    void partialAndFullRefundShouldUpdateBalancesAndCancelOrderWhenRequested() throws Exception {
        String userToken = generateToken("refund@example.com", List.of("USER"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(400L)
                .orderNumber("ORD-REFUND400")
                .userEmail("refund@example.com")
                .status("PENDING")
                .totalAmount(new BigDecimal("100.00"))
                .build();

        when(orderServiceClient.getOrderById(400L, userToken)).thenReturn(order);
        when(orderServiceClient.updateOrderStatus(400L, "CONFIRMED")).thenReturn(true);
        when(orderServiceClient.cancelOrder(400L, userToken)).thenReturn(true);

        MvcResult created = mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 400,
                                  "paymentMethod": "NET_BANKING"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        long paymentId = jsonMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // Partial refund of 40.00
        mockMvc.perform(post("/api/payments/{id}/refund", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amount": 40.00,
                                  "reason": "Item out of stock"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.refundedAmount").value(40.00));

        // Exceeding remaining balance returns 400 Bad Request
        mockMvc.perform(post("/api/payments/{id}/refund", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amount": 70.00
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Remaining refund (omitted amount -> 60.00) with cancelOrder=true
        mockMvc.perform(post("/api/payments/{id}/refund", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cancelOrder": true,
                                  "reason": "Full refund requested"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundedAmount").value(100.00));

        verify(orderServiceClient).cancelOrder(eq(400L), eq(userToken));

        // Further refund returns 409 Conflict
        mockMvc.perform(post("/api/payments/{id}/refund", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isConflict());
    }

    @Test
    void codPaymentAndAdminEndpointsShouldEnforceRoleAndCaptureFlow() throws Exception {
        String userToken = generateToken("cod@example.com", List.of("USER"));
        String adminToken = generateToken("admin@example.com", List.of("ADMIN"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(500L)
                .orderNumber("ORD-COD500")
                .userEmail("cod@example.com")
                .status("PENDING")
                .totalAmount(new BigDecimal("150.00"))
                .build();

        when(orderServiceClient.getOrderById(500L, userToken)).thenReturn(order);
        when(orderServiceClient.updateOrderStatus(500L, "CONFIRMED")).thenReturn(true);

        MvcResult codResult = mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 500,
                                  "paymentMethod": "COD"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.orderSynced").value(true))
                .andReturn();

        long paymentId = jsonMapper.readTree(codResult.getResponse().getContentAsString()).get("id").asLong();

        // Non-admin cannot access admin list or capture endpoint
        mockMvc.perform(get("/api/payments/admin/all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Admin role required"));

        mockMvc.perform(post("/api/payments/{id}/capture", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // Admin filters PENDING payments and captures COD payment
        mockMvc.perform(get("/api/payments/admin/all")
                        .param("status", "PENDING")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(post("/api/payments/{id}/capture", paymentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.paidAt").isNotEmpty());
    }

    @Test
    void orderSyncFailureShouldStillPersistSucceededPaymentWithOrderSyncedFalse() throws Exception {
        String userToken = generateToken("syncfail@example.com", List.of("USER"));

        OrderSummaryResponse order = OrderSummaryResponse.builder()
                .id(600L)
                .orderNumber("ORD-SYNCFAIL600")
                .userEmail("syncfail@example.com")
                .status("PENDING")
                .totalAmount(new BigDecimal("199.00"))
                .build();

        when(orderServiceClient.getOrderById(600L, userToken)).thenReturn(order);
        when(orderServiceClient.updateOrderStatus(600L, "CONFIRMED"))
                .thenThrow(new ServiceUnavailableException("Order service unreachable", null));

        mockMvc.perform(post("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "orderId": 600,
                                  "paymentMethod": "UPI",
                                  "upiId": "syncfail@okicici"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderSynced").value(false));

        verify(orderServiceClient).updateOrderStatus(600L, "CONFIRMED");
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
