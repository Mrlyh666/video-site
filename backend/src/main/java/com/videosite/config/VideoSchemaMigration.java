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
        addReviewColumnIfNotExists();
        addReviewTraceColumnIfNotExists();
        addBanDispositionColumnsIfNotExists();
        addCollectionIdColumnIfNotExists();
        createIndexIfNotExists("idx_danmaku_video", "danmaku", "video_id");
        createIndexIfNotExists("idx_upload_user_md5", "video_uploads", "user_id, file_md5");
        createIndexIfNotExists("idx_upload_status", "video_uploads", "status");
        createIndexIfNotExists("idx_notif_receiver", "notifications", "receiver_id, is_read");
        createIndexIfNotExists("idx_notif_receiver_created", "notifications", "receiver_id, created_at");
        // 首页四种排序维度（最新/最多播放/点赞最多/时长）的索引，避免 ORDER BY 全表排序
        createIndexIfNotExists("idx_videos_created", "videos", "created_at");
        createIndexIfNotExists("idx_videos_views", "videos", "views");
        createIndexIfNotExists("idx_videos_likes", "videos", "likes");
        createIndexIfNotExists("idx_videos_duration", "videos", "duration");
        // 预审核：待审核队列筛选
        createIndexIfNotExists("idx_videos_review", "videos", "review_status");
        // 第二十四章：AI 智能搜索 —— 视频向量表
        createEmbeddingTableIfNotExists();
    }

    /**
     * 视频向量表（第二十四章 P0）：不依赖向量库，向量以 JSON 数组存 MySQL。
     * <p>
     * schema.sql 里也有同一张表；这里再确保一次，是为了让"已存在的库"升级时也能自动建表。
     */
    private void createEmbeddingTableIfNotExists() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS video_embeddings ("
                    + "video_id BIGINT PRIMARY KEY,"
                    + "model VARCHAR(64) NOT NULL,"
                    + "dim INT NOT NULL,"
                    + "vec TEXT NOT NULL,"
                    + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
                    + "FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
            );
        } catch (Exception e) {
            System.err.println("  ⚠️ 创建 video_embeddings 表失败: " + e.getMessage());
        }
    }

    /**
     * 添加 review_status / review_reason 列（不存在则添加），并把存量视频回填为审核通过。
     * <p>
     * 存量视频在上线前就已经是公开的，不能因为引入预审核就全部消失，所以统一回填 APPROVED；
     * 之后上传的新视频由上传流程显式写 PENDING。
     */
    private void addReviewColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN review_status VARCHAR(20) DEFAULT NULL "
                + "COMMENT '审核状态 PENDING待审核 APPROVED已通过 REJECTED已驳回'"
            );
            log.info("数据库迁移完成：videos.review_status 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.review_status 列已存在");
        }
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN review_reason VARCHAR(255) COMMENT '审核驳回原因'"
            );
            log.info("数据库迁移完成：videos.review_reason 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.review_reason 列已存在");
        }
        backfillReviewStatus();
    }

    /** 存量视频回填为已通过，并把列默认值改成 PENDING（新视频默认待审核）。 */
    private void backfillReviewStatus() {
        try {
            int updated = jdbcTemplate.update(
                "UPDATE videos SET review_status = 'APPROVED' WHERE review_status IS NULL"
            );
            if (updated > 0) {
                log.info("数据库迁移完成：{} 个存量视频标记为审核通过", updated);
            }
        } catch (Exception e) {
            log.warn("数据库迁移跳过：存量视频审核状态回填失败：{}", e.getMessage());
        }
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ALTER COLUMN review_status SET DEFAULT 'PENDING'"
            );
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.review_status 默认值设置失败（可能已是 PENDING）");
        }
    }

    /**
     * 添加审核痕迹列 reviewer_id / reviewed_at（不存在则添加）。
     * <p>
     * 只记录"谁在什么时候审的"，不影响可见性；存量视频这两列留空。
     */
    private void addReviewTraceColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN reviewer_id BIGINT COMMENT '审核人（管理员）ID，留存审核痕迹'"
            );
            log.info("数据库迁移完成：videos.reviewer_id 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.reviewer_id 列已存在");
        }
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN reviewed_at DATETIME COMMENT '审核时间'"
            );
            log.info("数据库迁移完成：videos.reviewed_at 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.reviewed_at 列已存在");
        }
    }

    /**
     * 添加封禁处置相关列（不存在则添加）：
     * videos.hidden_by 记录下架来源（ADMIN 手动 / BAN 封禁自动），
     * comments.hidden_by_ban / danmaku.hidden_by_ban 记录因作者被封禁而隐藏。
     * <p>
     * 封禁处置是"软处理"：只标记不可见，解封时按来源恢复，数据本身不删。
     */
    private void addBanDispositionColumnsIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE videos ADD COLUMN hidden_by VARCHAR(16) "
                + "COMMENT '下架来源：ADMIN 管理员手动下架 / BAN 因作者被封禁自动下架（解封后自动恢复）'"
            );
            log.info("数据库迁移完成：videos.hidden_by 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：videos.hidden_by 列已存在");
        }
        try {
            jdbcTemplate.execute(
                "ALTER TABLE comments ADD COLUMN hidden_by_ban TINYINT DEFAULT 0 "
                + "COMMENT '是否因作者被封禁而隐藏 0可见 1隐藏（解封后自动恢复）'"
            );
            log.info("数据库迁移完成：comments.hidden_by_ban 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：comments.hidden_by_ban 列已存在");
        }
        try {
            jdbcTemplate.execute(
                "ALTER TABLE danmaku ADD COLUMN hidden_by_ban TINYINT DEFAULT 0 "
                + "COMMENT '是否因作者被封禁而隐藏 0可见 1隐藏（解封后自动恢复）'"
            );
            log.info("数据库迁移完成：danmaku.hidden_by_ban 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：danmaku.hidden_by_ban 列已存在");
        }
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
