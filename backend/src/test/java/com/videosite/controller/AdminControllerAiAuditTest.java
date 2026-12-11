package com.videosite.controller;

import com.videosite.common.GlobalExceptionHandler;
import com.videosite.service.AdminService;
import com.videosite.service.AuditRuleService;
import com.videosite.service.PreviewTicketService;
import com.videosite.service.ai.AiAuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第二十六章：管理端「重新分析」接口。
 * <p>
 * 用 standalone MockMvc 验证路由与 JSON 形状（不起 Spring 上下文）。
 * 管理员权限由 SecurityConfig 的 {@code /api/admin/** -> hasRole("ADMIN")} 统一兜底，不在本测试内。
 */
@ExtendWith(MockitoExtension.class)
class AdminControllerAiAuditTest {

    @Mock
    private AdminService adminService;

    @Mock
    private PreviewTicketService previewTicketService;

    @Mock
    private AuditRuleService auditRuleService;

    @Mock
    private AiAuditService aiAuditService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AdminController controller = new AdminController(
                adminService, previewTicketService, auditRuleService, aiAuditService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/admin/videos/{id}/ai-audit 返回最新提示")
    void test_rerunAiAudit_returnsLatestHint() throws Exception {
        AiAuditService.AuditHint hint = new AiAuditService.AuditHint(
                "low", "通过", List.of(), List.of(), "hash", "1:1:2026-12-12T00:00", "test-model",
                "2026-12-12T00:00:01", 12L, false, null);
        when(aiAuditService.rerun(5L)).thenReturn(hint);

        mockMvc.perform(post("/api/admin/videos/5/ai-audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.riskLevel").value("low"))
                .andExpect(jsonPath("$.data.suggestion").value("通过"))
                .andExpect(jsonPath("$.data.degraded").value(false));
    }

    @Test
    @DisplayName("POST /api/admin/videos/{id}/ai-audit 视频不存在返回业务错误 code=500")
    void test_rerunAiAudit_missingVideoReturnsBusinessError() throws Exception {
        when(aiAuditService.rerun(9L)).thenThrow(new IllegalArgumentException("视频不存在"));

        // 项目惯例（docs/api.md 错误约定 + 既有 GET /api/videos/{id}）：
        // 业务错误走 GlobalExceptionHandler → HTTP 200 + code=500 + message，不是 HTTP 404。
        mockMvc.perform(post("/api/admin/videos/9/ai-audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("视频不存在"));
    }
}
