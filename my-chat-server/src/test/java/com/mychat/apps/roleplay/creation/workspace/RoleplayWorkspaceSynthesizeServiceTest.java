package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.config.ChatClientRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** L2/L3：角色卡清洗与必填校验、世界书清洗、Reviewer 输出解析。 */
class RoleplayWorkspaceSynthesizeServiceTest {

    private StructuredOutputRepairService repairService;
    private RoleplayWorkspaceSynthesizeService service;

    @BeforeEach
    void setUp() {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{}");
        repairService = mock(StructuredOutputRepairService.class);
        RoleplayWorkspaceProperties properties = new RoleplayWorkspaceProperties();
        properties.setMaxLorebookEntries(2);
        service = new RoleplayWorkspaceSynthesizeService(client, mock(ChatClientRegistry.class),
                repairService, properties);
    }

    private RoleplayCardRequest card(String firstMessage) {
        return new RoleplayCardRequest("菜月昴 ".repeat(50), "简介".repeat(200), "人设".repeat(3000),
                "性格".repeat(500), "场景".repeat(500), firstMessage, "对话", "系统",
                List.of("异世界", "异世界", "  ", "标签".repeat(20)), null, null);
    }

    @Test
    void shouldSanitizeCardAndKeepRequiredFields() {
        when(repairService.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceSynthesisPayload.CardResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.CardResult(card("开场白"), List.of(
                        new RoleplayWorkspaceSynthesisPayload.SourceRef("firstMessage", "原文", "chapter010"))));

        RoleplayWorkspaceSynthesisPayload.CardResult result = service.generateCard("{}", "菜月昴", "补充");

        assertThat(result.card().name()).hasSize(100);
        assertThat(result.card().description()).hasSize(4000);
        assertThat(result.card().personality()).hasSize(1000);
        assertThat(result.card().firstMessage()).isEqualTo("开场白");
        assertThat(result.card().tags()).hasSize(2);
        assertThat(result.sources()).hasSize(1);
    }

    @Test
    void shouldRejectCardMissingRequiredField() {
        when(repairService.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceSynthesisPayload.CardResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.CardResult(card(""), List.of()));

        assertThatThrownBy(() -> service.generateCard("{}", "菜月昴", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("缺少名称、人设或开场白");
    }

    @Test
    void shouldSanitizeLorebookEntriesAndArcSummaries() {
        when(repairService.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceSynthesisPayload.LorebookResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.LorebookResult(
                        List.of(new RoleplayWorkspaceSynthesisPayload.ArcSummary("chapter010", "摘要",
                                "状态", List.of("不知道雷姆", " "))),
                        List.of(new RoleplayWorkspacePayload.LorebookEntry(List.of("徽章", "徽章", " "),
                                        "徽章是王都篇关键物品。", 5000, "BEFORE_ROLE", true, "chapter010",
                                        List.of("chapter010#0", " ")),
                                new RoleplayWorkspacePayload.LorebookEntry(List.of("   "), "无效", 100,
                                        "AFTER_ROLE", true, "ALL", List.of()),
                                new RoleplayWorkspacePayload.LorebookEntry(List.of("雷姆"), "雷姆是女仆。",
                                        100, "AFTER_ROLE", false, "chapter020", List.of()))));

        RoleplayWorkspaceSynthesisPayload.LorebookResult result = service.generateLorebook(
                "[]", List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                        List.of("chapter010"), "", "", List.of(), 10)), "菜月昴");

        assertThat(result.lorebookEntries()).hasSize(2);
        assertThat(result.lorebookEntries().get(0).keys()).containsExactly("徽章");
        assertThat(result.lorebookEntries().get(0).priority()).isEqualTo(1000);
        assertThat(result.lorebookEntries().get(1).enabled()).isFalse();
        assertThat(result.arcSummaries()).hasSize(1);
        assertThat(result.arcSummaries().get(0).knowledgeBoundary()).containsExactly("不知道雷姆");
    }

    @Test
    void shouldReturnReviewIssues() {
        when(repairService.parseOrRepair(eq("{}"), eq(RoleplayWorkspaceSynthesisPayload.ReviewResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.ReviewResult(List.of(
                        new RoleplayWorkspacePayload.ReviewIssue("WARN", "card", "存在剧透风险", List.of(), "修改"))));
        RoleplayWorkspacePayload draft = new RoleplayWorkspacePayload(
                card("开场白"), List.of(), List.of(), "chapter010", "菜月昴", List.of(), null, null);

        List<RoleplayWorkspacePayload.ReviewIssue> issues = service.review(draft, "{}");

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).severity()).isEqualTo("WARN");
    }
}
