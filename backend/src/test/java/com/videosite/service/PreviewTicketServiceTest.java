package com.videosite.service;

import com.videosite.entity.Video;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreviewTicketServiceTest {

    @Mock
    private VideoMapper videoMapper;

    private PreviewTicketService service;

    @BeforeEach
    void setUp() {
        service = new PreviewTicketService(videoMapper);
    }

    private Video video(long id, long uploaderId, int isDeleted) {
        Video v = new Video();
        v.setId(id);
        v.setUploaderId(uploaderId);
        v.setIsDeleted(isDeleted);
        return v;
    }

    @Test
    @DisplayName("issueForOwner: 作者拿到凭证，能解析回同一个视频")
    void test_issueForOwner_resolvesToVideo() {
        when(videoMapper.selectById(1L)).thenReturn(video(1L, 2L, 0));
        String ticket = service.issueForOwner(1L, 2L);
        assertNotNull(ticket);
        assertEquals(1L, service.resolve(ticket));
    }

    @Test
    @DisplayName("issueForOwner: 不是作者抛 IllegalArgumentException")
    void test_issueForOwner_rejectsOtherUser() {
        when(videoMapper.selectById(1L)).thenReturn(video(1L, 2L, 0));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.issueForOwner(1L, 3L));
        assertEquals("只能预览自己上传的视频", e.getMessage());
    }

    @Test
    @DisplayName("issueForOwner: 视频不存在或已删除都报视频不存在")
    void test_issueForOwner_notFound() {
        when(videoMapper.selectById(99L)).thenReturn(null);
        when(videoMapper.selectById(98L)).thenReturn(video(98L, 2L, 1));
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> service.issueForOwner(99L, 2L));
        assertEquals("视频不存在", e1.getMessage());
        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> service.issueForOwner(98L, 2L));
        assertEquals("视频不存在", e2.getMessage());
    }

    @Test
    @DisplayName("issueForAdmin: 不校验作者，任意未删除视频都给凭证")
    void test_issueForAdmin_issuesForAnyVideo() {
        when(videoMapper.selectById(5L)).thenReturn(video(5L, 9L, 0));
        String ticket = service.issueForAdmin(5L);
        assertEquals(5L, service.resolve(ticket));
    }

    @Test
    @DisplayName("resolve: 未知或空凭证返回 null")
    void test_resolve_unknownReturnsNull() {
        assertNull(service.resolve("nope"));
        assertNull(service.resolve(null));
        assertNull(service.resolve("   "));
    }
}