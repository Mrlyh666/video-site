package com.videosite.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 存量数据库迁移：为 videos 表添加 is_deleted 列，并补充缺失的索引。
 *
 * schema.sql 使用 CREATE TABLE IF NOT EXISTS，无法为已存在的表添加新列或索引。
 * 此组件在应用启动时通过 JdbcTemplate 安全地添加列和索引（不存在则添加，已存在则跳过）。
 *
 * 第14章：视频撤下功能（软删除）。
 */
@Component
public class VideoSchemaMigration implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(VideoSchemaMigration.class);

    private final JdbcTemplate jdbcTemplate;

    public VideoSchemaMigration(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        addColumnIfNotExists();
        addBannedColumnIfNotExists();
        addHiddenColumnIfNotExists();
        addHideReasonColumnIfNotExists();
        addCollectionIdColumnIfNotExists();
        createIndexIfNotExists("idx_danmaku_video", "danmaku", "video_id");
        createIndexIfNotExists("idx_upload_user_md5", "video_uploads", "user_id, file_md5");
        createIndexIfNotExists("idx_upload_status", "video_uploads", "status");
        createIndexIfNotExists("idx_notif_receiver", "notifications", "receiver_id, is_read");
        createIndexIfNotExists("idx_notif_receiver_created", "notifications", "receiver_id, created_at");
    }

    /**
     * 添加 is_deleted 列（不存在则添加）。
     */
    private void addColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN is_deleted TINYINT DEFAULT 0 COMMENT '是否删除 0未删除 1已删除'"
            );
            log.info("数据库迁移完成：videos.is_deleted 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.is_deleted 列已存在");
        }
    }

    /**
     * 添加 is_banned 列（不存在则添加）。
     */
    private void addBannedColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE users ADD COLUMN is_banned TINYINT DEFAULT 0 COMMENT '是否封禁 0正常 1封禁'"
            );
            log.info("数据库迁移完成：users.is_banned 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：users.is_banned 列已存在");
        }
    }

    /**
     * 添加 is_hidden 列（不存在则添加）。
     */
    private void addHiddenColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN is_hidden TINYINT DEFAULT 0 COMMENT '是否下架 0可见 1已下架'"
            );
            log.info("数据库迁移完成：videos.is_hidden 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.is_hidden 列已存在");
        }
    }

    /**
     * 添加 hide_reason 列（不存在则添加）。
     */
    private void addHideReasonColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN hide_reason VARCHAR(255) COMMENT '下架原因（上架后清空）'"
            );
            log.info("数据库迁移完成：videos.hide_reason 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.hide_reason 列已存在");
        }
    }

    /**
     * 添加 video_uploads.collection_id 列（不存在则添加）。
     * 用于上传时持久化用户选择的所属合集，支持续传保留选择。
     */
    private void addCollectionIdColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE video_uploads ADD COLUMN collection_id BIGINT COMMENT '上传时指定的所属合集ID（可空）'"
            );
            log.info("数据库迁移完成：video_uploads.collection_id 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：video_uploads.collection_id 列已存在");
        }
    }

    /**
     * 创建索引（不存在则创建）。
     * 通过查询 INFORMATION_SCHEMA.STATISTICS 判断索引是否存在。
     */
    private void createIndexIfNotExists(String indexName, String tableName, String columnSpec) {
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT COUNT(*) AS cnt FROM INFORMATION_SCHEMA.STATISTICS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                tableName, indexName
            );
            int cnt = rows.get(0).values().iterator().next() != null
                    ? ((Number) rows.get(0).values().iterator().next()).intValue() : 0;
            if (cnt > 0) {
                return; // 索引已存在
            }
            jdbcTemplate.execute(
                "CREATE INDEX " + indexName + " ON " + tableName + " (" + columnSpec + ")"
            );
            log.info("数据库迁移完成：索引 {}.{} 创建成功", tableName, indexName);
        } catch (Exception e) {
            log.warn("数据库迁移跳过：索引 {}.{} 创建失败（可能已存在）", tableName, indexName);
        }
    }
}
