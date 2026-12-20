package com.mychat.apps.roleplay.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.context.ContextAssembler;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;
import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeResult;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeService;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookMatchResult;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookMatcher;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayConversationMode;
import com.mychat.apps.roleplay.evaluation.RoleplayGrowthArchiveService;
import com.mychat.apps.roleplay.entity.vo.RoleplayGrowthArchiveVO;
import com.mychat.common.ChatCitation;
import com.mychat.common.ChatStreamEvent;
import com.mychat.service.agent.context.MainChatContextAssembler;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.knowledge.api.RetrievalHit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 上下文装配：世界书/知识库命中注入与引用事件；无命中不注入。 */
class RoleplayContextAssemblerKnowledgeTest {

    private RoleplaySessionService sessionService;
    private RoleplayKnowledgeService knowledgeService;
    private RoleplayLorebookMatcher lorebookMatcher;
    private RoleplayEventService eventService;
    private RoleplayGrowthArchiveService growthArchiveService;
    private RoleplayContextAssembler assembler;

    @BeforeEach
    void setUp() {
        sessionService = mock(RoleplaySessionService.class);
        knowledgeService = mock(RoleplayKnowledgeService.class);
        lorebookMatcher = mock(RoleplayLorebookMatcher.class);
        eventService = mock(RoleplayEventService.class);
        growthArchiveService = mock(RoleplayGrowthArchiveService.class);
        ContextAssembler lowLevel = new DefaultContextAssembler();
        assembler = new RoleplayContextAssembler(
                lowLevel, sessionService, knowledgeService, lorebookMatcher, eventService,
                growthArchiveService,
                new ObjectMapper());
        when(sessionService.require("s1")).thenReturn(session());
        when(lorebookMatcher.match(eq("c1"), eq("ALL"), anyString())).thenReturn(RoleplayLorebookMatchResult.empty());
        when(knowledgeService.retrieve(anyString(), anyString(), anyString(), eq("ALL")))
                .thenReturn(RoleplayKnowledgeResult.empty());
    }

    /** 命中时注入 world.knowledge 并发出 roleplay_knowledge step 引用事件。 */
    @Test
    void shouldInjectKnowledgeAndEmitCitations() {
        when(knowledgeService.retrieve("s1", "c1", "月刃是谁的？", "ALL")).thenReturn(result());
        ChatTurnContext ctx = turn("月刃是谁的？");

        MainChatContextAssembler.Assembly assembly = assembler.assemble(ctx);

        assertThat(assembly.runContext().scenarioId()).isEqualTo(AgentScenarioId.ROLEPLAY);
        assertThat(assembly.bundle().first("world.knowledge")).isNotNull();
        assertThat(assembly.renderedPrompt())
                .contains("【world.knowledge】")
                .contains("月刃是沈照的旧剑")
                .contains("世界知识");
        ChatStreamEvent step = ctx.getAccumulated().stream()
                .filter(event -> "step".equals(event.type())
                        && "roleplay_knowledge".equals(event.name()))
                .findFirst().orElse(null);
        assertThat(step).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> args = (Map<String, Object>) step.args();
        assertThat((List<?>) args.get("citations")).hasSize(1);
    }

    /** 无命中时不加块、不发引用事件，原有角色上下文仍可装配。 */
    @Test
    void shouldNotInjectWhenNoHits() {
        when(knowledgeService.retrieve("s1", "c1", "今天天气不错", "ALL")).thenReturn(RoleplayKnowledgeResult.empty());
        ChatTurnContext ctx = turn("今天天气不错");

        MainChatContextAssembler.Assembly assembly = assembler.assemble(ctx);

        assertThat(assembly.bundle().first("world.knowledge")).isNull();
        assertThat(assembly.renderedPrompt()).doesNotContain("【world.knowledge】");
        assertThat(ctx.getAccumulated().stream()
                .noneMatch(event -> "roleplay_knowledge".equals(event.name()))).isTrue();
        assertThat(assembly.renderedPrompt()).contains("【system.role】");
    }

    /** 世界书命中时按位置注入 world.lore.*，并写 LORE_TRIGGERED。 */
    @Test
    void shouldInjectLorebookAndRecordEvent() {
        RoleplayLorebookEntryVO before = lore("l1", List.of("黑潮教团"), "黑潮教团在旧港区活动。", "BEFORE_ROLE");
        RoleplayLorebookEntryVO after = lore("l2", List.of("月刃"), "月刃是沈照的旧剑。", "AFTER_ROLE");
        when(lorebookMatcher.match(eq("c1"), eq("ALL"), anyString()))
                .thenReturn(new RoleplayLorebookMatchResult(List.of(before), List.of(after)));

        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("月刃和黑潮教团"));

        assertThat(assembly.bundle().first("world.lore.before")).isNotNull();
        assertThat(assembly.bundle().first("world.lore.after")).isNotNull();
        assertThat(assembly.renderedPrompt())
                .contains("【world.lore.before】")
                .contains("黑潮教团在旧港区活动")
                .contains("【world.lore.after】")
                .contains("月刃是沈照的旧剑");
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.LORE_TRIGGERED),
                isNull(), anyMap());
    }

    /** 系统提示包含知识边界约束：禁止用预训练记忆补全未提供剧情，避免跨篇章知识泄漏。 */
    @Test
    void shouldIncludeKnowledgeBoundaryInstruction() {
        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("今天天气不错"));

        assertThat(assembly.renderedPrompt())
                .contains("【system.knowledge_boundary】")
                .contains("【知识边界｜必须遵守】")
                .contains("预训练知识")
                .contains("不要猜测、不要编造");
    }

    /** 世界书只扫描当前用户输入：历史消息里的关键词不会在无关当前输入时再次触发。 */
    @Test
    void shouldScanOnlyCurrentPromptForLorebook() {
        when(sessionService.messages("s1")).thenReturn(List.of(
                new com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO(0, "user", "徽章是谁偷走的？"),
                new com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO(1, "assistant", "是菲鲁特。")));

        assembler.assemble(turn("今天天气怎么样？"));

        org.mockito.ArgumentCaptor<String> scan = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(lorebookMatcher).match(eq("c1"), eq("ALL"), scan.capture());
        assertThat(scan.getValue()).isEqualTo("今天天气怎么样？");
        assertThat(scan.getValue()).doesNotContain("徽章").doesNotContain("菲鲁特");
    }

    /** 会话 storyArc 透传到世界书匹配与知识检索，并写入 LORE_TRIGGERED.arc。 */
    @Test
    void shouldUseSessionStoryArcForLoreAndKnowledge() {
        RoleplayLorebookEntryVO arc1 = new RoleplayLorebookEntryVO(
                "l1", "c1", List.of("徽章"), "第一章设定", 100, "AFTER_ROLE", true, "chapter010", null, null);
        when(sessionService.require("s1")).thenReturn(session("chapter010"));
        when(lorebookMatcher.match("c1", "chapter010", "徽章在哪？"))
                .thenReturn(new RoleplayLorebookMatchResult(List.of(), List.of(arc1)));
        when(knowledgeService.retrieve("s1", "c1", "徽章在哪？", "chapter010"))
                .thenReturn(RoleplayKnowledgeResult.empty());

        assembler.assemble(turn("徽章在哪？"));

        verify(lorebookMatcher).match("c1", "chapter010", "徽章在哪？");
        verify(knowledgeService).retrieve("s1", "c1", "徽章在哪？", "chapter010");
        org.mockito.ArgumentCaptor<Map<String, Object>> payload =
                org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(eventService).record(eq("s1"), eq(RoleplayEventService.LORE_TRIGGERED),
                isNull(), payload.capture());
        assertThat(payload.getValue()).containsEntry("arc", "chapter010");
        assertThat(payload.getValue().toString()).contains("chapter010");
    }

    /** 剧情模式：注入场景、用户身份，{{user}} 替换为身份称呼，知识边界保持严格。 */
    @Test
    void shouldInjectScenarioAndUserPersonaInStoryMode() {
        RoleplaySession story = session("ALL");
        story.setConversationMode(RoleplayConversationMode.STORY);
        story.setCardSnapshot("""
                {"spec":"mychat_card_v1","data":{"name":"林小满","description":"高二学生。",
                "personality":"嘴硬心软","scenario":"放学后的教室，窗外下雨。",
                "first_mes":"你来了。","mes_example":"{{user}}：你好。\\n{{char}}：嗯。"}}
                """);
        when(sessionService.require("s1")).thenReturn(story);
        when(sessionService.conversationMode(story)).thenReturn(RoleplayConversationMode.STORY);
        when(sessionService.userPersona(story)).thenReturn(
                new RoleplayUserPersona("小林", "转学生", "同桌", "刚转来这所学校", "短发"));

        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("你好"));

        assertThat(assembly.renderedPrompt())
                .contains("【system.user_persona】")
                .contains("小林")
                .contains("转学生")
                .contains("放学后的教室")
                .contains("【知识边界｜必须遵守】")
                .contains("预训练知识")
                .doesNotContain("{{user}}")
                .doesNotContain("自由陪伴模式");
    }

    /** 自由陪伴模式：不注入场景/身份/开场白，注入陪伴与少量动作描写约束，知识边界放宽日常话题。 */
    @Test
    void shouldBuildCompanionPromptWithoutScenarioOrPersona() {
        RoleplaySession companion = session("ALL");
        companion.setConversationMode(RoleplayConversationMode.COMPANION);
        companion.setCardSnapshot("""
                {"spec":"mychat_card_v1","data":{"name":"林小满","description":"高二学生。",
                "personality":"嘴硬心软","scenario":"不该注入的舞台场景","first_mes":"不该有的开场白"}}
                """);
        when(sessionService.require("s1")).thenReturn(companion);
        when(sessionService.conversationMode(companion)).thenReturn(RoleplayConversationMode.COMPANION);

        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("今天有点累"));

        assertThat(assembly.renderedPrompt())
                .contains("【system.companion】")
                .contains("自由陪伴模式")
                .contains("动作与少量动作/神态描写")
                .contains("system.bubble_format")
                .contains("按空行拆成多个聊天气泡")
                .contains("日常陪伴交流")
                .doesNotContain("不该注入的舞台场景")
                .doesNotContain("system.user_persona")
                .doesNotContain("不该有的开场白");
    }

    /** 成长档案只注入同角色同模式改进建议，不含评分/证据；无档案时不注入。 */
    @Test
    void shouldInjectGrowthArchiveSuggestionsOnly() {
        when(sessionService.require("s1")).thenReturn(session("ALL"));
        when(sessionService.conversationMode(any(RoleplaySession.class)))
                .thenReturn(RoleplayConversationMode.STORY);
        when(growthArchiveService.latestForPrompt("c1", "STORY")).thenReturn(List.of(
                new RoleplayGrowthArchiveVO.Entry("g1", "s0", "e1", "STORY", "总评",
                        List.of("谈死亡轮回时更含糊"), List.of("WEAK_EVIDENCE"), null)));

        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("你好"));

        assertThat(assembly.renderedPrompt())
                .contains("system.growth_archive")
                .contains("谈死亡轮回时更含糊")
                .doesNotContain("WEAK_EVIDENCE")
                .doesNotContain("4.75");
        verify(growthArchiveService).latestForPrompt("c1", "STORY");
    }

    /** 自由陪伴可选人设：填了人设就注入 system.user_persona 并替换 {{user}}，但仍不注入场景。 */
    @Test
    void shouldInjectOptionalPersonaInCompanionMode() {
        RoleplaySession companion = session("ALL");
        companion.setConversationMode(RoleplayConversationMode.COMPANION);
        companion.setCardSnapshot("""
                {"spec":"mychat_card_v1","data":{"name":"林小满","description":"高二学生。",
                "personality":"嘴硬心软","scenario":"不该注入的舞台场景",
                "mes_example":"{{user}}：你好。\\n{{char}}：嗯。"}}
                """);
        when(sessionService.require("s1")).thenReturn(companion);
        when(sessionService.conversationMode(companion)).thenReturn(RoleplayConversationMode.COMPANION);
        when(sessionService.userPersona(companion)).thenReturn(
                new RoleplayUserPersona("阿明", null, null, "住在附近", null));

        MainChatContextAssembler.Assembly assembly = assembler.assemble(turn("今天有点累"));

        assertThat(assembly.renderedPrompt())
                .contains("【system.companion】")
                .contains("【system.user_persona】")
                .contains("阿明")
                .contains("住在附近")
                .doesNotContain("不该注入的舞台场景")
                .doesNotContain("{{user}}");
    }

    /** 世界书条目。 */
    private RoleplayLorebookEntryVO lore(String id, List<String> keys, String content, String position) {
        return new RoleplayLorebookEntryVO(id, "c1", keys, content, 100, position, true, null, null);
    }

    /** 最小会话快照。 */
    private RoleplaySession session() {
        return session(null);
    }

    /** 带 storyArc 的最小会话快照。 */
    private RoleplaySession session(String storyArc) {
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setCharacterId("c1");
        session.setStoryArc(storyArc);
        session.setCardSnapshot("""
                {"spec":"mychat_card_v1","data":{"name":"林小满","description":"高二学生。","first_mes":"你来了。"}}
                """);
        return session;
    }

    /** 最小回合。 */
    private ChatTurnContext turn(String prompt) {
        ChatTurnContext ctx = ChatTurnContext.openFor(
                AgentScenarioId.ROLEPLAY, prompt, prompt, prompt, "s1", null, false, null);
        ctx.setDialogueHistory("【近期对话原文】\n用户：你好");
        return ctx;
    }

    /** 命中结果。 */
    private RoleplayKnowledgeResult result() {
        RetrievalHit hit = new RetrievalHit();
        hit.setKbId("kb1");
        hit.setDocumentId("doc1");
        hit.setChunkId("chunk-1");
        hit.setFilename("同学设定集");
        hit.setText("月刃是沈照的旧剑。");
        hit.setScore(0.9);
        hit.setKind(RetrievalHit.KIND_CHUNK);
        ChatCitation citation = new ChatCitation();
        citation.setKbId("kb1");
        citation.setDocumentId("doc1");
        citation.setChunkId("chunk-1");
        citation.setFilename("同学设定集");
        citation.setText("月刃是沈照的旧剑。");
        citation.setScore(0.9);
        citation.setKind(RetrievalHit.KIND_CHUNK);
        return new RoleplayKnowledgeResult(
                RoleplayKnowledgeService.KNOWLEDGE_HEADER + "【检索片段】\n来源：同学设定集\n月刃是沈照的旧剑。",
                List.of(citation), List.of(hit), 0, false);
    }
}
