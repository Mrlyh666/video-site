package com.videosite.service;

import com.videosite.common.Visibility;
import com.videosite.dto.UploadInitRequest;
import com.videosite.dto.UploadInitResponse;
import com.videosite.dto.UploadMergeRequest;
import com.videosite.dto.UploadVerifyResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.VideoUploadMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChunkedUploadServiceTest {

    @Mock
    private VideoUploadMapper videoUploadMapper;

    @Mock
    private VideoService videoService;

    @TempDir
    Path chunkDirRoot;

    private ChunkedUploadService service;

    /**
     * LambdaUpdateWrapper 需要实体元数据才能把 {@code VideoUpload::getVideoId} 解析成列名，
     * 单测没有 Spring/MyBatis 启动流程，这里手动注册（与其他 ServiceTest 同一做法）。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, VideoUpload.class);
    }

    @BeforeEach
    void setUp() {
        // chunk-path 指向临时目录
        service = new ChunkedUploadService(videoUploadMapper, videoService, chunkDirRoot.toString());
    }

    private UploadInitRequest buildRequest(String md5, String fileName, long fileSize, int chunkSize, int totalChunks) {
        UploadInitRequest req = new UploadInitRequest();
        req.setFileMd5(md5);
        req.setFileName(fileName);
        req.setFileSize(fileSize);
        req.setChunkSize(chunkSize);
        req.setTotalChunks(totalChunks);
        req.setTitle("测试视频");
        req.setDescription("简介");
        return req;
    }

    private VideoUpload buildUpload(String uploadId, Long userId, String md5, String status, int totalChunks, Long videoId) {
        VideoUpload upload = new VideoUpload();
        upload.setUploadId(uploadId);
        upload.setUserId(userId);
        upload.setFileMd5(md5);
        upload.setFileName("test.mp4");
        upload.setFileSize(1024L);
        upload.setChunkSize(1024 * 1024);
        upload.setTotalChunks(totalChunks);
        upload.setTitle("测试视频");
        upload.setDescription("简介");
        upload.setStatus(status);
        upload.setVideoId(videoId);
        return upload;
    }

    // ===== init =====

    @Test
    @DisplayName("init 新建任务：返回 uploadId，秒传/续传均未命中")
    void test_init_createsNewTask() {
        UploadInitRequest req = buildRequest("abc123", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);

        // 秒传检查、续传检查均未命中
        when(videoUploadMapper.selectOne(any())).thenReturn(null, null);
        when(videoUploadMapper.insert(any(VideoUpload.class))).thenAnswer(inv -> {
            VideoUpload u = inv.getArgument(0);
            u.setId(1L);
            return 1;
        });

        UploadInitResponse resp = service.init(req, 100L);

        assertNotNull(resp.getUploadId());
        assertFalse(resp.isUploaded());
        assertNotNull(resp.getUploadedChunks());
        assertTrue(resp.getUploadedChunks().isEmpty());
        // 分片目录已创建
        assertTrue(Files.exists(chunkDirRoot.resolve(resp.getUploadId())));
        verify(videoUploadMapper, times(1)).insert(any(VideoUpload.class));
    }

    @Test
    @DisplayName("init 秒传命中：同用户已 MERGED 同 MD5，直接返回 videoId")
    void test_init_second传Hit() {
        UploadInitRequest req = buildRequest("abc123", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);

        VideoUpload merged = buildUpload("old-id", 100L, "abc123", "MERGED", 5, 999L);
        when(videoUploadMapper.selectOne(any())).thenReturn(merged);

        UploadInitResponse resp = service.init(req, 100L);

        assertTrue(resp.isUploaded());
        assertEquals(999L, resp.getVideoId());
        assertNull(resp.getUploadId());
        verify(videoUploadMapper, never()).insert(any(VideoUpload.class));
    }

    @Test
    @DisplayName("init 断点续传：复用同用户同 MD5 的 UPLOADING 任务，返回已传分片")
    void test_init_resumesExistingTask() throws IOException {
        UploadInitRequest req = buildRequest("abc123", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);

        VideoUpload existing = buildUpload("existing-id", 100L, "abc123", "UPLOADING", 5, null);
        // 第一次 selectOne（秒传）返回 null，第二次（续传）返回 existing
        when(videoUploadMapper.selectOne(any())).thenReturn(null, existing);

        // 在分片目录预置已上传的分片 0、2
        Path chunkDir = chunkDirRoot.resolve("existing-id");
        Files.createDirectories(chunkDir);
        Files.write(chunkDir.resolve("0"), "chunk0".getBytes());
        Files.write(chunkDir.resolve("2"), "chunk2".getBytes());

        UploadInitResponse resp = service.init(req, 100L);

        assertEquals("existing-id", resp.getUploadId());
        assertFalse(resp.isUploaded());
        assertEquals(List.of(0, 2), resp.getUploadedChunks());
        verify(videoUploadMapper, never()).insert(any(VideoUpload.class));
    }

    @Test
    @DisplayName("init 校验：分片大小超范围")
    void test_init_validatesChunkSize() {
        UploadInitRequest req = buildRequest("abc123", "test.mp4", 10L * 1024 * 1024, 100, 5);
        assertThrows(IllegalArgumentException.class, () -> service.init(req, 100L));
    }

    @Test
    @DisplayName("init 校验：文件大小超 10GB")
    void test_init_validatesFileSize() {
        UploadInitRequest req = buildRequest("abc123", "test.mp4", 11L * 1024 * 1024 * 1024, 2 * 1024 * 1024, 5);
        assertThrows(IllegalArgumentException.class, () -> service.init(req, 100L));
    }

    @Test
    @DisplayName("init 校验：不支持的扩展名")
    void test_init_validatesExtension() {
        UploadInitRequest req = buildRequest("abc123", "test.txt", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);
        assertThrows(IllegalArgumentException.class, () -> service.init(req, 100L));
    }

    @Test
    @DisplayName("init 暂存 visibility：PRIVATE 原样写入，缺省/非法显式回落 PUBLIC")
    void test_init_storesVisibility() {
        // 3 次 init，每次各查 2 次（秒传 + 续传），均未命中
        when(videoUploadMapper.selectOne(any())).thenReturn(null, null, null, null, null, null);
        when(videoUploadMapper.insert(any(VideoUpload.class))).thenAnswer(inv -> {
            VideoUpload u = inv.getArgument(0);
            u.setId(1L);
            return 1;
        });

        // PRIVATE：原样暂存
        UploadInitRequest privateReq = buildRequest("md5-private", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);
        privateReq.setVisibility(Visibility.PRIVATE);
        service.init(privateReq, 100L);

        // 缺省：显式回落 PUBLIC（video_uploads.visibility 无 DB 默认值，INSERT 必须带该列）
        UploadInitRequest defaultReq = buildRequest("md5-default", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);
        service.init(defaultReq, 100L);

        // 非法值：回落 PUBLIC，不抛 400
        UploadInitRequest invalidReq = buildRequest("md5-invalid", "test.mp4", 10L * 1024 * 1024, 2 * 1024 * 1024, 5);
        invalidReq.setVisibility("NOT_A_VISIBILITY");
        service.init(invalidReq, 100L);

        ArgumentCaptor<VideoUpload> captor = ArgumentCaptor.forClass(VideoUpload.class);
        verify(videoUploadMapper, times(3)).insert(captor.capture());
        List<VideoUpload> inserted = captor.getAllValues();
        assertEquals(Visibility.PRIVATE, inserted.get(0).getVisibility());
        assertEquals(Visibility.PUBLIC, inserted.get(1).getVisibility());
        assertEquals(Visibility.PUBLIC, inserted.get(2).getVisibility());
    }

    // ===== uploadChunk =====

    @Test
    @DisplayName("uploadChunk 保存分片文件")
    void test_uploadChunk_savesFile() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 3, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        MultipartFile chunk = mockChunk("chunk-data".getBytes());

        service.uploadChunk("uid", 1, chunk, 100L);

        Path saved = chunkDirRoot.resolve("uid").resolve("1");
        assertTrue(Files.exists(saved));
        assertEquals("chunk-data", Files.readString(saved));
    }

    @Test
    @DisplayName("uploadChunk 拒绝越界分片索引")
    void test_uploadChunk_rejectsOutOfRange() {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 3, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        // 越界校验在 transferTo 之前抛出，chunk 无需桩
        MultipartFile chunk = mock(MultipartFile.class);
        assertThrows(IllegalArgumentException.class, () -> service.uploadChunk("uid", 5, chunk, 100L));
        assertThrows(IllegalArgumentException.class, () -> service.uploadChunk("uid", -1, chunk, 100L));
    }

    @Test
    @DisplayName("uploadChunk 拒绝非拥有者")
    void test_uploadChunk_rejectsWrongUser() {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 3, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        // 归属校验在 chunk 操作前抛出
        MultipartFile chunk = mock(MultipartFile.class);
        assertThrows(IllegalArgumentException.class, () -> service.uploadChunk("uid", 0, chunk, 200L));
    }

    // ===== verify =====

    @Test
    @DisplayName("verify 返回已上传分片列表")
    void test_verify_returnsUploadedChunks() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 4, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        Files.write(chunkDir.resolve("0"), "a".getBytes());
        Files.write(chunkDir.resolve("2"), "c".getBytes());

        UploadVerifyResponse resp = service.verify("uid", 100L);

        assertFalse(resp.isUploaded());
        assertEquals(List.of(0, 2), resp.getUploadedChunks());
    }

    @Test
    @DisplayName("verify 已合并任务返回 uploaded=true + videoId")
    void test_verify_returnsMerged() {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "MERGED", 4, 555L);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        UploadVerifyResponse resp = service.verify("uid", 100L);

        assertTrue(resp.isUploaded());
        assertEquals(555L, resp.getVideoId());
    }

    // ===== merge =====

    @Test
    @DisplayName("merge 合并分片、调 finalizeVideo、更新状态、删除分片目录")
    void test_merge_combinesAndFinalizes() throws IOException, java.security.NoSuchAlgorithmException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 3, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        // 预置全部分片
        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        Files.write(chunkDir.resolve("0"), "part0".getBytes());
        Files.write(chunkDir.resolve("1"), "part1".getBytes());
        Files.write(chunkDir.resolve("2"), "part2".getBytes());

        // 计算合并内容的 MD5（用于合并后校验）
        byte[] concatenated = "part0part1part2".getBytes();
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(concatenated);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        String correctMd5 = sb.toString();
        upload.setFileMd5(correctMd5);

        VideoUploadResponse finalizeResp = new VideoUploadResponse();
        finalizeResp.setVideoId(777L);
        finalizeResp.setFilename("final.mp4");
        finalizeResp.setUrl("/videos/final.mp4");
        when(videoService.finalizeVideo(any(Path.class), eq("test.mp4"), eq("测试视频"), eq("简介"), eq(100L), isNull(), isNull(), eq(Visibility.PUBLIC)))
                .thenReturn(finalizeResp);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5(correctMd5);

        VideoUploadResponse resp = service.merge(req, 100L);

        assertEquals(777L, resp.getVideoId());
        // 状态更新为 MERGED + videoId
        assertEquals("MERGED", upload.getStatus());
        assertEquals(777L, upload.getVideoId());
        verify(videoUploadMapper).updateById(upload);
        // 分片目录已删除
        assertFalse(Files.exists(chunkDir));
    }

    @Test
    @DisplayName("merge 透传暂存的 visibility 给 finalizeVideo")
    void test_merge_passesVisibilityToFinalize() throws Exception {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 1, null);
        // init 阶段暂存的可见性
        upload.setVisibility(Visibility.PRIVATE);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        // 预置全部分片（1 个）
        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        byte[] content = "part0".getBytes();
        Files.write(chunkDir.resolve("0"), content);

        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(content)) sb.append(String.format("%02x", b));
        String correctMd5 = sb.toString();
        upload.setFileMd5(correctMd5);

        VideoUploadResponse finalizeResp = new VideoUploadResponse();
        finalizeResp.setVideoId(778L);
        when(videoService.finalizeVideo(any(Path.class), any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(finalizeResp);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5(correctMd5);

        VideoUploadResponse resp = service.merge(req, 100L);

        assertEquals(778L, resp.getVideoId());
        // init 暂存的 PRIVATE 透传给 finalizeVideo（第 8 参）
        ArgumentCaptor<String> visibilityCaptor = ArgumentCaptor.forClass(String.class);
        verify(videoService).finalizeVideo(any(Path.class), eq("test.mp4"), eq("测试视频"), eq("简介"),
                eq(100L), isNull(), isNull(), visibilityCaptor.capture());
        assertEquals(Visibility.PRIVATE, visibilityCaptor.getValue());
    }

    @Test
    @DisplayName("merge 拒绝分片不完整")
    void test_merge_rejectsIncompleteChunks() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 3, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        Files.write(chunkDir.resolve("0"), "part0".getBytes());
        // 缺 1、2

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5("abc");

        assertThrows(IllegalArgumentException.class, () -> service.merge(req, 100L));
        verify(videoService, never()).finalizeVideo(any(), any(), any(), any(), anyLong(), any(), isNull(), any());
    }

    @Test
    @DisplayName("merge 拒绝 MD5 不匹配")
    void test_merge_rejectsMd5Mismatch() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 2, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5("different-md5");

        assertThrows(IllegalArgumentException.class, () -> service.merge(req, 100L));
        verify(videoService, never()).finalizeVideo(any(), any(), any(), any(), anyLong(), any(), isNull(), any());
    }

    @Test
    @DisplayName("merge 幂等：已 MERGED 直接返回，不重复合并")
    void test_merge_idempotent() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "MERGED", 2, 888L);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5("abc");

        VideoUploadResponse resp = service.merge(req, 100L);

        assertEquals(888L, resp.getVideoId());
        verify(videoService, never()).finalizeVideo(any(), any(), any(), any(), anyLong(), any(), isNull(), any());
    }

    @Test
    @DisplayName("merge 自愈：合并后 MD5 不匹配 → 清空分片目录，重试可全量重传")
    void test_merge_md5MismatchAfterMerge_clearsChunks() throws Exception {
        VideoUpload upload = buildUpload("uid", 100L, "claimed-md5", "UPLOADING", 2, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        Files.write(chunkDir.resolve("0"), "part0".getBytes());
        Files.write(chunkDir.resolve("1"), "part1".getBytes());
        // 合并后的真实 MD5 与任务声称的不一致（模拟某个分片在传输/落盘时损坏）

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5("claimed-md5");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.merge(req, 100L));
        assertTrue(ex.getMessage().contains("MD5不匹配"));
        // 分片目录已清空 → 下次 init 的 scanChunks 返回空列表，重试变成全量重传
        assertFalse(Files.exists(chunkDir));
        verify(videoService, never()).finalizeVideo(any(), any(), any(), any(), anyLong(), any(), isNull(), any());
    }

    @Test
    @DisplayName("merge 崩溃恢复：videoId 已落地但状态未更新 → 直接返回已有视频，不重复入库")
    void test_merge_crashRecovery_videoIdSet_returnsExistingVideo() throws IOException {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 2, 888L);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5("abc");

        VideoUploadResponse resp = service.merge(req, 100L);

        assertEquals(888L, resp.getVideoId());
        // 不再走 finalizeVideo（视频上一次已入库）
        verify(videoService, never()).finalizeVideo(any(), any(), any(), any(), anyLong(), any(), isNull(), any());
        // 状态补写成 MERGED
        assertEquals("MERGED", upload.getStatus());
        verify(videoUploadMapper).updateById(upload);
    }

    @Test
    @DisplayName("merge 两步落库：先持久化 videoId，再写 MERGED 状态")
    void test_merge_persistsVideoIdBeforeStatusUpdate() throws Exception {
        VideoUpload upload = buildUpload("uid", 100L, "abc", "UPLOADING", 1, null);
        when(videoUploadMapper.selectOne(any())).thenReturn(upload);

        Path chunkDir = chunkDirRoot.resolve("uid");
        Files.createDirectories(chunkDir);
        byte[] content = "part0".getBytes();
        Files.write(chunkDir.resolve("0"), content);

        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(content)) sb.append(String.format("%02x", b));
        String correctMd5 = sb.toString();
        upload.setFileMd5(correctMd5);

        VideoUploadResponse finalizeResp = new VideoUploadResponse();
        finalizeResp.setVideoId(779L);
        when(videoService.finalizeVideo(any(Path.class), any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(finalizeResp);

        UploadMergeRequest req = new UploadMergeRequest();
        req.setUploadId("uid");
        req.setFileMd5(correctMd5);

        service.merge(req, 100L);

        // 顺序：update(null, wrapper) 只写 videoId → updateById 写 MERGED 状态
        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(videoUploadMapper);
        inOrder.verify(videoUploadMapper).update(isNull(), any());
        inOrder.verify(videoUploadMapper).updateById(upload);
    }

    // ===== helper =====

    /**
     * 构造一个写入真实字节的 MultipartFile 分片 mock。
     */
    private MultipartFile mockChunk(byte[] content) {
        MultipartFile mock = mock(MultipartFile.class);
        when(mock.isEmpty()).thenReturn(false);
        try {
            doAnswer(inv -> {
                Path target = inv.getArgument(0);
                Files.write(target, content);
                return null;
            }).when(mock).transferTo(any(Path.class));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return mock;
    }
}
