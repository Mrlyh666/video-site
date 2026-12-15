-- 创建数据库
CREATE DATABASE IF NOT EXISTS video_site CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

USE video_site;

-- 用户表
CREATE TABLE IF NOT EXISTS users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    email VARCHAR(100) UNIQUE,
    avatar VARCHAR(255),
    bio TEXT,
    is_banned TINYINT DEFAULT 0 COMMENT '是否封禁 0正常 1封禁',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 管理员表
CREATE TABLE IF NOT EXISTS admins (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 视频表
CREATE TABLE IF NOT EXISTS videos (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    filename VARCHAR(255) NOT NULL,
    url VARCHAR(500) NOT NULL,
    thumbnail VARCHAR(500),
    uploader_id BIGINT NOT NULL,
    views INT DEFAULT 0,
    likes INT DEFAULT 0,
    duration INT,
    file_size BIGINT,
    is_deleted TINYINT DEFAULT 0 COMMENT '是否删除 0未删除 1已删除',
    is_hidden TINYINT DEFAULT 0 COMMENT '是否下架 0可见 1已下架（管理员操作，可恢复）',
    hide_reason VARCHAR(255) COMMENT '下架原因（管理员操作，上架后清空）',
    hidden_by VARCHAR(16) COMMENT '下架来源：ADMIN 管理员手动下架 / BAN 因作者被封禁自动下架（解封后自动恢复）',
    review_status VARCHAR(20) DEFAULT 'PENDING' COMMENT '审核状态 PENDING待审核 APPROVED已通过 REJECTED已驳回（历史视频迁移时回填为 APPROVED）',
    review_reason VARCHAR(255) COMMENT '审核驳回原因（管理员操作）',
    reviewer_id BIGINT COMMENT '审核人（管理员）ID，留存审核痕迹',
    reviewed_at DATETIME COMMENT '审核时间',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (uploader_id) REFERENCES users(id),
    -- 首页排序维度（最新/最多播放/点赞最多/时长）需要索引，避免 ORDER BY 全表排序
    KEY idx_videos_created (created_at),
    KEY idx_videos_views (views),
    KEY idx_videos_likes (likes),
    KEY idx_videos_duration (duration),
    -- 待审核队列筛选
    KEY idx_videos_review (review_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 私信表
CREATE TABLE IF NOT EXISTS messages (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    is_read TINYINT DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (sender_id) REFERENCES users(id),
    FOREIGN KEY (receiver_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评论表
CREATE TABLE IF NOT EXISTS comments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    video_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    hidden_by_ban TINYINT DEFAULT 0 COMMENT '是否因作者被封禁而隐藏 0可见 1隐藏（解封后自动恢复）',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 弹幕表（第九章：弹幕系统）
CREATE TABLE IF NOT EXISTS danmaku (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    video_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    content VARCHAR(500) NOT NULL,
    time_offset INT NOT NULL COMMENT '弹幕在视频中的时间偏移（毫秒）',
    type VARCHAR(20) DEFAULT 'scroll' COMMENT '弹幕类型：scroll滚动/top顶部/bottom底部',
    color VARCHAR(20) DEFAULT '#ffffff' COMMENT '弹幕颜色，十六进制',
    hidden_by_ban TINYINT DEFAULT 0 COMMENT '是否因作者被封禁而隐藏 0可见 1隐藏（解封后自动恢复）',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id),
    KEY idx_danmaku_video (video_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第十章：点赞 / 收藏 / 关注 =====

-- 点赞表：记录用户对视频的点赞，唯一约束防重复点赞
CREATE TABLE IF NOT EXISTS video_likes (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    video_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_video_user (video_id, user_id),
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 收藏夹表：用户创建的收藏夹分组
CREATE TABLE IF NOT EXISTS collect_groups (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 收藏关系表：用户将视频收藏到某个收藏夹
CREATE TABLE IF NOT EXISTS video_collects (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    video_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    collect_group_id BIGINT NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_video_user_group (video_id, user_id, collect_group_id),
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (collect_group_id) REFERENCES collect_groups(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第十一章：分片上传 + 断点续传 =====
-- 上传任务表：跟踪每次分片上传的状态，支持断点续传与秒传
CREATE TABLE IF NOT EXISTS video_uploads (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    upload_id VARCHAR(64) NOT NULL UNIQUE COMMENT '上传唯一标识，init时生成并返回给前端',
    user_id BIGINT NOT NULL,
    file_md5 VARCHAR(64) NOT NULL COMMENT '文件MD5，用于秒传与校验',
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    chunk_size INT NOT NULL COMMENT '分片大小（字节）',
    total_chunks INT NOT NULL COMMENT '总分片数',
    title VARCHAR(200) NOT NULL,
    description TEXT,
    collection_id BIGINT COMMENT '上传时指定的所属合集ID（可空）',
    status VARCHAR(20) DEFAULT 'UPLOADING' COMMENT 'UPLOADING上传中/MERGED已合并',
    video_id BIGINT COMMENT '合并成功后指向videos.id，用于秒传',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (video_id) REFERENCES videos(id),
    KEY idx_upload_user_md5 (user_id, file_md5),
    KEY idx_upload_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 关注表：follower_id 关注 followee_id，唯一约束防重复关注
CREATE TABLE IF NOT EXISTS follows (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    follower_id BIGINT NOT NULL COMMENT '粉丝ID（关注发起方）',
    followee_id BIGINT NOT NULL COMMENT '被关注者ID',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_follower_followee (follower_id, followee_id),
    FOREIGN KEY (follower_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (followee_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 通知表：点赞/收藏/关注/评论等行为触发的通知，存库供离线后查看，在线时经 WebSocket 实时推送
CREATE TABLE IF NOT EXISTS notifications (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    receiver_id BIGINT NOT NULL COMMENT '接收者ID',
    actor_id BIGINT COMMENT '触发行为者ID（管理员操作可为空）',
    type VARCHAR(20) NOT NULL COMMENT 'like/collect/follow/comment/video_hidden',
    video_id BIGINT COMMENT '关联视频ID（follow/comment 之外可空）',
    content VARCHAR(255) COMMENT '通知摘要文本',
    is_read TINYINT DEFAULT 0 COMMENT '是否已读 0未读1已读',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (receiver_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (actor_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    KEY idx_notif_receiver (receiver_id, is_read),
    KEY idx_notif_receiver_created (receiver_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 迁移：notifications.actor_id 允许为空（管理员操作如视频下架无触发行为者）
SET @notif_actor_not_null = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications'
      AND COLUMN_NAME = 'actor_id' AND IS_NULLABLE = 'NO'
);
SET @notif_actor_ddl = IF(@notif_actor_not_null = 1,
    'ALTER TABLE notifications MODIFY COLUMN actor_id BIGINT COMMENT ''触发行为者ID（管理员操作可为空）''',
    'SELECT 1');
PREPARE notif_actor_stmt FROM @notif_actor_ddl;
EXECUTE notif_actor_stmt;
DEALLOCATE PREPARE notif_actor_stmt;

-- ===== 第十六章：视频合集（Collection）=====
-- 合集表：UP主自建合集，每个合集归属于一个UP主，对所有人公开可浏览
CREATE TABLE IF NOT EXISTS collections (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL COMMENT '合集拥有者（UP主）ID',
    name VARCHAR(100) NOT NULL COMMENT '合集名称',
    description TEXT COMMENT '合集描述',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 视频合集关系表：单归属（一个视频只属于一个合集）
CREATE TABLE IF NOT EXISTS video_collections (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    video_id BIGINT NOT NULL,
    collection_id BIGINT NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_video (video_id) COMMENT '单归属约束：一个视频只能出现在一个合集',
    KEY idx_collection (collection_id),
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE,
    FOREIGN KEY (collection_id) REFERENCES collections(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第二十四章：AI 智能搜索 =====
-- 视频向量表：不引入向量库，向量以 JSON 数组存 MySQL，查询时在 Java 里做点积
CREATE TABLE IF NOT EXISTS video_embeddings (
    video_id BIGINT PRIMARY KEY COMMENT '与 videos.id 一一对应',
    model VARCHAR(64) NOT NULL COMMENT '生成该向量的模型名',
    dim INT NOT NULL COMMENT '向量维度',
    vec TEXT NOT NULL COMMENT 'JSON 数组形式的 float 向量（已归一化为单位向量）',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (video_id) REFERENCES videos(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== 第二十六章：AI 审核辅助 =====
-- 审核规则库：规则正文参与向量检索，命中后注入 AI 提示词；AI 只提示，不改变审核状态
CREATE TABLE IF NOT EXISTS audit_rules (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(100) NOT NULL COMMENT '规则短名，如"标题与内容不符"',
    content TEXT NOT NULL COMMENT '规则正文（喂给模型的原话）',
    category VARCHAR(32) DEFAULT 'general' COMMENT '规则分类',
    enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否参与检索 0停用 1启用',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ===== ch27：视频标签体系（视频与标签多对多） =====
-- 标签归属视频，同一视频内唯一（uk_video_tags_video_name），sort_order 决定展示顺序
CREATE TABLE IF NOT EXISTS video_tags (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    video_id BIGINT NOT NULL COMMENT '视频 ID，与 videos.id 关联',
    name VARCHAR(50) NOT NULL COMMENT '标签名称（同一视频内唯一）',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序，同一视频内从 0 递增',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_video_tags_video_name (video_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 标签按名称查询（首页标签筛选/去重列表用）
CREATE INDEX IF NOT EXISTS idx_video_tags_name ON video_tags (name);

-- 迁移：video_tags 追加（schema.sql 里已用 CREATE TABLE IF NOT EXISTS；此处为存量库兜底，幂等）
-- 本文件每次启动都会执行（spring.sql.init.mode=always），因此必须幂等：
-- 先查 information_schema 再决定是否 ALTER，列已存在时执行 SELECT 1。
SET @videos_review_hint_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'videos'
      AND COLUMN_NAME = 'review_hint'
);
SET @videos_review_hint_ddl = IF(@videos_review_hint_exists = 0,
    'ALTER TABLE videos ADD COLUMN review_hint TEXT NULL COMMENT ''AI 审核提示（JSON，旁挂字段，不参与审核状态流转）''',
    'SELECT 1');
PREPARE videos_review_hint_stmt FROM @videos_review_hint_ddl;
EXECUTE videos_review_hint_stmt;
DEALLOCATE PREPARE videos_review_hint_stmt;

-- 迁移：video_uploads 追加"上传时选择的视频标签"列（ch27，幂等；与 VideoSchemaMigration 的 addColumnIfNotExists 互为兜底）
SET @video_upload_tags_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'video_uploads'
      AND COLUMN_NAME = 'tags'
);
SET @video_upload_tags_ddl = IF(@video_upload_tags_exists = 0,
    'ALTER TABLE video_uploads ADD COLUMN tags TEXT NULL COMMENT ''上传时选择的视频标签（逗号分隔）''',
    'SELECT 1');
PREPARE video_upload_tags_stmt FROM @video_upload_tags_ddl;
EXECUTE video_upload_tags_stmt;
DEALLOCATE PREPARE video_upload_tags_stmt;

-- 迁移：ch29 私密视频 —— videos / video_uploads 追加 visibility 列（幂等；与 VideoSchemaMigration 的 addColumnIfNotExists 互为兜底）
-- videos 带 DB 默认值 PUBLIC；video_uploads 无 DB 默认值（由 Java 写入时兜底），存量行由迁移回填为 PUBLIC
SET @videos_visibility_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'videos'
      AND COLUMN_NAME = 'visibility'
);
SET @videos_visibility_ddl = IF(@videos_visibility_exists = 0,
    'ALTER TABLE videos ADD COLUMN visibility VARCHAR(16) NOT NULL DEFAULT ''PUBLIC'' COMMENT ''可见性 PUBLIC公开 PRIVATE仅作者可见''',
    'SELECT 1');
PREPARE videos_visibility_stmt FROM @videos_visibility_ddl;
EXECUTE videos_visibility_stmt;
DEALLOCATE PREPARE videos_visibility_stmt;

SET @video_upload_visibility_exists = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'video_uploads'
      AND COLUMN_NAME = 'visibility'
);
SET @video_upload_visibility_ddl = IF(@video_upload_visibility_exists = 0,
    'ALTER TABLE video_uploads ADD COLUMN visibility VARCHAR(16) NOT NULL COMMENT ''可见性 PUBLIC公开 PRIVATE仅作者可见（合并成视频时写入 videos）''',
    'SELECT 1');
PREPARE video_upload_visibility_stmt FROM @video_upload_visibility_ddl;
EXECUTE video_upload_visibility_stmt;
DEALLOCATE PREPARE video_upload_visibility_stmt;

-- ===== ch28：AI 设置（app_config 键值配置表） =====
-- 管理端 AI 设置页的持久化配置；is_secret=1 表示 config_value 为 AES-GCM 密文（见 SecretCipher）
CREATE TABLE IF NOT EXISTS app_config (
    config_key VARCHAR(100) PRIMARY KEY,
    config_value TEXT NOT NULL,
    is_secret TINYINT NOT NULL DEFAULT 0,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    updated_by VARCHAR(50) NOT NULL DEFAULT 'admin'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
