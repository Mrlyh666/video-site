package com.videosite.service.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SecretCipher 单测：纯 JUnit + @TempDir，不起 Spring。
 * ch28：AI 设置管理页 —— api-key 的 AES-256-GCM 加解密。
 */
class SecretCipherTest {

    private static final String PLAIN_TEXT = "sk-abc123";

    @TempDir
    Path tempDir;

    /** 用临时目录里的密钥文件构造 cipher（不走环境变量派生路径）。 */
    private SecretCipher newCipher(Path keyPath) {
        return new SecretCipher(null, keyPath.toString());
    }

    @Test
    @DisplayName("encrypt → decrypt 往返等于原文")
    void test_encrypt_decrypt_roundtrip() {
        SecretCipher cipher = newCipher(tempDir.resolve("ai-config.key"));

        String encrypted = cipher.encrypt(PLAIN_TEXT);

        assertEquals(PLAIN_TEXT, cipher.decrypt(encrypted));
    }

    @Test
    @DisplayName("encrypt(null) 与 encrypt(\"\") 均返回 null")
    void test_encrypt_null_returns_null() {
        SecretCipher cipher = newCipher(tempDir.resolve("ai-config.key"));

        assertNull(cipher.encrypt(null));
        assertNull(cipher.encrypt(""));
    }

    @Test
    @DisplayName("密文翻转一个字符后 decrypt 抛 RuntimeException")
    void test_tamper_fails() {
        SecretCipher cipher = newCipher(tempDir.resolve("ai-config.key"));

        String encrypted = cipher.encrypt(PLAIN_TEXT);
        String tampered = flipOneChar(encrypted);

        assertThrows(RuntimeException.class, () -> cipher.decrypt(tampered));
    }

    @Test
    @DisplayName("密文不含明文子串")
    void test_ciphertext_not_plain() {
        SecretCipher cipher = newCipher(tempDir.resolve("ai-config.key"));

        String encrypted = cipher.encrypt(PLAIN_TEXT);

        assertFalse(encrypted.contains(PLAIN_TEXT));
    }

    @Test
    @DisplayName("同一路径构造两次：密钥文件被创建，第二次仍能解密第一次的密文")
    void test_key_file_created() throws Exception {
        // 故意放在不存在的子目录里，验证父目录一并创建
        Path keyPath = tempDir.resolve("sub").resolve("ai-config.key");

        SecretCipher first = newCipher(keyPath);
        String encrypted = first.encrypt(PLAIN_TEXT);

        assertTrue(Files.exists(keyPath), "首次构造应创建密钥文件（含父目录）");
        assertTrue(Files.size(keyPath) > 0, "密钥文件不应为空");

        SecretCipher second = newCipher(keyPath);
        assertEquals(PLAIN_TEXT, second.decrypt(encrypted), "第二次构造应复用已持久化的密钥");
    }

    @Test
    @DisplayName("同 env encKey 构造的两个 cipher 可互通加解密（生产 Docker 走的分支）")
    void test_env_key_interop() {
        // encKey 非空时走 PBKDF2 派生分支，不依赖密钥文件（keyPath 仅为占位）
        SecretCipher first = new SecretCipher("env-enc-key-material",
                tempDir.resolve("env-a.key").toString());
        String encrypted = first.encrypt(PLAIN_TEXT);

        SecretCipher second = new SecretCipher("env-enc-key-material",
                tempDir.resolve("env-b.key").toString());

        assertEquals(PLAIN_TEXT, second.decrypt(encrypted), "同 env 密钥应跨实例互通");
    }

    @Test
    @DisplayName("不同 env encKey 解密抛 IllegalStateException（配置密文损坏或密钥不匹配）")
    void test_env_key_mismatch() {
        SecretCipher first = new SecretCipher("env-key-a",
                tempDir.resolve("mismatch-a.key").toString());
        String encrypted = first.encrypt(PLAIN_TEXT);

        SecretCipher other = new SecretCipher("env-key-b",
                tempDir.resolve("mismatch-b.key").toString());

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> other.decrypt(encrypted));
        assertTrue(ex.getMessage().contains("配置密文损坏或密钥不匹配"));
    }

    /** 翻转密文中间的一个字符（'A'↔'B' 都在 Base64 字母表内，保证密文仍可解码）。 */
    private String flipOneChar(String cipherText) {
        char[] chars = cipherText.toCharArray();
        int idx = chars.length / 2;
        chars[idx] = chars[idx] == 'A' ? 'B' : 'A';
        return new String(chars);
    }
}
