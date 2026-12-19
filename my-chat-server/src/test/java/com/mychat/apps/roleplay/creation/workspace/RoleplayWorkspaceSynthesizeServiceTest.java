package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** L2/L3：角色卡清洗与必填校验、总览/分批世界书清洗、Reviewer 输出解析。 */
class RoleplayWorkspaceSynthesizeServiceTest {

    private RoleplayWorkspaceStructuredClient structured;
    private RoleplayWorkspaceSynthesizeService service;

    @BeforeEach
    void setUp() {
        structured = mock(RoleplayWorkspaceStructuredClient.class);
        service = new RoleplayWorkspaceSynthesizeService(structured);
    }

    private RoleplayCardRequest card(String firstMessage) {
        return new RoleplayCardRequest("菜月昴 ".repeat(50), "简介".repeat(200), "人设".repeat(3000),
                "性格".repeat(500), "场景".repeat(500), firstMessage, "对话", "系统",
                List.of("异世界", "异世界", "  ", "标签".repeat(20)), null, null);
    }

    private RoleplayWorkspacePayload.LorebookEntry entry(List<String> keys, String content, String arc) {
        return new RoleplayWorkspacePayload.LorebookEntry(
                keys, content, 100, "AFTER_ROLE", true, arc, List.of("chapter010#0"));
    }

    @Test
    void shouldSanitizeCardAndKeepRequiredFields() {
        when(structured.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REDUCE), anyString(),
                anyString(), eq(RoleplayWorkspaceSynthesisPayload.CardResult.class), anyString()))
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
        when(structured.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REDUCE), anyString(),
                anyString(), eq(RoleplayWorkspaceSynthesisPayload.CardResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.CardResult(card(""), List.of()));

        assertThatThrownBy(() -> service.generateCard("{}", "菜月昴", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("缺少名称、人设或开场白");
    }

    @Test
    void shouldGenerateOverviewWithOnlyAllEntries() {
        when(structured.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REDUCE), anyString(),
                anyString(), eq(RoleplayWorkspaceSynthesisPayload.OverviewResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.OverviewResult(
                        List.of(new RoleplayWorkspaceSynthesisPayload.ArcSummary("chapter010", "摘要",
                                "状态", List.of("不知道雷姆", " "))),
                        List.of(entry(List.of("徽章", "徽章", " "), "徽章是王都篇关键物品。", "ALL"),
                                entry(List.of("雷姆"), "雷姆是女仆。", "chapter020"))));

        RoleplayWorkspaceSynthesisPayload.OverviewResult result = service.generateOverview(
                "[]", List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                        List.of("chapter010"), "", "", List.of(), 10)), "菜月昴");

        assertThat(result.arcSummaries()).hasSize(1);
        assertThat(result.arcSummaries().get(0).knowledgeBoundary()).containsExactly("不知道雷姆");
        assertThat(result.lorebookEntries()).hasSize(1);
        assertThat(result.lorebookEntries().get(0).arc()).isEqualTo("ALL");
    }

    @Test
    void shouldGenerateBatchEntriesOnlyForAllowedArcs() {
        when(structured.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REDUCE), anyString(),
                anyString(), eq(RoleplayWorkspaceSynthesisPayload.LorebookBatchResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.LorebookBatchResult(List.of(
                        entry(List.of("雷姆"), "雷姆是女仆。", "chapter020"),
                        entry(List.of("徽章"), "跨批条目。", "chapter010"),
                        entry(List.of("空空"), "无来源。", "ALL"))));

        RoleplayWorkspaceSynthesisPayload.LorebookBatchResult result = service.generateLorebookBatch(
                "[]", List.of(new RoleplayWorkspacePayload.ArcView("chapter020", "第二章", 1,
                        List.of("chapter020"), "", "", List.of(), 10)), "菜月昴");

        assertThat(result.lorebookEntries()).hasSize(1);
        assertThat(result.lorebookEntries().get(0).arc()).isEqualTo("chapter020");
    }

    @Test
    void shouldReturnReviewIssues() {
        when(structured.callAndParse(eq(RoleplayWorkspaceStructuredClient.ROLE_REVIEW), anyString(),
                anyString(), eq(RoleplayWorkspaceSynthesisPayload.ReviewResult.class), anyString()))
                .thenReturn(new RoleplayWorkspaceSynthesisPayload.ReviewResult(List.of(
                        new RoleplayWorkspacePayload.ReviewIssue("WARN", "card", "存在剧透风险", List.of(), "修改"))));
        RoleplayWorkspacePayload draft = new RoleplayWorkspacePayload(
                card("开场白"), List.of(), List.of(), "chapter010", "菜月昴", List.of(), null, null);

        List<RoleplayWorkspacePayload.ReviewIssue> issues = service.review(draft, "{}");

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).severity()).isEqualTo("WARN");
    }
}
