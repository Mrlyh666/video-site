package com.videosite.service.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AI 配置密钥加密器（ch28：AI 设置管理页）。
 * <p>
 * AES-256-GCM：每次加密生成 12 字节随机 IV，存储格式为 Base64(iv || ciphertext+tag)。
 * 密钥来源二选一：
 * 1. ai.config.enc-key（env {@code AI_CONFIG_ENC_KEY}）非空时，用 PBKDF2WithHmacSHA256
 *    （固定盐 videosite/ai-config/v1，120000 次迭代）派生；
 * 2. 否则从 ai.config.key-path（默认 data/ai-config.key）加载 Base64 的 32 字节随机密钥，
 *    文件不存在则自动生成（父目录一并创建）。
 * <p>
 * null/空入参直接返回 null；解密失败（密文被篡改、密钥不匹配等）统一抛
 * IllegalStateException("配置密文损坏或密钥不匹配")。
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);

    /** 默认密钥文件路径（工作目录相对）。 */
    private static final String DEFAULT_KEY_PATH = "data/ai-config.key";

    /** GCM IV 长度（字节）。 */
    private static final int IV_LENGTH = 12;

    /** GCM 认证标签长度（位）。 */
    private static final int TAG_LENGTH_BITS = 128;

    /** AES-256 密钥长度（字节）。 */
    private static final int KEY_LENGTH_BYTES = 32;

    /** PBKDF2 迭代次数。 */
    private static final int PBKDF2_ITERATIONS = 120_000;

    /** PBKDF2 固定盐（口令派生场景，盐不需要保密，固定即可）。 */
    private static final byte[] PBKDF2_SALT = "videosite/ai-config/v1".getBytes(StandardCharsets.UTF_8);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SecretKey key;

    /**
     * @param encKey  配置 ai.config.enc-key（env AI_CONFIG_ENC_KEY）；非空则 PBKDF2 派生密钥
     * @param keyPath 配置 ai.config.key-path；enc-key 为空时从这里加载/创建密钥文件
     */
    public SecretCipher(@Value("${ai.config.enc-key:}") String encKey,
                        @Value("${ai.config.key-path:data/ai-config.key}") String keyPath) {
        this.key = resolveKey(encKey, keyPath);
    }

    /** 加密；null/空入参返回 null。返回 Base64(iv || ciphertext+tag)。 */
    public String encrypt(String plainText) {
        if (plainText == null || plainText.isEmpty()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(cipherText, 0, out, iv.length, cipherText.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("配置加密失败", e);
        }
    }

    /** 解密；null/空入参返回 null。密文损坏或密钥不匹配时抛 IllegalStateException。 */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isEmpty()) {
            return null;
        }
        try {
            byte[] data = Base64.getDecoder().decode(cipherText);
            if (data.length <= IV_LENGTH) {
                throw new IllegalArgumentException("密文长度不足");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_LENGTH_BITS, data, 0, IV_LENGTH));
            byte[] plain = cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // AEADBadTagException（篡改/密钥不匹配）、Base64 解码失败等统一包成同一业务语义
            throw new IllegalStateException("配置密文损坏或密钥不匹配", e);
        }
    }

    private static SecretKey resolveKey(String encKey, String keyPath) {
        if (encKey != null && !encKey.isEmpty()) {
            return deriveKey(encKey);
        }
        String path = keyPath == null || keyPath.isEmpty() ? DEFAULT_KEY_PATH : keyPath;
        return loadOrCreateKey(Path.of(path));
    }

    /** PBKDF2WithHmacSHA256 从口令派生 256 位 AES 密钥。 */
    private static SecretKey deriveKey(String encKey) {
        try {
            PBEKeySpec spec = new PBEKeySpec(encKey.toCharArray(), PBKDF2_SALT,
                    PBKDF2_ITERATIONS, KEY_LENGTH_BYTES * 8);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("配置加密密钥派生失败", e);
        }
    }

    /** 从密钥文件加载 Base64 的 32 字节密钥；不存在则生成并写回（父目录一并创建）。 */
    private static SecretKey loadOrCreateKey(Path path) {
        try {
            if (Files.exists(path)) {
                byte[] keyBytes = Base64.getDecoder().decode(Files.readString(path).trim());
                if (keyBytes.length != KEY_LENGTH_BYTES) {
                    throw new IllegalStateException("密钥文件长度不正确（应为 32 字节）: " + path);
                }
                return new SecretKeySpec(keyBytes, "AES");
            }
            byte[] keyBytes = new byte[KEY_LENGTH_BYTES];
            SECURE_RANDOM.nextBytes(keyBytes);
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, Base64.getEncoder().encodeToString(keyBytes));
            log.warn("已生成 AI 配置加密密钥文件 {}；生产环境建议改用环境变量 AI_CONFIG_ENC_KEY", path);
            return new SecretKeySpec(keyBytes, "AES");
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("AI 配置加密密钥文件读写失败: " + path, e);
        }
    }
}
