package com.videosite.config;

import com.videosite.common.JwtUtil;
import com.videosite.service.BanStatusService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;

class JwtAuthenticationFilterTest {

    private static final String SECRET = "dev_only_secret_not_for_production_use_32chars_min";
    private static final long EXPIRATION = 86400000L;

    private JwtUtil jwtUtil;
    private BanStatusService banStatusService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
        banStatusService = Mockito.mock(BanStatusService.class);
        filter = new JwtAuthenticationFilter(jwtUtil, banStatusService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("valid Bearer token sets SecurityContext with userId as principal")
    void test_validToken_setsSecurityContext() throws Exception {
        String token = jwtUtil.generateToken(1L, "testuser", "USER");
        Mockito.when(banStatusService.isBanned(1L)).thenReturn(false);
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

    @Test
    @DisplayName("banned user with valid token gets 403 and no SecurityContext")
    void test_bannedUser_gets403() throws Exception {
        String token = jwtUtil.generateToken(1L, "baduser", "USER");
        Mockito.when(banStatusService.isBanned(1L)).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertEquals(403, response.getStatus(),
                "Banned user should get 403");
        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "SecurityContext should not be set for banned user");
        String body = response.getContentAsString();
        assertTrue(body.contains("账号已被封禁"),
                "Response body should contain ban message");
    }

    @Test
    @DisplayName("admin token is not subject to ban check")
    void test_adminToken_skipsBanCheck() throws Exception {
        String token = jwtUtil.generateToken(1L, "admin", "ADMIN");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, mockChain());

        assertNotNull(SecurityContextHolder.getContext().getAuthentication(),
                "Admin token should set SecurityContext");
        assertEquals("ROLE_ADMIN", SecurityContextHolder.getContext().getAuthentication()
                .getAuthorities().iterator().next().getAuthority());
        Mockito.verify(banStatusService, Mockito.never()).isBanned(Mockito.anyLong());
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
