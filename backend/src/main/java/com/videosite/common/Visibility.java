package com.videosite.common;

/**
 * 视频可见性常量（ch29：私密视频）。
 * <p>
 * 与审核状态正交：审核状态管"内容能不能公开"，可见性管"作不公开给所有人看"。
 * 完整公开谓词：is_deleted=0 && is_hidden=0 && review_status='APPROVED' && visibility='PUBLIC'。
 */
public final class Visibility {

    /** 公开：所有人可见（存量数据迁移时统一回填为 PUBLIC）。 */
    public static final String PUBLIC = "PUBLIC";

    /** 私密：仅作者本人可见，不进入任何公开列表。 */
    public static final String PRIVATE = "PRIVATE";

    private Visibility() {
    }

    /** 白名单校验：接口传入的可见性只允许这两种，防止任意字符串进 SQL。 */
    public static boolean isValid(String visibility) {
        return PUBLIC.equals(visibility) || PRIVATE.equals(visibility);
    }
}
