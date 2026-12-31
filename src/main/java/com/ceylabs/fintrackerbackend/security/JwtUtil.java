package com.ceylabs.fintrackerbackend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Component
public class JwtUtil {

    private static final Logger logger = LoggerFactory.getLogger(JwtUtil.class);

    private static final int MIN_SECRET_BYTES = 32;

    // Shipped as the default in earlier versions of this public repository, so anyone can sign tokens with it
    private static final String PUBLISHED_DEFAULT_SECRET =
            "YourSuperSecretKeyForJWTTokenGenerationMustBeAtLeast256BitsLongToWorkWithHS256Algorithm";

    @Value("${jwt.secret}")
    private String secret;

    @PostConstruct
    public void init() {
        validateSecret();
        logger.info("=== JWT Configuration Initialized ===");
        logger.info("Access Token Expiration: {} ms ({} min)", accessTokenExpiration, accessTokenExpiration / 60000);
        logger.info("Refresh Token Expiration: {} ms ({} days)", refreshTokenExpiration, refreshTokenExpiration / 86400000);
        logger.info("=====================================");
    }

    private void validateSecret() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not set. Generate one with: openssl rand -base64 48");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes long");
        }
        if (secret.equals(PUBLISHED_DEFAULT_SECRET)) {
            throw new IllegalStateException("JWT_SECRET is the old default, which is public. Generate a new one with: openssl rand -base64 48");
        }
    }

    @Value("${jwt.access-token-expiration}")
    private long accessTokenExpiration; // 15 minutes in milliseconds

    @Value("${jwt.refresh-token-expiration}")
    private long refreshTokenExpiration; // 7 days in milliseconds

    private SecretKey getSigningKey() {
        if (secret == null || secret.isEmpty()) {
            logger.error("JWT secret is not configured!");
            throw new IllegalArgumentException("JWT secret must be configured via jwt.secret property");
        }
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    private Claims extractAllClaims(String token) {
        logger.debug("Extracting claims from token - Token length: {}", token.length());
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            logger.debug("Claims extracted successfully - Subject: {}", claims.getSubject());
            return claims;
        } catch (SignatureException e) {
            logger.warn("SIGNATURE VERIFICATION FAILED! This means the JWT_SECRET used for validation is different from the one used for generation.");
            throw e;
        }
    }

    private Boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    public String generateAccessToken(UserDetails userDetails) {
        logger.debug("Generating access token for user: {}", userDetails.getUsername());
        Map<String, Object> claims = new HashMap<>();
        String token = createToken(claims, userDetails.getUsername(), accessTokenExpiration);
        logger.debug("Access token generated successfully");
        return token;
    }

    public String generateRefreshToken(String username) {
        Map<String, Object> claims = new HashMap<>();
        // Unique ID: tokens issued within the same second would otherwise be identical
        claims.put(Claims.ID, UUID.randomUUID().toString());
        return createToken(claims, username, refreshTokenExpiration);
    }

    private String createToken(Map<String, Object> claims, String subject, long expiration) {
        return Jwts.builder()
                .claims(claims)
                .subject(subject)
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + expiration))
                .signWith(getSigningKey())
                .compact();
    }

    public Boolean validateToken(String token, UserDetails userDetails) {
        try {
            logger.debug("Validating token for user: {}", userDetails.getUsername());

            final String username = extractUsername(token);
            boolean usernameMatches = username.equals(userDetails.getUsername());
            boolean notExpired = !isTokenExpired(token);

            logger.debug("Token validation - Username matches: {}, Not expired: {}", usernameMatches, notExpired);

            if (!usernameMatches) {
                logger.warn("Token username '{}' does not match user details username '{}'", username, userDetails.getUsername());
            }
            if (isTokenExpired(token)) {
                logger.debug("Token has expired for user: {}", username);
            }

            return usernameMatches && notExpired;
        } catch (Exception e) {
            logger.error("Error during token validation: {}", e.getMessage(), e);
            return false;
        }
    }

    public Boolean validateToken(String token) {
        try {
            extractAllClaims(token);
            boolean notExpired = !isTokenExpired(token);
            logger.debug("Token validation (simple) - Not expired: {}", notExpired);
            return notExpired;
        } catch (Exception e) {
            logger.error("Error during token validation: {}", e.getMessage(), e);
            return false;
        }
    }
}
