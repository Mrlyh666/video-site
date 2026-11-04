package com.videosite.service;

import com.videosite.entity.User;
import com.videosite.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BanStatusServiceTest {

    @Mock
    private UserMapper userMapper;

    private BanStatusService banStatusService;

    @BeforeEach
    void setUp() {
        banStatusService = new BanStatusService(userMapper);
    }

    @Test
    @DisplayName("isBanned returns true when user is banned")
    void test_isBanned_userBanned() {
        User user = new User();
        user.setIsBanned(1);
        when(userMapper.selectById(1L)).thenReturn(user);

        assertTrue(banStatusService.isBanned(1L));
    }

    @Test
    @DisplayName("isBanned returns false when user is not banned")
    void test_isBanned_userNotBanned() {
        User user = new User();
        user.setIsBanned(0);
        when(userMapper.selectById(1L)).thenReturn(user);

        assertFalse(banStatusService.isBanned(1L));
    }

    @Test
    @DisplayName("isBanned returns false when user does not exist")
    void test_isBanned_userNotFound() {
        when(userMapper.selectById(99L)).thenReturn(null);

        assertFalse(banStatusService.isBanned(99L));
    }

    @Test
    @DisplayName("isBanned returns false when isBanned field is null")
    void test_isBanned_nullIsBanned() {
        User user = new User();
        user.setIsBanned(null);
        when(userMapper.selectById(1L)).thenReturn(user);

        assertFalse(banStatusService.isBanned(1L));
    }

    @Test
    @DisplayName("cached result avoids second DB query")
    void test_isBanned_cachedResult() {
        User user = new User();
        user.setIsBanned(1);
        when(userMapper.selectById(1L)).thenReturn(user);

        assertTrue(banStatusService.isBanned(1L));
        assertTrue(banStatusService.isBanned(1L));
        verify(userMapper, times(1)).selectById(1L);
    }

    @Test
    @DisplayName("evict invalidates cache, causing next call to query DB again")
    void test_evict_invalidatesCache() {
        User user = new User();
        user.setIsBanned(0);
        when(userMapper.selectById(1L)).thenReturn(user);

        assertFalse(banStatusService.isBanned(1L));
        assertFalse(banStatusService.isBanned(1L));
        verify(userMapper, times(1)).selectById(1L);

        banStatusService.evict(1L);

        assertFalse(banStatusService.isBanned(1L));
        verify(userMapper, times(2)).selectById(1L);
    }
}
