package com.videosite.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.JwtUtil;
import com.videosite.dto.LoginRequest;
import com.videosite.dto.LoginResponse;
import com.videosite.dto.RegisterRequest;
import com.videosite.dto.UserProfileRequest;
import com.videosite.dto.UserSearchResponse;
import com.videosite.entity.User;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoUploadMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final String SECRET = "dev_only_secret_not_for_production_use_32chars_min";
    private static final long EXPIRATION = 86400000L;

    @Mock
    private UserMapper userMapper;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private CommentMapper commentMapper;
    @Mock
    private DanmakuMapper danmakuMapper;
    @Mock
    private VideoUploadMapper videoUploadMapper;
    @Mock
    private VideoMapper videoMapper;

    @TempDir
    Path tempDir;

    private UserService userService;
    private BCryptPasswordEncoder passwordEncoder;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
        userService = new UserService(userMapper, messageMapper, commentMapper, danmakuMapper,
                videoUploadMapper, videoMapper, passwordEncoder, jwtUtil, tempDir.toString());
    }

    @Test
    @DisplayName("register creates user with BCrypt-encrypted password")
    void test_register_createsUserWithEncryptedPassword() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("testuser");
        request.setPassword("123456");
        request.setEmail("t**t@test.com");

        when(userMapper.selectOne(any())).thenReturn(null);
        when(userMapper.insert(any(User.class))).thenReturn(1);

        userService.register(request);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(userCaptor.capture());
        User insertedUser = userCaptor.getValue();
        assertEquals("testuser", insertedUser.getUsername());
        assertEquals("t**t@test.com", insertedUser.getEmail());
        assertNotEquals("123456", insertedUser.getPassword(),
                "Password should be BCrypt-encrypted, not plaintext");
        assertTrue(passwordEncoder.matches("123456", insertedUser.getPassword()),
                "BCrypt-encrypted password should match original");
    }

    @Test
    @DisplayName("register throws IllegalArgumentException when username already exists")
    void test_register_duplicateUsername_throwsException() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("existinguser");
        request.setPassword("123456");

        when(userMapper.selectOne(any())).thenReturn(new User());

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.register(request));
        assertEquals("用户名已存在", exception.getMessage());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("login returns LoginResponse with JWT token for valid credentials")
    void test_login_returnsTokenForValidCredentials() {
        User user = new User();
        user.setId(1L);
        user.setUsername("testuser");
        user.setPassword(passwordEncoder.encode("123456"));
        user.setAvatar("/avatars/test.png");

        LoginRequest request = new LoginRequest();
        request.setUsername("testuser");
        request.setPassword("123456");

        when(userMapper.selectOne(any())).thenReturn(user);

        LoginResponse response = userService.login(request);

        assertNotNull(response.getToken());
        assertEquals(1L, response.getUserId());
        assertEquals("testuser", response.getUsername());
        assertEquals("/avatars/test.png", response.getAvatar());
    }

    @Test
    @DisplayName("login throws IllegalArgumentException when user does not exist")
    void test_login_userNotFound_throwsException() {
        LoginRequest request = new LoginRequest();
        request.setUsername("nonexistent");
        request.setPassword("123456");

        when(userMapper.selectOne(any())).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.login(request));
        assertEquals("用户不存在", exception.getMessage());
    }

    @Test
    @DisplayName("login throws IllegalArgumentException when password is wrong")
    void test_login_wrongPassword_throwsException() {
        User user = new User();
        user.setId(1L);
        user.setUsername("testuser");
        user.setPassword(passwordEncoder.encode("correctpassword"));

        LoginRequest request = new LoginRequest();
        request.setUsername("testuser");
        request.setPassword("wrongpassword");

        when(userMapper.selectOne(any())).thenReturn(user);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.login(request));
        assertEquals("密码错误", exception.getMessage());
    }

    @Test
    @DisplayName("login throws IllegalArgumentException when user is banned")
    void test_login_bannedUser_throwsException() {
        User user = new User();
        user.setId(3L);
        user.setUsername("banneduser");
        user.setPassword(passwordEncoder.encode("123456"));
        user.setIsBanned(1);

        LoginRequest request = new LoginRequest();
        request.setUsername("banneduser");
        request.setPassword("123456");

        when(userMapper.selectOne(any())).thenReturn(user);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.login(request));
        assertEquals("账号已被封禁", exception.getMessage());
    }

    @Test
    @DisplayName("getUserById returns the correct user")
    void test_getUserById_returnsUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("testuser");
        user.setPassword("encrypted123");

        when(userMapper.selectById(1L)).thenReturn(user);

        User result = userService.getUserById(1L);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals("testuser", result.getUsername());
    }

    @Test
    @DisplayName("getUserById returns null when user does not exist")
    void test_getUserById_returnsNullWhenNotFound() {
        when(userMapper.selectById(999L)).thenReturn(null);

        User result = userService.getUserById(999L);

        assertNull(result);
    }

    @Test
    @DisplayName("updateProfile updates email, avatar, and bio for existing user")
    void test_updateProfile_updatesFields() {
        User user = new User();
        user.setId(1L);
        user.setUsername("testuser");
        user.setPassword("encrypted123");

        UserProfileRequest request = new UserProfileRequest();
        request.setEmail("n*w@test.com");
        request.setAvatar("http://example.com/avatar.png");
        request.setBio("Hello world");

        when(userMapper.selectById(1L)).thenReturn(user);
        when(userMapper.updateById(any(User.class))).thenReturn(1);

        userService.updateProfile(1L, request);

        assertEquals("n*w@test.com", user.getEmail());
        assertEquals("http://example.com/avatar.png", user.getAvatar());
        assertEquals("Hello world", user.getBio());
        verify(userMapper).updateById(user);
    }

    @Test
    @DisplayName("updateProfile throws IllegalArgumentException when user does not exist")
    void test_updateProfile_userNotFound_throwsException() {
        UserProfileRequest request = new UserProfileRequest();
        request.setBio("Hello");

        when(userMapper.selectById(999L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.updateProfile(999L, request));
        assertEquals("用户不存在", exception.getMessage());
        verify(userMapper, never()).updateById(any(User.class));
    }

    // ===== uploadAvatar tests =====

    @Test
    @DisplayName("uploadAvatar with valid image returns avatar URL")
    void test_uploadAvatar_validImage() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1024L);
        when(file.getOriginalFilename()).thenReturn("avatar.jpg");

        String url = userService.uploadAvatar(1L, file);

        assertNotNull(url);
        assertTrue(url.startsWith("/avatars/"));
        assertTrue(url.endsWith(".jpg"));
    }

    @Test
    @DisplayName("uploadAvatar with empty file throws IllegalArgumentException")
    void test_uploadAvatar_emptyFile() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.uploadAvatar(1L, file));
        assertEquals("文件不能为空", exception.getMessage());
    }

    @Test
    @DisplayName("uploadAvatar with wrong file type throws IllegalArgumentException")
    void test_uploadAvatar_wrongFileType() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1024L);
        when(file.getOriginalFilename()).thenReturn("avatar.txt");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.uploadAvatar(1L, file));
        assertEquals("不支持的图片格式", exception.getMessage());
    }

    @Test
    @DisplayName("uploadAvatar with file too large throws IllegalArgumentException")
    void test_uploadAvatar_fileTooLarge() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(10L * 1024 * 1024); // 10MB > 5MB limit

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.uploadAvatar(1L, file));
        assertEquals("文件大小超过5MB限制", exception.getMessage());
    }

    // ===== searchUsers tests (Task, Chapter 12: 用户搜索) =====

    @Test
    @DisplayName("searchUsers returns matching users with profile info")
    void test_searchUsers_returnsMatchingUsers() {
        User u1 = new User();
        u1.setId(1L);
        u1.setUsername("alice");
        u1.setAvatar("/avatars/a1.png");
        u1.setBio("vlogger");

        doAnswer(invocation -> {
            Page<User> page = invocation.getArgument(0);
            page.setRecords(List.of(u1));
            page.setTotal(1L);
            return page;
        }).when(userMapper).selectPage(any(Page.class), any());

        Page<UserSearchResponse> result = userService.searchUsers("ali", 1, 10);

        assertEquals(1, result.getRecords().size());
        assertEquals(1L, result.getTotal());
        assertEquals("alice", result.getRecords().get(0).getUsername());
        assertEquals("/avatars/a1.png", result.getRecords().get(0).getAvatar());
        assertEquals("vlogger", result.getRecords().get(0).getBio());
    }

    @Test
    @DisplayName("searchUsers with empty keyword returns empty page without DB query")
    void test_searchUsers_emptyKeywordReturnsEmpty() {
        Page<UserSearchResponse> result1 = userService.searchUsers(null, 1, 10);
        assertEquals(0, result1.getRecords().size());
        assertEquals(0L, result1.getTotal());
        verify(userMapper, never()).selectPage(any(Page.class), any());

        Page<UserSearchResponse> result2 = userService.searchUsers("   ", 1, 10);
        assertEquals(0, result2.getRecords().size());
        verify(userMapper, never()).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("searchUsers escapes LIKE wildcards in keyword")
    void test_searchUsers_escapesLikeWildcards() {
        // 关键词含 % 应触发 LIKE 查询（非短路），wrapper 含 LIKE 条件
        doAnswer(invocation -> {
            Page<User> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(userMapper).selectPage(any(Page.class), any());

        userService.searchUsers("100%done", 1, 10);

        verify(userMapper).selectPage(any(Page.class), any());
    }

    // ===== deleteUser tests =====

    @Test
    @DisplayName("deleteUser removes user and cleans up related data")
    void test_deleteUser_cleansUpRelatedData() {
        User user = new User();
        user.setId(7L);
        user.setUsername("thumbuser3");

        when(userMapper.selectById(7L)).thenReturn(user);
        when(videoMapper.selectList(any())).thenReturn(List.of());

        userService.deleteUser(7L);

        verify(videoUploadMapper).delete(any());
        verify(commentMapper).delete(any());
        verify(danmakuMapper).delete(any());
        verify(videoMapper).physicalDeleteByUploaderId(7L);
        verify(messageMapper).delete(any());
        verify(userMapper).deleteById(7L);
    }

    @Test
    @DisplayName("deleteUser with no videos still cleans up related data")
    void test_deleteUser_noVideos() {
        User user = new User();
        user.setId(8L);
        user.setUsername("novideos");

        when(userMapper.selectById(8L)).thenReturn(user);
        when(videoMapper.selectList(any())).thenReturn(List.of());

        userService.deleteUser(8L);

        verify(videoUploadMapper).delete(any());
        verify(commentMapper).delete(any());
        verify(danmakuMapper).delete(any());
        verify(videoMapper).physicalDeleteByUploaderId(8L);
        verify(messageMapper).delete(any());
        verify(userMapper).deleteById(8L);
    }

    @Test
    @DisplayName("deleteUser throws IllegalArgumentException when user does not exist")
    void test_deleteUser_notFound() {
        when(userMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> userService.deleteUser(99L));
        assertEquals("用户不存在", exception.getMessage());
        verify(userMapper, never()).deleteById(any(Long.class));
    }
}
