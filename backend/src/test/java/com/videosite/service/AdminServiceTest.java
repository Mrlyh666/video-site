package com.videosite.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.JwtUtil;
import com.videosite.dto.AdminLoginRequest;
import com.videosite.dto.AdminLoginResponse;
import com.videosite.dto.AdminStatsResponse;
import com.videosite.entity.Admin;
import com.videosite.entity.Comment;
import com.videosite.entity.Danmaku;
import com.videosite.entity.Message;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.AdminMapper;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.FollowMapper;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoUploadMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    private static final String SECRET = "dev_only_secret_not_for_production_use_32chars_min";
    private static final long EXPIRATION = 86400000L;

    @Mock
    private AdminMapper adminMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private VideoMapper videoMapper;
    @Mock
    private CommentMapper commentMapper;
    @Mock
    private DanmakuMapper danmakuMapper;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private VideoUploadMapper videoUploadMapper;
    @Mock
    private FollowMapper followMapper;
    @Mock
    private UserService userService;
    @Mock
    private BanStatusService banStatusService;
    @Mock
    private NotificationService notificationService;

    private AdminService adminService;
    private BCryptPasswordEncoder passwordEncoder;
    private JwtUtil jwtUtil;

    /**
     * 初始化 Video / Comment / Danmaku 的 TableInfo，使 LambdaQueryWrapper/LambdaUpdateWrapper
     * 在单元测试中能解析列名（getSqlSegment/getSqlSet 需要）。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Video.class);
        TableInfoHelper.initTableInfo(assistant, Comment.class);
        TableInfoHelper.initTableInfo(assistant, Danmaku.class);
    }

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
        adminService = new AdminService(adminMapper, userMapper, videoMapper, commentMapper,
                danmakuMapper, messageMapper, videoUploadMapper, followMapper,
                passwordEncoder, jwtUtil, userService, banStatusService, notificationService);
    }

    // ===== login tests =====

    @Test
    @DisplayName("login with valid credentials returns token")
    void test_login_validCredentials() {
        Admin admin = new Admin();
        admin.setId(1L);
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode("admin123"));

        AdminLoginRequest request = new AdminLoginRequest();
        request.setUsername("admin");
        request.setPassword("admin123");

        when(adminMapper.selectOne(any())).thenReturn(admin);

        AdminLoginResponse response = adminService.login(request);

        assertNotNull(response.getToken());
        assertEquals(1L, response.getAdminId());
        assertEquals("admin", response.getUsername());
    }

    @Test
    @DisplayName("login with wrong password throws IllegalArgumentException")
    void test_login_wrongPassword() {
        Admin admin = new Admin();
        admin.setId(1L);
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode("correctpass"));

        AdminLoginRequest request = new AdminLoginRequest();
        request.setUsername("admin");
        request.setPassword("wrongpass");

        when(adminMapper.selectOne(any())).thenReturn(admin);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.login(request));
        assertEquals("密码错误", exception.getMessage());
    }

    @Test
    @DisplayName("login with nonexistent admin throws IllegalArgumentException")
    void test_login_adminNotFound() {
        AdminLoginRequest request = new AdminLoginRequest();
        request.setUsername("nonexistent");
        request.setPassword("whatever");

        when(adminMapper.selectOne(any())).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.login(request));
        assertEquals("管理员不存在", exception.getMessage());
    }

    // ===== getStats tests =====

    @Test
    @DisplayName("getStats returns all statistics")
    void test_getStats_returnsAllCounts() {
        when(userMapper.selectCount(isNull())).thenReturn(5L);
        when(videoMapper.selectCount(any())).thenReturn(3L);
        when(commentMapper.selectCount(isNull())).thenReturn(10L);
        when(danmakuMapper.selectCount(isNull())).thenReturn(20L);
        when(followMapper.selectCount(isNull())).thenReturn(8L);
        when(userMapper.selectCount(notNull())).thenReturn(1L); // bannedUsers (uses wrapper, not null)
        when(videoMapper.selectList(any())).thenReturn(List.of()); // recentVideos
        when(userMapper.selectList(any())).thenReturn(List.of()); // recentUsers

        AdminStatsResponse resp = adminService.getStats();

        assertEquals(5L, resp.getTotalUsers());
        assertEquals(3L, resp.getTotalVideos());
        assertEquals(10L, resp.getTotalComments());
        assertEquals(20L, resp.getTotalDanmaku());
        assertEquals(8L, resp.getTotalFollows());
        assertEquals(1L, resp.getBannedUsers());
        assertNotNull(resp.getRecentVideos());
        assertNotNull(resp.getRecentUsers());
    }

    // ===== banUser / unbanUser tests =====

    @Test
    @DisplayName("banUser sets isBanned to 1 and hides the user's content")
    void test_banUser_setsIsBanned() {
        User user = new User();
        user.setId(2L);
        user.setUsername("baduser");
        user.setIsBanned(0);

        when(userMapper.selectById(2L)).thenReturn(user);
        when(userMapper.updateById(any(User.class))).thenReturn(1);

        adminService.banUser(2L);

        assertEquals(1, user.getIsBanned());
        verify(userMapper).updateById(user);
        // 封禁处置：视频置下架并标记来源 BAN、评论/弹幕标 hidden_by_ban
        ArgumentCaptor<LambdaUpdateWrapper<Video>> videoCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), videoCaptor.capture());
        assertTrue(videoCaptor.getValue().getSqlSet().contains("hidden_by"));
        ArgumentCaptor<LambdaUpdateWrapper<Comment>> commentCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(commentMapper).update(isNull(), commentCaptor.capture());
        assertTrue(commentCaptor.getValue().getSqlSet().contains("hidden_by_ban"));
        ArgumentCaptor<LambdaUpdateWrapper<Danmaku>> danmakuCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(danmakuMapper).update(isNull(), danmakuCaptor.capture());
        assertTrue(danmakuCaptor.getValue().getSqlSet().contains("hidden_by_ban"));
        verify(banStatusService).evict(2L);
    }

    @Test
    @DisplayName("unbanUser sets isBanned to 0 and restores ban-hidden content")
    void test_unbanUser_setsIsBanned() {
        User user = new User();
        user.setId(2L);
        user.setUsername("baduser");
        user.setIsBanned(1);

        when(userMapper.selectById(2L)).thenReturn(user);
        when(userMapper.updateById(any(User.class))).thenReturn(1);

        adminService.unbanUser(2L);

        assertEquals(0, user.getIsBanned());
        verify(userMapper).updateById(user);
        // 解封只恢复来源为 BAN 的内容（管理员手动下架的保持下架）
        ArgumentCaptor<LambdaUpdateWrapper<Video>> videoCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), videoCaptor.capture());
        assertTrue(videoCaptor.getValue().getSqlSet().contains("is_hidden"));
        assertTrue(videoCaptor.getValue().getSqlSet().contains("hidden_by"));
        verify(commentMapper).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(danmakuMapper).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(banStatusService).evict(2L);
    }

    @Test
    @DisplayName("unhideVideo refuses to unhide a video hidden because of ban")
    void test_unhideVideo_refusesBanHiddenVideo() {
        Video video = new Video();
        video.setId(10L);
        video.setIsDeleted(0);
        video.setIsHidden(1);
        video.setHiddenBy("BAN");
        when(videoMapper.selectById(10L)).thenReturn(video);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> adminService.unhideVideo(10L));
        assertTrue(e.getMessage().contains("解封作者"));
        verify(videoMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("banUser throws IllegalArgumentException when user does not exist")
    void test_banUser_notFound() {
        when(userMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.banUser(99L));
        assertEquals("用户不存在", exception.getMessage());
        verify(userMapper, never()).updateById(any(User.class));
        verify(banStatusService, never()).evict(any());
    }

    @Test
    @DisplayName("unbanUser throws IllegalArgumentException when user does not exist")
    void test_unbanUser_notFound() {
        when(userMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.unbanUser(99L));
        assertEquals("用户不存在", exception.getMessage());
        verify(userMapper, never()).updateById(any(User.class));
        verify(banStatusService, never()).evict(any());
    }

    // ===== listUsers tests =====

    @Test
    @DisplayName("listUsers with keyword and isBanned filter returns filtered results with nullified passwords")
    void test_listUsers_withFilters() {
        User user1 = new User();
        user1.setId(1L);
        user1.setUsername("alice");
        user1.setPassword("hash1");
        user1.setIsBanned(0);

        User user2 = new User();
        user2.setId(2L);
        user2.setUsername("bob");
        user2.setPassword("hash2");
        user2.setIsBanned(1);

        when(userMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<User> p = invocation.getArgument(0);
            p.setRecords(List.of(user1, user2));
            p.setTotal(2L);
            return p;
        });

        Page<User> result = adminService.listUsers("alice", 0, 1, 20);

        assertEquals(2, result.getRecords().size());
        assertEquals(2L, result.getTotal());
        // passwords should be nullified
        result.getRecords().forEach(u -> assertNull(u.getPassword()));
    }

    @Test
    @DisplayName("listUsers without filters returns results with nullified passwords")
    void test_listUsers_passwordNullified() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setPassword("secrethash");
        user.setIsBanned(0);

        when(userMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<User> p = invocation.getArgument(0);
            p.setRecords(List.of(user));
            p.setTotal(1L);
            return p;
        });

        Page<User> result = adminService.listUsers(null, null, 1, 20);

        assertEquals(1, result.getRecords().size());
        assertNull(result.getRecords().get(0).getPassword());
    }

    // ===== deleteUser tests =====

    @Test
    @DisplayName("deleteUser delegates to UserService.deleteUser and evicts ban cache")
    void test_deleteUser_delegatesToUserService() {
        adminService.deleteUser(5L);

        verify(userService).deleteUser(5L);
        verify(banStatusService).evict(5L);
    }

    // ===== deleteVideo tests =====

    @Test
    @DisplayName("deleteVideo cleans up upload tasks and physically deletes video")
    void test_deleteVideo_physicalDelete() {
        Video video = new Video();
        video.setId(3L);
        video.setTitle("test video");

        when(videoMapper.selectById(3L)).thenReturn(video);

        adminService.deleteVideo(3L);

        verify(videoUploadMapper).delete(any());
        verify(videoMapper).physicalDeleteById(3L);
    }

    @Test
    @DisplayName("deleteVideo throws IllegalArgumentException when video does not exist")
    void test_deleteVideo_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.deleteVideo(99L));
        assertEquals("视频不存在", exception.getMessage());
        verify(videoMapper, never()).physicalDeleteById(any());
    }

    // ===== hideVideo / unhideVideo tests =====

    @Test
    @DisplayName("hideVideo with reason: sets isHidden=1, saves hideReason, notification contains reason")
    void test_hideVideo_withReason() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setIsHidden(0);

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.updateById(any(Video.class))).thenReturn(1);

        adminService.hideVideo(10L, "涉嫌版权违规");

        assertEquals(1, video.getIsHidden());
        assertEquals("涉嫌版权违规", video.getHideReason());
        verify(videoMapper).updateById(video);

        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_hidden"), eq(10L), contentCaptor.capture());
        assertTrue(contentCaptor.getValue().contains("涉嫌版权违规"));
    }

    @Test
    @DisplayName("hideVideo without reason: hideReason stays null, notification uses default text")
    void test_hideVideo_withoutReason() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setIsHidden(0);

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.updateById(any(Video.class))).thenReturn(1);

        adminService.hideVideo(10L, null);

        assertEquals(1, video.getIsHidden());
        assertNull(video.getHideReason());

        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_hidden"), eq(10L), contentCaptor.capture());
        // 默认文案不含"原因"字样
        assertFalse(contentCaptor.getValue().contains("原因"));
        assertTrue(contentCaptor.getValue().contains("Test Video"));
    }

    @Test
    @DisplayName("hideVideo trims and saves reason")
    void test_hideVideo_trimsReason() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setIsHidden(0);

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.updateById(any(Video.class))).thenReturn(1);

        adminService.hideVideo(10L, "  违规内容  ");

        assertEquals("违规内容", video.getHideReason());
    }

    @Test
    @DisplayName("hideVideo throws IllegalArgumentException when video does not exist")
    void test_hideVideo_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.hideVideo(99L, "违规"));
        assertEquals("视频不存在", exception.getMessage());
        verify(videoMapper, never()).updateById(any(Video.class));
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("hideVideo throws IllegalArgumentException when video is already deleted")
    void test_hideVideo_alreadyDeleted() {
        Video video = new Video();
        video.setId(10L);
        video.setIsDeleted(1);
        video.setIsHidden(0);

        when(videoMapper.selectById(10L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.hideVideo(10L, "违规"));
        assertEquals("视频不存在", exception.getMessage());
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("unhideVideo resets isHidden=0 and clears hideReason via update wrapper")
    void test_unhideVideo_clearsReason() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setIsDeleted(0);
        video.setIsHidden(1);
        video.setHideReason("涉嫌违规");

        when(videoMapper.selectById(10L)).thenReturn(video);

        adminService.unhideVideo(10L);

        // 使用 UpdateWrapper 清除 hide_reason（updateById 无法置 null）
        ArgumentCaptor<LambdaUpdateWrapper<Video>> wrapperCaptor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), wrapperCaptor.capture());
        String sqlSet = wrapperCaptor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("is_hidden"));
        assertTrue(sqlSet.contains("hide_reason"));
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("unhideVideo throws IllegalArgumentException when video does not exist")
    void test_unhideVideo_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.unhideVideo(99L));
        assertEquals("视频不存在", exception.getMessage());
        verify(videoMapper, never()).update(any(), any());
    }

    // ===== approveVideo / rejectVideo（预审核）tests =====

    @Test
    @DisplayName("approveVideo: 标记 APPROVED 并通知作者审核通过")
    void test_approveVideo_setsApprovedAndNotifies() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        adminService.approveVideo(10L, 1L);

        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("review_status"));
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), anyString());
    }

    @Test
    @DisplayName("approveVideo: 视频不存在抛 IllegalArgumentException")
    void test_approveVideo_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.approveVideo(99L, 1L));
        assertEquals("视频不存在", exception.getMessage());
        verify(videoMapper, never()).update(any(), any());
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("rejectVideo: 标记 REJECTED，去空格后的原因写进通知")
    void test_rejectVideo_setsRejectedAndNotifiesWithReason() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        adminService.rejectVideo(10L, "  画质不清晰  ", 1L);

        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("review_status"));

        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_rejected"), eq(10L), contentCaptor.capture());
        assertTrue(contentCaptor.getValue().contains("画质不清晰"));
    }

    @Test
    @DisplayName("rejectVideo: 驳回原因不能为空")
    void test_rejectVideo_blankReasonRejected() {
        Video video = new Video();
        video.setId(10L);
        video.setIsDeleted(0);
        when(videoMapper.selectById(10L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.rejectVideo(10L, "   ", 1L));
        assertEquals("驳回原因不能为空", exception.getMessage());
        verify(videoMapper, never()).update(any(), any());
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("approveVideos: 批量通过只处理待审核视频，返回实际通过数量")
    void test_approveVideos_batchSkipsNonPending() {
        Video pending = new Video();
        pending.setId(10L);
        pending.setTitle("待审视频");
        pending.setUploaderId(3L);
        pending.setIsDeleted(0);
        pending.setReviewStatus("PENDING");
        Video approved = new Video();
        approved.setId(11L);
        approved.setTitle("已通过视频");
        approved.setUploaderId(4L);
        approved.setIsDeleted(0);
        approved.setReviewStatus("APPROVED");

        when(videoMapper.selectBatchIds(any())).thenReturn(java.util.List.of(pending, approved));
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        int approvedCount = adminService.approveVideos(java.util.List.of(10L, 11L), 1L);

        assertEquals(1, approvedCount);
        verify(notificationService, org.mockito.Mockito.times(1))
                .createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), anyString());
    }

    @Test
    @DisplayName("审核通过通知: 私密视频使用私密文案（单个审批与批量审批两处）")
    void test_approveNotification_privateVideo_usesPrivateCopy() {
        // 单个审批（AdminService.approveVideo）
        Video single = new Video();
        single.setId(10L);
        single.setTitle("私密视频A");
        single.setUploaderId(3L);
        single.setIsDeleted(0);
        single.setReviewStatus("PENDING");
        single.setVisibility("PRIVATE");
        when(videoMapper.selectById(10L)).thenReturn(single);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        adminService.approveVideo(10L, 1L);

        ArgumentCaptor<String> singleCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), singleCaptor.capture());
        assertEquals("你上传的视频《私密视频A》已设为私密，可在我的主页管理", singleCaptor.getValue());

        // 批量审批（AdminService.approveVideos）
        Video batchVideo = new Video();
        batchVideo.setId(20L);
        batchVideo.setTitle("私密视频B");
        batchVideo.setUploaderId(4L);
        batchVideo.setIsDeleted(0);
        batchVideo.setReviewStatus("PENDING");
        batchVideo.setVisibility("PRIVATE");
        when(videoMapper.selectBatchIds(any())).thenReturn(java.util.List.of(batchVideo));

        assertEquals(1, adminService.approveVideos(java.util.List.of(20L), 1L));

        ArgumentCaptor<String> batchCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(4L), isNull(), eq("video_approved"), eq(20L), batchCaptor.capture());
        assertEquals("你上传的视频《私密视频B》已设为私密，可在我的主页管理", batchCaptor.getValue());
    }

    @Test
    @DisplayName("审核通过通知: 公开视频使用公开文案")
    void test_approveNotification_publicVideo_usesPublicCopy() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("公开视频");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");
        video.setVisibility("PUBLIC");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        adminService.approveVideo(10L, 1L);

        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), contentCaptor.capture());
        assertEquals("你上传的视频《公开视频》审核通过，已公开", contentCaptor.getValue());
    }

    // ===== 审核通过/驳回后的向量化（第二十四章）=====

    @Mock
    private com.videosite.service.ai.VideoEmbeddingService videoEmbeddingService;

    private void injectEmbeddingService() {
        org.springframework.test.util.ReflectionTestUtils.setField(adminService, "videoEmbeddingService", videoEmbeddingService);
    }

    @Test
    @DisplayName("approveVideo: 通过后为该视频刷新向量")
    void test_approveVideo_indexesEmbedding() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(videoEmbeddingService.isEnabled()).thenReturn(true);
        injectEmbeddingService();

        adminService.approveVideo(10L, 1L);

        verify(videoEmbeddingService).indexVideo(video);
    }

    @Test
    @DisplayName("approveVideo: AI 调用抛异常时审核照常通过（best-effort）")
    void test_approveVideo_embeddingFailureDoesNotBreakApproval() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(videoEmbeddingService.isEnabled()).thenReturn(true);
        org.mockito.Mockito.doThrow(new RuntimeException("embedding timeout"))
                .when(videoEmbeddingService).indexVideo(any(Video.class));
        injectEmbeddingService();

        adminService.approveVideo(10L, 1L);

        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), anyString());
    }

    @Test
    @DisplayName("approveVideo: isEnabled 本身抛异常（如 AI 配置密文损坏）时审核照常通过")
    void test_approveVideo_brokenAiConfigDoesNotBreakApproval() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(videoEmbeddingService.isEnabled())
                .thenThrow(new IllegalStateException("配置密文损坏或密钥不匹配"));
        injectEmbeddingService();

        adminService.approveVideo(10L, 1L);

        verify(notificationService).createAndPush(eq(3L), isNull(), eq("video_approved"), eq(10L), anyString());
        verify(videoEmbeddingService, never()).indexVideo(any(Video.class));
    }

    @Test
    @DisplayName("rejectVideo: 驳回后删除该视频向量")
    void test_rejectVideo_dropsEmbedding() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setReviewStatus("PENDING");

        when(videoMapper.selectById(10L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        injectEmbeddingService();

        adminService.rejectVideo(10L, "画质不清晰", 1L);

        verify(videoEmbeddingService).delete(10L);
        verify(videoEmbeddingService, never()).indexVideo(any(Video.class));
    }

    // ===== listVideos filter and sort tests =====

    /**
     * 让 selectPage 返回空页，避免触发上传者填充逻辑。
     */
    private void stubSelectPageEmpty() {
        when(videoMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<Video> p = invocation.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0L);
            return p;
        });
    }

    private String captureListVideosSql(Integer isHidden, String sortBy) {
        stubSelectPageEmpty();
        adminService.listVideos(null, null, isHidden, sortBy, 1, 20);
        ArgumentCaptor<LambdaQueryWrapper<Video>> wrapperCaptor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(), wrapperCaptor.capture());
        return wrapperCaptor.getValue().getSqlSegment();
    }

    @Test
    @DisplayName("listVideos with isHidden=1 adds is_hidden filter")
    void test_listVideos_filterHidden() {
        String sql = captureListVideosSql(1, "latest");
        assertTrue(sql.contains("is_hidden"), "SQL 应包含 is_hidden 过滤条件: " + sql);
    }

    @Test
    @DisplayName("listVideos with isHidden=0 adds is_hidden filter")
    void test_listVideos_filterVisible() {
        String sql = captureListVideosSql(0, "latest");
        assertTrue(sql.contains("is_hidden"), "SQL 应包含 is_hidden 过滤条件: " + sql);
    }

    @Test
    @DisplayName("listVideos without isHidden does not filter by hidden state")
    void test_listVideos_noHiddenFilter() {
        String sql = captureListVideosSql(null, "latest");
        assertFalse(sql.contains("is_hidden"), "SQL 不应包含 is_hidden 过滤条件: " + sql);
    }

    @Test
    @DisplayName("listVideos sorts by views when sortBy=views")
    void test_listVideos_sortByViews() {
        String sql = captureListVideosSql(null, "views");
        assertTrue(sql.contains("ORDER BY views DESC"), "应按播放量降序: " + sql);
    }

    @Test
    @DisplayName("listVideos sorts by likes when sortBy=likes")
    void test_listVideos_sortByLikes() {
        String sql = captureListVideosSql(null, "likes");
        assertTrue(sql.contains("ORDER BY likes DESC"), "应按点赞降序: " + sql);
    }

    @Test
    @DisplayName("listVideos sorts by duration when sortBy=duration")
    void test_listVideos_sortByDuration() {
        String sql = captureListVideosSql(null, "duration");
        assertTrue(sql.contains("ORDER BY duration DESC"), "应按时长降序: " + sql);
    }

    @Test
    @DisplayName("listVideos defaults to latest upload time when sortBy missing or unknown")
    void test_listVideos_sortDefaultLatest() {
        String sqlNull = captureListVideosSql(null, null);
        assertTrue(sqlNull.contains("ORDER BY created_at DESC"), "默认应按上传时间降序: " + sqlNull);

        // stub 已在 captureListVideosSql 中生效，直接再次调用验证未知排序字段回退
        adminService.listVideos(null, null, null, "unknown_field", 1, 20);
        ArgumentCaptor<LambdaQueryWrapper<Video>> wrapperCaptor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper, times(2)).selectPage(any(), wrapperCaptor.capture());
        String sqlUnknown = wrapperCaptor.getAllValues().get(1).getSqlSegment();
        assertTrue(sqlUnknown.contains("ORDER BY created_at DESC"), "未知排序字段应回退到上传时间: " + sqlUnknown);
    }

    // ===== getVideoDetail tests =====

    @Test
    @DisplayName("getVideoDetail returns video with uploader filled, no view increment")
    void test_getVideoDetail_returnsWithUploader() {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        video.setIsHidden(1); // 已下架的视频管理员也应能查看详情
        video.setViews(5);

        when(videoMapper.selectById(10L)).thenReturn(video);
        User uploader = new User();
        uploader.setId(3L);
        uploader.setUsername("alice");
        when(userMapper.selectById(3L)).thenReturn(uploader);

        Video result = adminService.getVideoDetail(10L);

        assertSame(video, result);
        assertNotNull(result.getUploader());
        assertEquals("alice", result.getUploader().getUsername());
        // 管理端详情不应递增播放量
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("getVideoDetail throws IllegalArgumentException when video does not exist")
    void test_getVideoDetail_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.getVideoDetail(99L));
        assertEquals("视频不存在", exception.getMessage());
    }

    @Test
    @DisplayName("getVideoDetail throws IllegalArgumentException when video is deleted")
    void test_getVideoDetail_deleted() {
        Video video = new Video();
        video.setId(10L);
        video.setIsDeleted(1);
        when(videoMapper.selectById(10L)).thenReturn(video);

        assertThrows(IllegalArgumentException.class, () -> adminService.getVideoDetail(10L));
    }

    @Test
    @DisplayName("视频响应序列化不泄露 uploader 密码哈希")
    void test_getVideoDetail_serializationDoesNotExposePassword() throws Exception {
        Video video = new Video();
        video.setId(10L);
        video.setTitle("Test Video");
        video.setUploaderId(3L);
        video.setIsDeleted(0);
        when(videoMapper.selectById(10L)).thenReturn(video);
        User uploader = new User();
        uploader.setId(3L);
        uploader.setUsername("alice");
        uploader.setPassword("$2a$10$fakeBcryptHash");
        when(userMapper.selectById(3L)).thenReturn(uploader);

        Video result = adminService.getVideoDetail(10L);
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result);

        assertFalse(json.contains("password"), "响应 JSON 不应包含 password 字段: " + json);
        assertFalse(json.contains("$2a$10$"), "响应 JSON 不应包含密码哈希: " + json);
    }

    // ===== deleteComment tests =====

    @Test
    @DisplayName("deleteComment removes the comment")
    void test_deleteComment_removesComment() {
        Comment comment = new Comment();
        comment.setId(5L);
        comment.setContent("test comment");

        when(commentMapper.selectById(5L)).thenReturn(comment);

        adminService.deleteComment(5L);

        verify(commentMapper).deleteById(5L);
    }

    @Test
    @DisplayName("deleteComment throws IllegalArgumentException when comment does not exist")
    void test_deleteComment_notFound() {
        when(commentMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> adminService.deleteComment(99L));
        assertEquals("评论不存在", exception.getMessage());
        verify(commentMapper, never()).deleteById(any(Long.class));
    }
}
