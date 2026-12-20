package com.mychat.apps.roleplay.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionStartRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;
import com.mychat.apps.roleplay.entity.po.RoleplayCharacter;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.mapper.RoleplaySessionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 会话篇章：创建冻结角色当前篇章、会话内覆盖、ENDED 拒绝。 */
class RoleplaySessionServiceTest {

    private RoleplaySessionMapper mapper;
    private RoleplayCharacterService characterService;
    private RoleplayEventService eventService;
    private RoleplaySessionService service;
    private SessionService memorySessionService;
    private RoleplaySession inserted;

    @BeforeEach
    void setUp() {
        mapper = mock(RoleplaySessionMapper.class);
        characterService = mock(RoleplayCharacterService.class);
        eventService = mock(RoleplayEventService.class);
        memorySessionService = mock(SessionService.class);
        service = new RoleplaySessionService(
                mapper, characterService, eventService, memorySessionService, new ObjectMapper());
        when(mapper.insert(any(RoleplaySession.class))).thenAnswer(invocation -> {
            inserted = invocation.getArgument(0);
            return 1;
        });
        when(mapper.selectById(any())).thenAnswer(invocation -> inserted);
        when(characterService.name(any())).thenReturn("测试角色");
        when(characterService.detail(any())).thenReturn(null);
    }

    /** 创建会话时把角色 current_arc 冻结为 story_arc；之后角色变更不影响该会话。 */
    @Test
    void shouldFreezeCharacterArcOnSessionStart() {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId("c1");
        character.setName("测试角色");
        character.setCardJson("{\"data\":{\"name\":\"测试角色\"}}");
        character.setCurrentArc("chapter010");
        when(characterService.require("c1")).thenReturn(character);
        when(mapper.selectCount(any())).thenReturn(0L);

        service.start("c1");

        assertThat(inserted).isNotNull();
        assertThat(inserted.getStoryArc()).isEqualTo("chapter010");
        verify(eventService).record(any(), any(), any(), any());
    }

    /** 剧情模式必须填写用户身份；缺失时直接拒绝，不落库。 */
    @Test
    void shouldRequirePersonaInStoryMode() {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId("c1");
        character.setName("测试角色");
        character.setCardJson("{\"data\":{\"name\":\"测试角色\",\"first_mes\":\"开场白\"}}");
        when(characterService.require("c1")).thenReturn(character);

        assertThatThrownBy(() -> service.start("c1",
                new RoleplaySessionStartRequest(RoleplayConversationMode.STORY, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("你的身份");
        verify(mapper, never()).insert(any(RoleplaySession.class));
    }

    /** 剧情模式：保存身份、写开场白并追加 assistant 开场消息。 */
    @Test
    void shouldCreateStorySessionWithPersonaAndOpening() {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId("c1");
        character.setName("测试角色");
        character.setCardJson("{\"data\":{\"name\":\"测试角色\",\"first_mes\":\"开场白\"}}");
        character.setCurrentArc("chapter010");
        when(characterService.require("c1")).thenReturn(character);
        when(mapper.selectCount(any())).thenReturn(0L);
        RoleplayUserPersona persona = new RoleplayUserPersona(
                " 旅行者 ", " 被救的路人 ", " 陌生人 ", " 刚穿越到王都 ", " 黑短发 ");

        service.start("c1", new RoleplaySessionStartRequest(RoleplayConversationMode.STORY, persona));

        assertThat(inserted.getConversationMode()).isEqualTo(RoleplayConversationMode.STORY);
        assertThat(inserted.getOpeningMessage()).isEqualTo("开场白");
        assertThat(inserted.getUserPersona()).contains("旅行者").contains("被救的路人");
        verify(memorySessionService).findOrCreate(any());
        verify(memorySessionService).appendMessage(any(), any());
        verify(eventService).record(any(), any(), any(), any());
    }

    /** 自由陪伴模式：忽略身份、无开场白、不追加 assistant 开场消息，只初始化空会话记忆。 */
    @Test
    void shouldCreateCompanionSessionWithoutOpeningOrAssistantMessage() {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId("c1");
        character.setName("测试角色");
        character.setCardJson("{\"data\":{\"name\":\"测试角色\",\"first_mes\":\"不该出现的开场白\"}}");
        when(characterService.require("c1")).thenReturn(character);
        when(mapper.selectCount(any())).thenReturn(0L);

        service.start("c1", new RoleplaySessionStartRequest(RoleplayConversationMode.COMPANION, null));

        assertThat(inserted.getConversationMode()).isEqualTo(RoleplayConversationMode.COMPANION);
        assertThat(inserted.getOpeningMessage()).isEmpty();
        assertThat(inserted.getUserPersona()).isNull();
        verify(memorySessionService).findOrCreate(any());
        verify(memorySessionService, never()).appendMessage(any(), any());
    }

    /** 自由陪伴模式可选填用户人设：填写后持久化，不再被忽略。 */
    @Test
    void shouldPersistOptionalPersonaInCompanionMode() {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId("c1");
        character.setName("测试角色");
        character.setCardJson("{\"data\":{\"name\":\"测试角色\",\"first_mes\":\"开场白\"}}");
        when(characterService.require("c1")).thenReturn(character);
        when(mapper.selectCount(any())).thenReturn(0L);

        service.start("c1", new RoleplaySessionStartRequest(RoleplayConversationMode.COMPANION,
                new RoleplayUserPersona("旅行者", null, null, "刚来到王都", null)));

        assertThat(inserted.getConversationMode()).isEqualTo(RoleplayConversationMode.COMPANION);
        assertThat(inserted.getOpeningMessage()).isEmpty();
        assertThat(inserted.getUserPersona()).contains("旅行者").contains("刚来到王都");
        verify(memorySessionService, never()).appendMessage(any(), any());
    }

    /** 会话内可覆盖有效篇章；空值归一 ALL；非法值拒绝。 */
    @Test
    void shouldUpdateStoryArcOnlyForActiveSession() {
        RoleplaySession active = session("ACTIVE", "chapter010");
        when(mapper.selectById("s1")).thenReturn(active);
        when(mapper.updateById(any(RoleplaySession.class))).thenReturn(1);

        assertThat(service.storyArc("s1")).isEqualTo("chapter010");
        assertThat(service.updateStoryArc("s1", " chapter020 ")).isEqualTo("chapter020");
        assertThat(active.getStoryArc()).isEqualTo("chapter020");
        assertThat(service.updateStoryArc("s1", null)).isEqualTo("ALL");
        assertThatThrownBy(() -> service.updateStoryArc("s1", "bad arc!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("篇章标识");
    }

    /** ENDED 会话不允许再切篇章；null 旧值读取为 ALL。 */
    @Test
    void shouldRejectEndedSessionArcUpdate() {
        RoleplaySession ended = session("ENDED", null);
        when(mapper.selectById("s2")).thenReturn(ended);

        assertThat(service.storyArc("s2")).isEqualTo("ALL");
        assertThatThrownBy(() -> service.updateStoryArc("s2", "chapter020"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("会话已结束");
    }

    /** 角色主动结束：写入 endedBy/endReason/endSummary，仅 ACTIVE 生效一次。 */
    @Test
    void shouldEndByCharacterWithMetadataAndBeIdempotent() {
        RoleplaySession active = session("ACTIVE", "ALL");
        when(mapper.selectById("s2")).thenReturn(active);
        when(mapper.updateById(any(RoleplaySession.class))).thenReturn(1);

        assertThat(service.endByCharacter("s2", "NATURAL_EXIT", "昴决定去酒馆找力工")).isTrue();

        assertThat(active.getStatus()).isEqualTo("ENDED");
        assertThat(active.getEndedBy()).isEqualTo(RoleplaySessionEnd.ENDED_BY_CHARACTER);
        assertThat(active.getEndReason()).isEqualTo(RoleplaySessionEnd.REASON_NATURAL_EXIT);
        assertThat(active.getEndSummary()).isEqualTo("昴决定去酒馆找力工");
        assertThat(service.endByCharacter("s2", "BOUNDARY_EXIT", "再次")).isFalse();
        assertThat(active.getEndReason()).isEqualTo(RoleplaySessionEnd.REASON_NATURAL_EXIT);
        verify(eventService).record(eq("s2"), eq(RoleplayEventService.SESSION_ENDED),
                any(), any());
    }

    /** 用户手动结束：记录 USER_MANUAL；非法角色结束类型拒绝。 */
    @Test
    void shouldMarkManualEndAndRejectInvalidCharacterExitType() {
        RoleplaySession active = session("ACTIVE", "ALL");
        when(mapper.selectById("s2")).thenReturn(active);
        when(mapper.updateById(any(RoleplaySession.class))).thenReturn(1);

        service.end("s2");

        assertThat(active.getEndedBy()).isEqualTo(RoleplaySessionEnd.ENDED_BY_USER);
        assertThat(active.getEndReason()).isEqualTo(RoleplaySessionEnd.REASON_USER_MANUAL);

        RoleplaySession another = session("ACTIVE", "ALL");
        when(mapper.selectById("s3")).thenReturn(another);
        assertThatThrownBy(() -> service.endByCharacter("s3", "NOPE", "x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NATURAL_EXIT");
    }

    /** 会话标题可修改：去首尾空白，空白/超长拒绝；结束的会话也可改。 */
    @Test
    void shouldUpdateSessionTitleWithValidation() {
        RoleplaySession ended = session("ENDED", "ALL");
        when(mapper.selectById("s2")).thenReturn(ended);
        when(mapper.updateById(any(RoleplaySession.class))).thenReturn(1);

        assertThat(service.updateTitle("s2", "  新标题  ").title()).isEqualTo("新标题");
        assertThat(ended.getTitle()).isEqualTo("新标题");
        assertThatThrownBy(() -> service.updateTitle("s2", "   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("会话标题不能为空");
        assertThatThrownBy(() -> service.updateTitle("s2", "标".repeat(101)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能超过 100 字");
    }

    /** 会话行。 */
    private RoleplaySession session(String status, String arc) {
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setCharacterId("c1");
        session.setStatus(status);
        session.setTurnCount(1);
        session.setTitle("测试");
        session.setStoryArc(arc);
        return session;
    }
}
