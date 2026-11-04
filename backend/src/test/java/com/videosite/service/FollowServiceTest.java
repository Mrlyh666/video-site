package com.videosite.service;

import com.videosite.dto.FollowStatusResponse;
import com.videosite.dto.FollowerListResponse;
import com.videosite.dto.IdCount;
import com.videosite.entity.Follow;
import com.videosite.entity.User;
import com.videosite.mapper.FollowMapper;
import com.videosite.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FollowServiceTest {

    @Mock
    private FollowMapper followMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private NotificationService notificationService;

    private FollowService followService;

    @BeforeEach
    void setUp() {
        followService = new FollowService(followMapper, userMapper, notificationService);
    }

    @Test
    @DisplayName("toggleFollow inserts when not following")
    void test_toggleFollow_inserts() {
        User target = new User();
        target.setId(2L);
        when(userMapper.selectById(2L)).thenReturn(target);
        when(followMapper.selectOne(any())).thenReturn(null);
        when(followMapper.insert(any(Follow.class))).thenReturn(1);

        assertTrue(followService.toggleFollow(2L, 1L));
        verify(followMapper).insert(any(Follow.class));
        // 第十三章：关注成功通知被关注者
        verify(notificationService).createAndPush(eq(2L), eq(1L), eq("follow"), isNull(), anyString());
    }

    @Test
    @DisplayName("toggleFollow deletes when already following")
    void test_toggleFollow_deletes() {
        User target = new User();
        target.setId(2L);
        when(userMapper.selectById(2L)).thenReturn(target);
        Follow existing = new Follow();
        existing.setId(10L);
        when(followMapper.selectOne(any())).thenReturn(existing);
        when(followMapper.delete(any())).thenReturn(1);

        assertFalse(followService.toggleFollow(2L, 1L));
        verify(followMapper).delete(any());
        verify(followMapper, never()).insert(any(Follow.class));
        // 第十三章：取关不发通知
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("toggleFollow rejects following self")
    void test_toggleFollow_self() {
        assertThrows(IllegalArgumentException.class,
                () -> followService.toggleFollow(1L, 1L));
        verify(followMapper, never()).insert(any(Follow.class));
    }

    @Test
    @DisplayName("toggleFollow rejects non-existent user")
    void test_toggleFollow_userNotFound() {
        when(userMapper.selectById(99L)).thenReturn(null);
        assertThrows(IllegalArgumentException.class,
                () -> followService.toggleFollow(99L, 1L));
    }

    @Test
    @DisplayName("getFollowStatus returns following + counts")
    void test_getFollowStatus() {
        when(followMapper.selectCount(any())).thenReturn(1L);
        when(followMapper.countFollowers(2L)).thenReturn(5L);
        when(followMapper.countFollowing(2L)).thenReturn(3L);

        FollowStatusResponse response = followService.getFollowStatus(2L, 1L);

        assertTrue(response.isFollowing());
        assertEquals(5L, response.getFansCount());
        assertEquals(3L, response.getFolloweeCount());
    }

    @Test
    @DisplayName("getFollowStatus anonymous returns following=false with counts")
    void test_getFollowStatus_anonymous() {
        when(followMapper.countFollowers(2L)).thenReturn(5L);
        when(followMapper.countFollowing(2L)).thenReturn(3L);

        FollowStatusResponse response = followService.getFollowStatus(2L, null);

        assertFalse(response.isFollowing());
        assertEquals(5L, response.getFansCount());
        assertEquals(3L, response.getFolloweeCount());
    }

    @Test
    @DisplayName("getFollowers builds user list with batch counts")
    void test_getFollowers() {
        Follow f1 = new Follow();
        f1.setFollowerId(10L);
        f1.setFolloweeId(2L);
        Follow f2 = new Follow();
        f2.setFollowerId(11L);
        f2.setFolloweeId(2L);
        when(followMapper.selectList(any())).thenReturn(List.of(f1, f2));

        User u10 = new User();
        u10.setId(10L);
        u10.setUsername("alice");
        User u11 = new User();
        u11.setId(11L);
        u11.setUsername("bob");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(u10, u11));

        IdCount fans10 = new IdCount();
        fans10.setId(10L);
        fans10.setCount(2L);
        when(followMapper.countFollowersByIds(any())).thenReturn(List.of(fans10));
        when(followMapper.countFollowingByIds(any())).thenReturn(List.of());

        List<FollowerListResponse> result = followService.getFollowers(2L);

        assertEquals(2, result.size());
        assertEquals("alice", result.get(0).getUsername());
        assertEquals(2L, result.get(0).getFansCount());
        assertEquals("bob", result.get(1).getUsername());
        assertEquals(0L, result.get(1).getFansCount());
    }

    @Test
    @DisplayName("getFollowers returns empty list when no followers")
    void test_getFollowers_empty() {
        when(followMapper.selectList(any())).thenReturn(List.of());

        List<FollowerListResponse> result = followService.getFollowers(2L);

        assertEquals(0, result.size());
    }
}
