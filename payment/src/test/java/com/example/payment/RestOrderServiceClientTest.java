package com.example.payment;

import com.example.payment.client.RestOrderServiceClient;
import com.example.payment.config.OrderServiceProperties;
import com.example.payment.dto.OrderSummaryResponse;
import com.example.payment.exception.ServiceUnavailableException;
import com.example.payment.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:orderclienttestdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.jwt.secret=Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla",
        "app.jwt.secret-base64=true"
})
class RestOrderServiceClientTest {

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void updateOrderStatusShouldSendPatchWithAdminServiceJwtAndConfirmedPayload() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        OrderServiceProperties props = new OrderServiceProperties();
        props.setBaseUrl("http://localhost:8084");
        RestOrderServiceClient client = new RestOrderServiceClient(builder, props, jwtTokenProvider);

        server.expect(requestTo("http://localhost:8084/api/orders/1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer caller-jwt"))
                .andRespond(withSuccess(
                        "{\"id\":1,\"orderNumber\":\"ORD-1\",\"userEmail\":\"buyer@example.com\",\"status\":\"PENDING\",\"totalAmount\":99.50}",
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo("http://localhost:8084/api/orders/1/status"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().json("{\"status\":\"CONFIRMED\"}"))
                .andExpect(request -> {
                    String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
                    assertThat(authHeader).startsWith("Bearer ");
                    String serviceToken = authHeader.substring("Bearer ".length());
                    assertThat(jwtTokenProvider.validateToken(serviceToken)).isTrue();
                    Authentication auth = jwtTokenProvider.getAuthentication(serviceToken);
                    assertThat(auth.getName()).isEqualTo("payment-service");
                    assertThat(auth.getAuthorities())
                            .extracting(Object::toString)
                            .contains("ROLE_ADMIN");
                })
                .andRespond(withSuccess("{\"id\":1,\"status\":\"CONFIRMED\"}", MediaType.APPLICATION_JSON));

        OrderSummaryResponse order = client.getOrderById(1L, "caller-jwt");
        assertThat(order.getTotalAmount()).isEqualByComparingTo(new BigDecimal("99.50"));

        boolean synced = client.updateOrderStatus(1L, "CONFIRMED");
        assertThat(synced).isTrue();

        server.verify();
    }

    @Test
    void updateOrderStatusShouldThrowAccessDeniedOn403AndServiceUnavailableOn503() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        OrderServiceProperties props = new OrderServiceProperties();
        props.setBaseUrl("http://localhost:8084");
        RestOrderServiceClient client = new RestOrderServiceClient(builder, props, jwtTokenProvider);

        server.expect(requestTo("http://localhost:8084/api/orders/10/status"))
                .andExpect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        server.expect(requestTo("http://localhost:8084/api/orders/11/status"))
                .andExpect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.updateOrderStatus(10L, "CONFIRMED"))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> client.updateOrderStatus(11L, "CONFIRMED"))
                .isInstanceOf(ServiceUnavailableException.class);

        server.verify();
    }
}
