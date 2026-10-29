package com.videosite.config;

import com.videosite.common.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;

class JwtAuthenticationFilterTest {

    private static final String SECRET = "myVideoSiteSecretKey1234567890123456789012345678901234567890";
    private static final long EXPIRATION = 86400000L;

    private JwtUtil jwtUtil;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
        filter = new JwtAuthenticationFilter(jwtUtil);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("valid Bearer token sets SecurityContext with userId as principal")
    void test_validToken_setsSecurityContext() throws Exception {
        String token = jwtUtil.generateToken(1L, "testuser");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertNotNull(SecurityContextHolder.getContext().getAuthentication(),
                "SecurityContext should be set for valid token");
        assertEquals(1L, SecurityContextHolder.getContext().getAuthentication().getPrincipal(),
                "Principal should be the userId");
    }

    @Test
    @DisplayName("no Authorization header leaves SecurityContext empty")
    void test_noHeader_leavesSecurityContextEmpty() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "SecurityContext should be empty when no header");
    }

    @Test
    @DisplayName("invalid Bearer token silently skips, leaves SecurityContext empty")
    void test_invalidToken_silentlySkips() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer invalid.token.here");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "SecurityContext should be empty for invalid token");
    }

    @Test
    @DisplayName("Authorization header without Bearer prefix leaves SecurityContext empty")
    void test_nonBearerHeader_leavesSecurityContextEmpty() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Basic dXNlcjpwYXNz");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "SecurityContext should be empty for non-Bearer header");
    }

    private FilterChain mockChain() {
        return new FilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                // no-op: just continue the chain
            }
        };
    }
}
