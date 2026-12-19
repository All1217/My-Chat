package com.mychat.apps.roleplay.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 会话篇章：创建冻结角色当前篇章、会话内覆盖、ENDED 拒绝。 */
class RoleplaySessionServiceTest {

    private RoleplaySessionMapper mapper;
    private RoleplayCharacterService characterService;
    private RoleplayEventService eventService;
    private RoleplaySessionService service;
    private RoleplaySession inserted;

    @BeforeEach
    void setUp() {
        mapper = mock(RoleplaySessionMapper.class);
        characterService = mock(RoleplayCharacterService.class);
        eventService = mock(RoleplayEventService.class);
        service = new RoleplaySessionService(
                mapper, characterService, eventService, mock(SessionService.class), new ObjectMapper());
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
