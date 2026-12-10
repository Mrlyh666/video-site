package com.videosite.common;

/**
 * 视频审核状态常量。
 * <p>
 * 预审核流程：上传 → PENDING（待审核，仅作者可见）→ 管理员 APPROVED（通过，公开）
 * 或 REJECTED（驳回，附原因）。存量视频在迁移时统一回填为 APPROVED。
 */
public final class ReviewStatus {

    /** 待审核：仅作者和管理员可见，不进入任何公开列表。 */
    public static final String PENDING = "PENDING";

    /** 审核通过：正常公开。 */
    public static final String APPROVED = "APPROVED";

    /** 审核驳回：仅作者和管理员可见，附驳回原因。 */
    public static final String REJECTED = "REJECTED";

    private ReviewStatus() {
    }

    /**
     * 是否处于可公开状态。
     * <p>
     * NULL 视为已通过：迁移前的历史数据没有这个字段，代码对 NULL 保持宽容，
     * 避免上线瞬间把历史视频判成不可见。
     */
    public static boolean isPublic(String status) {
        return status == null || APPROVED.equals(status);
    }

    /** 白名单校验：接口传入的状态只允许这三种，防止任意字符串进 SQL。 */
    public static boolean isValid(String status) {
        return PENDING.equals(status) || APPROVED.equals(status) || REJECTED.equals(status);
    }
}