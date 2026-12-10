package com.example.Apigateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class ApigatewayApplicationTests {

	private static final String TEST_JWT_SECRET =
			"Q0ktT05MWS1URVNULVNFQ1JFVC0wMTIzNDU2Nzg5LUFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFla";

	@DynamicPropertySource
	static void registerJwtProperties(DynamicPropertyRegistry registry) {
		registry.add("app.jwt.secret", () -> TEST_JWT_SECRET);
		registry.add("app.jwt.secret-base64", () -> "true");
	}

	@Test
	void contextLoads() {
	}

}
