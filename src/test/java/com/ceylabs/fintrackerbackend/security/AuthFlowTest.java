package com.ceylabs.fintrackerbackend.security;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs against a real server because error dispatches are not exercised by MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthFlowTest {

    private static final String ORIGIN = "http://localhost:5173";

    @LocalServerPort
    private int port;

    @Value("${jwt.secret}")
    private String secret;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    private String email;
    private JsonNode session;

    @BeforeEach
    void registerUser() throws Exception {
        email = UUID.randomUUID() + "@example.com";
        HttpResponse<String> response = post("/api/auth/register", null, """
                {"name":"Test","email":"%s","password":"Passw0rd!x","dateOfBirth":"1990-01-01"}""".formatted(email));
        assertEquals(200, response.statusCode());
        session = objectMapper.readTree(response.body());
    }

    @Test
    void validTokenIsAccepted() throws Exception {
        assertEquals(200, get("/api/accounts", accessToken()).statusCode());
    }

    @Test
    void missingTokenReturns401() throws Exception {
        assertEquals(401, get("/api/accounts", null).statusCode());
    }

    @Test
    void expiredTokenReturns401WithCorsHeaders() throws Exception {
        String expired = Jwts.builder()
                .subject(email)
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        HttpResponse<String> response = get("/api/accounts", expired);

        assertEquals(401, response.statusCode());
        assertEquals(ORIGIN, response.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
    }

    @Test
    void wrongPasswordReturns401() throws Exception {
        assertEquals(401, post("/api/auth/login", null, """
                {"email":"%s","password":"wrong-password"}""".formatted(email)).statusCode());
    }

    @Test
    void repeatedWrongPasswordsAreBlockedEvenIfTheNextOneIsRight() throws Exception {
        String login = """
                {"email":"%s","password":"%s"}""";
        for (int i = 0; i < 10; i++) {
            assertEquals(401, post("/api/auth/login", null, login.formatted(email, "wrong-password")).statusCode());
        }

        HttpResponse<String> blocked = post("/api/auth/login", null, login.formatted(email, "Passw0rd!x"));

        assertEquals(429, blocked.statusCode());
        assertTrue(blocked.headers().firstValueAsLong("Retry-After").orElse(0) > 0);
        assertEquals(200, get("/api/accounts", accessToken()).statusCode(), "existing sessions keep working");
    }

    @Test
    void errorsKeepTheirOwnStatus() throws Exception {
        assertEquals(400, post("/api/accounts", accessToken(), "{bad").statusCode());
        assertEquals(404, get("/api/does-not-exist", accessToken()).statusCode());
    }

    @Test
    void refreshTokenRotatesRepeatedlyWithinTheSameSecond() throws Exception {
        String token = session.get("refreshToken").asString();
        for (int i = 0; i < 3; i++) {
            HttpResponse<String> response = refresh(token);
            assertEquals(200, response.statusCode());
            String next = objectMapper.readTree(response.body()).get("refreshToken").asString();
            assertNotEquals(token, next);
            assertEquals(400, refresh(token).statusCode(), "old token must be revoked");
            token = next;
        }
    }

    private String accessToken() {
        return session.get("accessToken").asString();
    }

    private HttpResponse<String> refresh(String token) throws Exception {
        return post("/api/auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(token));
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return send(request(path, token).GET());
    }

    private HttpResponse<String> post(String path, String token, String body) throws Exception {
        return send(request(path, token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private HttpRequest.Builder request(String path, String token) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Origin", ORIGIN);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder;
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
