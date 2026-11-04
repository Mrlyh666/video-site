package com.videosite.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VideoDurationProbe 单元测试（Chapter 16：视频时长记录）。
 * 重点覆盖 toSeconds 纯函数换算与 probe 的 best-effort 防御式降级。
 */
@DisplayName("VideoDurationProbe 视频时长探测")
class VideoDurationProbeTest {

    private final VideoDurationProbe probe = new VideoDurationProbe();

    @TempDir
    Path tempDir;

    // ===== toSeconds 纯函数换算 =====

    @Test
    @DisplayName("toSeconds 正常换算：90000 ticks / 1000 timescale = 90 秒")
    void test_toSeconds_normal() {
        assertEquals(90, probe.toSeconds(90000, 1000));
    }

    @Test
    @DisplayName("toSeconds 四舍五入：1500 / 1000 = 1.5 → 2 秒")
    void test_toSeconds_roundUp() {
        assertEquals(2, probe.toSeconds(1500, 1000));
    }

    @Test
    @DisplayName("toSeconds 四舍五入：1499 / 1000 = 1.499 → 1 秒")
    void test_toSeconds_roundDown() {
        assertEquals(1, probe.toSeconds(1499, 1000));
    }

    @Test
    @DisplayName("toSeconds 零时长返回 0")
    void test_toSeconds_zero() {
        assertEquals(0, probe.toSeconds(0, 1000));
    }

    @Test
    @DisplayName("toSeconds 大数值不溢出：3600 秒")
    void test_toSeconds_largeValue() {
        assertEquals(3600, probe.toSeconds(3600000L, 1000));
    }

    @Test
    @DisplayName("toSeconds 非法 timescale(<=0) 返回 0，不抛异常")
    void test_toSeconds_invalidTimescale() {
        assertEquals(0, probe.toSeconds(1000, 0));
        assertEquals(0, probe.toSeconds(1000, -1));
    }

    // ===== probe 防御式降级 =====

    @Test
    @DisplayName("probe 非 MP4 文件返回 null，不抛异常")
    void test_probe_invalidFile() throws Exception {
        Path fake = tempDir.resolve("fake.mp4");
        Files.write(fake, "not-a-real-video".getBytes());
        assertNull(probe.probe(fake));
    }

    @Test
    @DisplayName("probe 文件不存在返回 null，不抛异常")
    void test_probe_missingFile() {
        Path missing = tempDir.resolve("missing.mp4");
        assertNull(probe.probe(missing));
    }
}
