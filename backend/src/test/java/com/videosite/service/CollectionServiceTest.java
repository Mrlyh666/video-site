package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CollectionResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.entity.Collection;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollection;
import com.videosite.mapper.CollectionMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectionMapper;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * 合集服务单测（第十六章补：编辑 / 删除 / 列表）。
 */
@ExtendWith(MockitoExtension.class)
class CollectionServiceTest {

    @Mock
    private CollectionMapper collectionMapper;

    @Mock
    private VideoCollectionMapper videoCollectionMapper;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private UserMapper userMapper;

    private CollectionService collectionService;

    /**
     * Lambda 条件构造器依赖 TableInfo 缓存；纯单测（不起 Spring/MyBatis）里
     * 需要手动预热，否则 getSqlSet()/getSqlSegment() 抛
     * "can not find lambda cache for this entity"。
     */
    @BeforeAll
    static void warmLambdaCache() {
        com.baomidou.mybatisplus.core.MybatisConfiguration configuration =
                new com.baomidou.mybatisplus.core.MybatisConfiguration();
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Collection.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, com.videosite.entity.VideoCollection.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Video.class);
    }

    @BeforeEach
    void setUp() {
        collectionService = new CollectionService(collectionMapper, videoCollectionMapper, videoMapper, userMapper);
    }

    private Collection collection(Long id, Long userId) {
        Collection c = new Collection();
        c.setId(id);
        c.setUserId(userId);
        c.setName("旧名字");
        c.setDescription("旧简介");
        return c;
    }

    // ===== createCollection =====

    @Test
    @DisplayName("createCollection: 名称去空格后入库，返回带上传者名的响应")
    void test_createCollection_trimsNameAndReturnsResponse() {
        User owner = new User();
        owner.setUsername("lyh");
        when(userMapper.selectById(2L)).thenReturn(owner);
        when(collectionMapper.insert(any(Collection.class))).thenAnswer(inv -> {
            Collection c = inv.getArgument(0);
            c.setId(9L);
            return 1;
        });

        CollectionResponse resp = collectionService.createCollection(2L, "  我的合集  ", "简介");

        assertEquals(9L, resp.getId());
        assertEquals("我的合集", resp.getName());
        assertEquals("简介", resp.getDescription());
        assertEquals("lyh", resp.getUploaderName());
        assertEquals(0, resp.getVideoCount());
        ArgumentCaptor<Collection> captor = ArgumentCaptor.forClass(Collection.class);
        verify(collectionMapper).insert(captor.capture());
        assertEquals("我的合集", captor.getValue().getName());
    }

    @Test
    @DisplayName("createCollection: 名称全是空格 → 合集名称不能为空")
    void test_createCollection_blankNameRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.createCollection(2L, "   ", null));
        assertEquals("合集名称不能为空", e.getMessage());
        verify(collectionMapper, never()).insert(any(Collection.class));
    }

    @Test
    @DisplayName("createCollection: 创建者已被删除时 uploaderName 为 null，不报错")
    void test_createCollection_ownerMissingAllowsNullName() {
        when(userMapper.selectById(2L)).thenReturn(null);
        CollectionResponse resp = collectionService.createCollection(2L, "合集", null);
        assertNull(resp.getUploaderName());
    }

    // ===== updateCollection =====

    @Test
    @DisplayName("updateCollection: 名称和简介同改")
    void test_updateCollection_updatesBoth() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));
        when(collectionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        collectionService.updateCollection(2L, 3L, "  新名字 ", " 新简介 ");

        ArgumentCaptor<LambdaUpdateWrapper<Collection>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(collectionMapper).update(isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("name="), "应更新名称: " + sqlSet);
        assertTrue(sqlSet.contains("description="), "应更新简介: " + sqlSet);
        assertTrue(captor.getValue().getSqlSegment().contains("id ="), "应限定合集 id");
    }

    @Test
    @DisplayName("updateCollection: 只传简介时不动名称")
    void test_updateCollection_onlyDescription() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));
        when(collectionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        collectionService.updateCollection(2L, 3L, null, "新的简介");

        ArgumentCaptor<LambdaUpdateWrapper<Collection>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(collectionMapper).update(isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertFalse(sqlSet.contains("name="), "不应更新名称: " + sqlSet);
        assertTrue(sqlSet.contains("description="));
    }

    @Test
    @DisplayName("updateCollection: 简介传空串 → 清空为 NULL")
    void test_updateCollection_blankDescriptionClears() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));
        when(collectionMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        collectionService.updateCollection(2L, 3L, null, "   ");

        ArgumentCaptor<LambdaUpdateWrapper<Collection>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(collectionMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("description="));
    }

    @Test
    @DisplayName("updateCollection: 名称全是空格 → 合集名称不能为空，且不写库")
    void test_updateCollection_blankNameRejected() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.updateCollection(2L, 3L, "  ", null));
        assertEquals("合集名称不能为空", e.getMessage());
        verify(collectionMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("updateCollection: 非拥有者 → 合集不存在或无权操作")
    void test_updateCollection_notOwnerRejected() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.updateCollection(99L, 3L, "新名字", null));
        assertEquals("合集不存在或无权操作", e.getMessage());
        verify(collectionMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("updateCollection: 合集不存在 → 合集不存在或无权操作")
    void test_updateCollection_notFoundRejected() {
        when(collectionMapper.selectById(404L)).thenReturn(null);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.updateCollection(2L, 404L, "新名字", null));
        assertEquals("合集不存在或无权操作", e.getMessage());
        verify(collectionMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("updateCollection: 两个字段都没传 → 不写库")
    void test_updateCollection_nothingToUpdate() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));

        collectionService.updateCollection(2L, 3L, null, null);

        verify(collectionMapper, never()).update(any(), any());
    }

    // ===== deleteCollection =====

    @Test
    @DisplayName("deleteCollection: 拥有者删除成功")
    void test_deleteCollection_ownerDeletes() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));
        when(collectionMapper.deleteById(3L)).thenReturn(1);

        collectionService.deleteCollection(2L, 3L);

        verify(collectionMapper).deleteById(3L);
    }

    @Test
    @DisplayName("deleteCollection: 非拥有者不能删")
    void test_deleteCollection_notOwnerRejected() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.deleteCollection(99L, 3L));
        assertEquals("合集不存在或无权操作", e.getMessage());
        verify(collectionMapper, never()).deleteById(any(java.io.Serializable.class));
    }

    @Test
    @DisplayName("deleteCollection: 合集不存在不能删")
    void test_deleteCollection_notFound() {
        when(collectionMapper.selectById(404L)).thenReturn(null);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> collectionService.deleteCollection(2L, 404L));
        assertEquals("合集不存在或无权操作", e.getMessage());
        verify(collectionMapper, never()).deleteById(any(java.io.Serializable.class));
    }

    // ===== listCollections =====

    @Test
    @DisplayName("listCollections: 没有合集 → 空列表，不再查关联表")
    void test_listCollections_empty() {
        when(collectionMapper.selectList(any())).thenReturn(List.of());

        assertTrue(collectionService.listCollections(2L).isEmpty());
        verifyNoInteractions(videoCollectionMapper);
    }

    @Test
    @DisplayName("listCollections: 有合集但还没视频 → videoCount=0、无封面、带上传者名")
    void test_listCollections_countsAndOwnerName() {
        Collection c = collection(3L, 2L);
        c.setName("合集A");
        when(collectionMapper.selectList(any())).thenReturn(List.of(c));
        when(videoCollectionMapper.selectList(any())).thenReturn(List.of());
        User owner = new User();
        owner.setUsername("lyh");
        when(userMapper.selectById(2L)).thenReturn(owner);

        List<CollectionResponse> result = collectionService.listCollections(2L);

        assertEquals(1, result.size());
        assertEquals("合集A", result.get(0).getName());
        assertEquals(0, result.get(0).getVideoCount());
        assertEquals("lyh", result.get(0).getUploaderName());
        assertNull(result.get(0).getCoverThumbnail());
    }

    // ===== ch29 Task 5：合集视频列表完整公开谓词 =====

    @Test
    @DisplayName("getCollectionVideos: 只返回完整公开谓词的视频（私密/待审/已下架均排除）")
    void test_getCollectionVideos_excludesPrivate() {
        when(collectionMapper.selectById(3L)).thenReturn(collection(3L, 2L));
        VideoCollection vc = new VideoCollection();
        vc.setCollectionId(3L);
        vc.setVideoId(7L);
        when(videoCollectionMapper.selectList(any())).thenReturn(List.of(vc));
        Video publicVideo = new Video();
        publicVideo.setId(7L);
        publicVideo.setTitle("公开视频");
        publicVideo.setUploaderId(2L);
        when(videoMapper.selectList(any())).thenReturn(List.of(publicVideo));
        User owner = new User();
        owner.setUsername("lyh");
        when(userMapper.selectById(2L)).thenReturn(owner);

        List<VideoListResponse> result = collectionService.getCollectionVideos(3L);

        assertEquals(1, result.size());
        assertEquals("公开视频", result.get(0).getTitle());

        // 谓词必须下推到 SQL：MP 条件值是懒格式化，先 getTargetSql() 再断言参数
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectList(captor.capture());
        LambdaQueryWrapper<Video> wrapper = captor.getValue();
        String sql = wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "合集视频列表必须带 visibility='PUBLIC' 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(ReviewStatus.APPROVED),
                "合集视频列表必须带 review_status='APPROVED' 条件（修待审泄露）：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(0),
                "合集视频列表必须带 is_hidden=0 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(sql.contains("id IN"), "必须按合集内视频 id 查询：" + sql);
    }
}
