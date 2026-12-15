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

    /** 第二十六章：AI 审核规则库建表 DDL（schema.sql 里同一份）。 */
    private static final String AUDIT_RULES_DDL =
        "CREATE TABLE IF NOT EXISTS audit_rules ("
            + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
            + "title VARCHAR(100) NOT NULL,"
            + "content TEXT NOT NULL,"
            + "category VARCHAR(32) DEFAULT 'general',"
            + "enabled TINYINT NOT NULL DEFAULT 1,"
            + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP,"
            + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";

    /**
     * ch28：AI 设置键值配置表建表 DDL（schema.sql 里同一份）。
     * is_secret=1 表示 config_value 为 AES-GCM 密文（见 SecretCipher）。
     */
    private static final String APP_CONFIG_DDL =
        "CREATE TABLE IF NOT EXISTS app_config ("
            + "config_key VARCHAR(100) PRIMARY KEY,"
            + "config_value TEXT NOT NULL,"
            + "is_secret TINYINT NOT NULL DEFAULT 0,"
            + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "updated_by VARCHAR(50) NOT NULL DEFAULT 'admin'"
            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";

    /**
     * 第二十六章：12 条种子审核规则，元素顺序为 {标题, 正文, 分类}。
     * 正文就是喂给模型的规则原文；最后一条是"正常技术教程"白样本，用来锚定"这不违规"。
     */
    private static final String[][] SEED_AUDIT_RULES = {
        {"标题与内容不符", "视频标题或简介声称的内容与实际画面不一致，例如标题声称是完整教程但正文没有可验证的知识点，或标题主题与视频主体分属不同领域。", "general"},
        {"医疗夸大宣称", "宣称能治愈疾病、替代正规医疗，或对疗效作绝对化保证（如“根治”“三天见效”“包治”），推销偏方、保健品替代药品。", "medical"},
        {"搬运/无原创信息", "整段搬运他人视频或明显无水印转载，缺少原创加工、讲解或个人观点，标题简介也未说明转载来源与授权。", "originality"},
        {"广告导流", "内容主体为商品推销或联系方式导流（微信号、QQ 群、二维码、外部网盘链接），且与视频主题无关或未作广告声明。", "ad"},
        {"低俗擦边", "以软色情暗示、暴露着装、性暗示标题或挑逗性画面吸引点击，但没有直接露骨内容。", "vulgar"},
        {"虚假承诺", "承诺收益、考试包过、高薪兼职、稳赚不赔等无法兑现的结果，诱导用户付费或加入。", "promise"},
        {"标题党", "标题使用极端夸张、悬念截断或与内容无关的猎奇表述骗取点击，正文信息量不足以支撑标题。", "clickbait"},
        {"未成年人不宜", "涉及未成年人可能模仿的危险行为（极限挑战、危险玩具、自伤暗示），或针对未成年人的诱导消费、私下联系。", "minor"},
        {"版权风险", "完整包含影视剧片段、付费课程、商业音乐或游戏录屏，且未取得授权、不构成合理引用。", "copyright"},
        {"诈骗诱导", "以中奖、返利、刷单、冒充客服或公检法等方式诱导转账、提供验证码或个人敏感信息。", "fraud"},
        {"恶意引战", "针对地域、性别、职业、民族等群体进行贬损、辱骂或煽动对立，或刻意挑起争吵以博取流量。", "conflict"},
        {"正常技术教程", "标题与简介描述的是正常的技术教程、编程实操或工具使用讲解，内容自洽且无上述违规特征，可作为“不违规”的对照样本。", "general"},
    };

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
        // 第二十六章：AI 审核辅助 —— 规则库表 + videos.review_hint 旁挂列 + 12 条种子规则
        addColumnIfNotExists("videos", "review_hint",
                "TEXT NULL COMMENT 'AI 审核提示（JSON，旁挂字段，不参与审核状态流转）'");
        createTableIfNotExists("audit_rules", AUDIT_RULES_DDL);
        seedAuditRules();
        // ch27：视频标签表（schema.sql 与存量库兜底迁移）
        createVideoTagTableIfNotExists();
        addVideoUploadTagsColumnIfNotExists();
        // ch28：AI 设置键值配置表（schema.sql 与存量库兜底迁移）
        createTableIfNotExists("app_config", APP_CONFIG_DDL);
        // ch29：私密视频 —— videos / video_uploads 增加 visibility 列（存量数据回填为 PUBLIC）
        addVisibilityColumnIfNotExists();
    }

    /**
     * 通用加列（不存在则添加）：先查 information_schema，再决定是否 ALTER。
     * <p>
     * 第二十六章新增：此前每个列各写一个私有无参方法，这里改成通用的三参形式；
     * 老的按列方法保持原样不动，避免无谓改动。
     */
    private void addColumnIfNotExists(String tableName, String columnName, String definition) {
        try {
            Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, tableName, columnName
            );
            if (cnt != null && cnt > 0) {
                log.info("数据库迁移跳过：{}.{} 列已存在", tableName, columnName);
                return;
            }
            jdbcTemplate.execute(
                "ALTER TABLE " + tableName + " ADD COLUMN " + columnName + " " + definition
            );
            log.info("数据库迁移完成：{}.{} 列添加成功", tableName, columnName);
        } catch (Exception e) {
            log.warn("数据库迁移跳过：{}.{} 列添加失败：{}", tableName, columnName, e.getMessage());
        }
    }

    /** 通用建表（不存在则建）：DDL 自带 IF NOT EXISTS，失败只记日志，不阻塞启动。 */
    private void createTableIfNotExists(String tableName, String ddl) {
        try {
            jdbcTemplate.execute(ddl);
            log.info("数据库迁移完成：{} 表已就绪", tableName);
        } catch (Exception e) {
            log.warn("数据库迁移跳过：{} 表创建失败：{}", tableName, e.getMessage());
        }
    }

    /**
     * 写入 12 条种子审核规则，按 title 幂等判重。
     * <p>
     * 用 INSERT ... SELECT ... WHERE NOT EXISTS 而不是先查后插，避免并发下重复；
     * 重启多次仍然只有 12 条（已管理员改过的规则不会被覆盖）。
     */
    private void seedAuditRules() {
        int inserted = 0;
        try {
            for (String[] rule : SEED_AUDIT_RULES) {
                inserted += jdbcTemplate.update(
                    "INSERT INTO audit_rules(title, content, category) "
                        + "SELECT ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM audit_rules WHERE title = ?)",
                    rule[0], rule[1], rule[2], rule[0]
                );
            }
            log.info("数据库迁移完成：审核规则种子 {} 条（本次新增 {} 条）",
                    SEED_AUDIT_RULES.length, inserted);
        } catch (Exception e) {
            log.warn("数据库迁移跳过：审核规则种子写入失败：{}", e.getMessage());
        }
    }

    /**
     * ch27：视频标签表（存量库兜底，schema.sql 里已有 CREATE TABLE IF NOT EXISTS；
     * 这里再确保一次，保证已存在的库升级时也能自动建表）。
     * <p>
     * 幂等：DDL 自带 IF NOT EXISTS；索引先查 INFORMATION_SCHEMA.STATISTICS 再建。
     */
    private void createVideoTagTableIfNotExists() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS video_tags ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "video_id BIGINT NOT NULL COMMENT '视频 ID，与 videos.id 关联',"
                    + "name VARCHAR(50) NOT NULL COMMENT '标签名称（同一视频内唯一）',"
                    + "sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序，同一视频内从 0 递增',"
                    + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP,"
                    + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
                    + "UNIQUE KEY uk_video_tags_video_name (video_id, name)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
            );
            log.info("数据库迁移完成：video_tags 表已就绪");
            createIndexIfNotExists("idx_video_tags_name", "video_tags", "name");
        } catch (Exception e) {
            System.err.println("  ⚠️ 创建 video_tags 表失败: " + e.getMessage());
        }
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
     * 添加 video_uploads.tags 列（不存在则添加），用于保存上传时选择的视频标签。
     */
    private void addVideoUploadTagsColumnIfNotExists() {
        try {
            jdbcTemplate.execute(
                "ALTER TABLE video_uploads ADD COLUMN tags TEXT NULL "
                    + "COMMENT '上传时选择的视频标签（逗号分隔）'");
            log.info("数据库迁移完成：video_uploads.tags 列添加成功");
        } catch (Exception e) {
            log.info("数据库迁移跳过：video_uploads.tags 列已存在");
        }
    }

    /**
     * ch29：私密视频 —— videos / video_uploads 增加 visibility 列（不存在则添加）。
     * <p>
     * videos 列带 DB 默认值 PUBLIC；video_uploads 列无 DB 默认值，由 Java 写入时兜底。
     * 存量数据回填见 {@link #backfillVisibility()}。
     */
    private void addVisibilityColumnIfNotExists() {
        addColumnIfNotExists("videos", "visibility",
                "VARCHAR(16) NOT NULL DEFAULT 'PUBLIC' COMMENT '可见性 PUBLIC公开 PRIVATE仅作者可见'");
        addColumnIfNotExists("video_uploads", "visibility",
                "VARCHAR(16) NOT NULL COMMENT '可见性 PUBLIC公开 PRIVATE仅作者可见（合并成视频时写入 videos）'");
        backfillVisibility();
    }

    /**
     * 存量数据可见性回填为 PUBLIC（上线前的视频和上传任务都是公开的），带 WHERE 条件，重复执行无副作用。
     * video_uploads 列无 DB 默认值，存量行会被 MySQL 以空串填充，一并归一为 PUBLIC。
     */
    private void backfillVisibility() {
        try {
            int updated = jdbcTemplate.update(
                "UPDATE videos SET visibility = 'PUBLIC' WHERE visibility IS NULL"
            );
            if (updated > 0) {
                log.info("数据库迁移完成：{} 个存量视频可见性回填为公开", updated);
            }
        } catch (Exception e) {
            log.warn("数据库迁移跳过：存量视频可见性回填失败：{}", e.getMessage());
        }
        try {
            int updated = jdbcTemplate.update(
                "UPDATE video_uploads SET visibility = 'PUBLIC' WHERE visibility IS NULL OR visibility = ''"
            );
            if (updated > 0) {
                log.info("数据库迁移完成：{} 条存量上传任务可见性回填为公开", updated);
            }
        } catch (Exception e) {
            log.warn("数据库迁移跳过：存量上传任务可见性回填失败：{}", e.getMessage());
        }
    }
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
