package com.videosite.common;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilTest {

    private static final String SECRET = "dev_only_secret_not_for_production_use_32chars_min";
    private static final long EXPIRATION = 86400000L; // 24 hours

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
    }

    @Test
    @DisplayName("generateToken then parseToken returns original userId")
    void test_generateAndParseToken_returnsOriginalUserId() {
        Long userId = 1L;
        String username = "testuser";
        String token = jwtUtil.generateToken(userId, username, "USER");
        assertNotNull(token);
        Long parsedUserId = jwtUtil.parseToken(token);
        assertEquals(userId, parsedUserId);
    }

    @Test
    @DisplayName("token contains username as subject claim")
    void test_generateToken_containsUsernameAsSubject() {
        Long userId = 1L;
        String username = "testuser";
        String token = jwtUtil.generateToken(userId, username, "USER");

        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        assertEquals(username, claims.getSubject());
    }

    @Test
    @DisplayName("parseToken throws JwtException for invalid token string")
    void test_parseInvalidToken_throwsJwtException() {
        assertThrows(JwtException.class, () -> jwtUtil.parseToken("invalid.token.here"));
    }

    @Test
    @DisplayName("parseToken throws JwtException for expired token")
    void test_parseExpiredToken_throwsJwtException() {
        JwtUtil expiredUtil = new JwtUtil(SECRET, -1L); // already expired
        String token = expiredUtil.generateToken(1L, "testuser", "USER");
        assertThrows(JwtException.class, () -> expiredUtil.parseToken(token));
    }

    @Test
    @DisplayName("parseToken throws JwtException when token signed with different secret")
    void test_parseToken_wrongSecret_throwsJwtException() {
        JwtUtil otherUtil = new JwtUtil("aDifferentSecretKey1234567890123456789012345678901234567890", EXPIRATION);
        String token = otherUtil.generateToken(1L, "testuser", "USER");
        assertThrows(JwtException.class, () -> jwtUtil.parseToken(token));
    }
}
