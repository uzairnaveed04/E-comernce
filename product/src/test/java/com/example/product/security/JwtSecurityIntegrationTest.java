package com.example.product.security;

import com.example.product.config.JwtProperties;
import com.example.product.repository.CategoryRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:jwttestdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.cache.type=simple",
        "app.opensearch.enabled=false",
        "app.jwt.secret=Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla",
        "app.jwt.secret-base64=true"
})
class JwtSecurityIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private CategoryRepository categoryRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
        categoryRepository.deleteAll();
    }

    @Test
    void jwtPropertiesShouldUseBase64AndValidateHs384Tokens() {
        assertThat(jwtProperties.isSecretBase64()).isTrue();

        String userToken = generateHs384Token("user@example.com", List.of("USER"));
        assertThat(jwtTokenProvider.validateToken(userToken)).isTrue();
        Authentication userAuth = jwtTokenProvider.getAuthentication(userToken);
        assertThat(userAuth.getName()).isEqualTo("user@example.com");
        assertThat(userAuth.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");

        String adminToken = generateHs384Token("admin@example.com", List.of("ROLE_ADMIN"));
        assertThat(jwtTokenProvider.validateToken(adminToken)).isTrue();
        Authentication adminAuth = jwtTokenProvider.getAuthentication(adminToken);
        assertThat(adminAuth.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_ADMIN");

        String mapRoleToken = generateHs384Token("mapped@example.com", List.of(Map.of("authority", "ADMIN")));
        assertThat(jwtTokenProvider.getAuthentication(mapRoleToken).getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void getCategoriesShouldBeAccessibleAndPostShouldReturn401WithoutOrWithInvalidToken() throws Exception {
        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Electronics\",\"description\":\"Devices\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication required"));

        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Electronics\",\"description\":\"Devices\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void postCategoriesWithUserRoleShouldReturn403Forbidden() throws Exception {
        String userTokenWithoutPrefix = generateHs384Token("user@example.com", List.of("USER"));
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userTokenWithoutPrefix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Electronics\",\"description\":\"Devices\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Admin role required"));

        String userTokenWithPrefix = generateHs384Token("user@example.com", List.of("ROLE_USER"));
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userTokenWithPrefix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Electronics\",\"description\":\"Devices\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Admin role required"));
    }

    @Test
    void postCategoriesWithAdminRoleShouldSucceed() throws Exception {
        String adminToken = generateHs384Token("admin@example.com", List.of("ADMIN"));
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Electronics\",\"description\":\"Devices\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Electronics"));

        String lowercaseBearerAdminToken = generateHs384Token("admin2@example.com", List.of("ROLE_ADMIN"));
        mockMvc.perform(post("/api/categories")
                        .header(HttpHeaders.AUTHORIZATION, "bearer " + lowercaseBearerAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Books\",\"description\":\"Printed and digital\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Books"));
    }

    private String generateHs384Token(String subject, Object rolesClaim) {
        byte[] keyBytes = Decoders.BASE64.decode(jwtProperties.getSecret().trim());
        SecretKey key = Keys.hmacShaKeyFor(keyBytes);
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(subject)
                .claim("roles", rolesClaim)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key, Jwts.SIG.HS384)
                .compact();
    }
}
