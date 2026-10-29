package com.videosite.service;

import com.videosite.common.JwtUtil;
import com.videosite.dto.LoginRequest;
import com.videosite.dto.LoginResponse;
import com.videosite.dto.RegisterRequest;
import com.videosite.dto.UserProfileRequest;
import com.videosite.entity.User;
import com.videosite.mapper.UserMapper;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final String SECRET = "myVideoSiteSecretKey1234567890123456789012345678901234567890";
    private static final long EXPIRATION = 86400000L;

    @Mock
    private UserMapper userMapper;

    @TempDir
    Path tempDir;

    private UserService userService;
    private BCryptPasswordEncoder passwordEncoder;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtUtil = new JwtUtil(SECRET, EXPIRATION);
        userService = new UserService(userMapper, passwordEncoder, jwtUtil, tempDir.toString());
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
}
