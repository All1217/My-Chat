package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.character.RoleplayCardValidator;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionStartRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionDetailVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionVO;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayConversationMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 保存事务：角色/初始 arc/世界书/会话落库、非法条目丢弃、幂等与重复保存。 */
class RoleplayWorkspaceSaveTxServiceTest {

    private RoleplayWorkspaceImportMapper importMapper;
    private RoleplayCharacterService characterService;
    private RoleplayLorebookService lorebookService;
    private RoleplaySessionService sessionService;
    private RoleplayWorkspaceSaveTxService service;
    private RoleplayWorkspaceImport row;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        importMapper = mock(RoleplayWorkspaceImportMapper.class);
        characterService = mock(RoleplayCharacterService.class);
        lorebookService = mock(RoleplayLorebookService.class);
        sessionService = mock(RoleplaySessionService.class);
        RoleplayGuardRules rules = new RoleplayGuardRules();
        service = new RoleplayWorkspaceSaveTxService(importMapper, characterService, lorebookService,
                sessionService, new RoleplayCardValidator(), new RoleplayCardGuard(rules),
                rules, objectMapper);
        RoleplayCardRequest card = new RoleplayCardRequest("菜月昴", "穿越者", "普通高中生穿越到异世界。",
                "逞强但善良", "贫民窟", "（菜月昴跑过街角。）“徽章呢？”", "", "", List.of("异世界"),
                null, null);
        RoleplayWorkspacePayload payload = new RoleplayWorkspacePayload(
                card, List.of(),
                List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                                List.of("chapter010"), "", "", List.of(), 10),
                        new RoleplayWorkspacePayload.ArcView("chapter020", "第二章", 2,
                                List.of("chapter020"), "", "", List.of(), 10)),
                "chapter010", "菜月昴", List.of("菜月昴"), null, null);
        row = new RoleplayWorkspaceImport();
        row.setId("rpw_1");
        row.setStatus("SUCCEEDED");
        row.setResultJson(objectMapper.writeValueAsString(payload));
        when(importMapper.selectById("rpw_1")).thenReturn(row);
        when(characterService.create(any())).thenReturn(new RoleplayCardVO(
                "char_1", "菜月昴", "穿越者", "普通高中生", "普通高中生穿越到异世界。", "逞强但善良",
                "贫民窟", "（菜月昴跑过街角。）“徽章呢？”", "", "", List.of("异世界"),
                null, "USER", null, "ACTIVE", 1, null, null));
        when(sessionService.start(eq("char_1"), any(RoleplaySessionStartRequest.class))).thenReturn(new RoleplaySessionDetailVO(
                new RoleplaySessionVO("rps_1", "char_1", "菜月昴", "《菜月昴》· #1", "ACTIVE", 0,
                        "开场白", null, null, null), null, null));
    }

    private RoleplayCardRequest editedCard() {
        return new RoleplayCardRequest("菜月昴", "穿越者", "普通高中生穿越到异世界。", "逞强但善良",
                "贫民窟", "（菜月昴跑过街角。）“徽章呢？”", "", "", List.of("异世界"), null, null);
    }

    @Test
    void shouldSaveCharacterArcLorebookAndStartSession() {
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(),
                List.of(new RoleplayLorebookEntryRequest(List.of("徽章"), "徽章是王都篇关键物品。",
                                100, "AFTER_ROLE", true, "chapter010"),
                        new RoleplayLorebookEntryRequest(List.of("雷姆"), "雷姆是宅邸女仆。",
                                100, "AFTER_ROLE", true, "chapter020"),
                        new RoleplayLorebookEntryRequest(List.of("非法"), "不属于本次篇章。",
                                100, "AFTER_ROLE", true, "chapter099")),
                "chapter010", true, true);

        RoleplayWorkspaceSaveTxService.CoreResult result = service.saveCore("rpw_1", request);

        assertThat(result.characterId()).isEqualTo("char_1");
        assertThat(result.sessionId()).isEqualTo("rps_1");
        assertThat(result.initialArc()).isEqualTo("chapter010");
        assertThat(result.warnings()).anyMatch(w -> w.contains("chapter099"));
        verify(characterService).create(any());
        verify(characterService).updateCurrentArc("char_1", "chapter010");
        verify(lorebookService, times(2)).create(eq("char_1"), any());
        verify(sessionService).start(eq("char_1"), any(RoleplaySessionStartRequest.class));
        assertThat(row.getSavedCharacterId()).isEqualTo("char_1");
        assertThat(row.getSavedSessionId()).isEqualTo("rps_1");
    }

    @Test
    void shouldBeIdempotentWhenAlreadySaved() {
        row.setSavedCharacterId("char_existing");
        row.setSavedSessionId("rps_existing");
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(), List.of(), "chapter010", true, false);

        RoleplayWorkspaceSaveTxService.CoreResult result = service.saveCore("rpw_1", request);

        assertThat(result.alreadySaved()).isTrue();
        assertThat(result.characterId()).isEqualTo("char_existing");
        assertThat(result.sessionId()).isEqualTo("rps_existing");
        verify(characterService, never()).create(any());
        verify(lorebookService, never()).create(anyString(), any());
        verify(sessionService, never()).start(anyString());
    }

    @Test
    void shouldSkipSessionWhenOnlySaveRequested() {
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(), List.of(), "chapter020", false, false);

        RoleplayWorkspaceSaveTxService.CoreResult result = service.saveCore("rpw_1", request);

        assertThat(result.sessionId()).isNull();
        assertThat(result.initialArc()).isEqualTo("chapter020");
        verify(characterService).updateCurrentArc("char_1", "chapter020");
        verify(sessionService, never()).start(anyString());
    }

    /** 旧请求未传模式/身份时默认自由陪伴（无身份、无开场白）。 */
    @Test
    void shouldDefaultWorkspaceStartToCompanionWhenModeOmitted() {
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(), List.of(), "chapter010", true, false);

        service.saveCore("rpw_1", request);

        org.mockito.ArgumentCaptor<RoleplaySessionStartRequest> captor =
                org.mockito.ArgumentCaptor.forClass(RoleplaySessionStartRequest.class);
        verify(sessionService).start(eq("char_1"), captor.capture());
        assertThat(captor.getValue().conversationMode()).isEqualTo(RoleplayConversationMode.COMPANION);
        assertThat(captor.getValue().userPersona()).isNull();
    }

    /** 显式剧情模式把用户身份传给会话服务。 */
    @Test
    void shouldPassStoryPersonaToSessionStart() {
        RoleplayUserPersona persona = new RoleplayUserPersona(
                "小林", "被救的路人", "陌生人", null, null);
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(), List.of(), "chapter010", true, false,
                RoleplayConversationMode.STORY, persona);

        service.saveCore("rpw_1", request);

        org.mockito.ArgumentCaptor<RoleplaySessionStartRequest> captor =
                org.mockito.ArgumentCaptor.forClass(RoleplaySessionStartRequest.class);
        verify(sessionService).start(eq("char_1"), captor.capture());
        assertThat(captor.getValue().conversationMode()).isEqualTo(RoleplayConversationMode.STORY);
        assertThat(captor.getValue().userPersona()).isNotNull();
        assertThat(captor.getValue().userPersona().name()).isEqualTo("小林");
    }

    /** 显式自由陪伴也可携带可选用户人设。 */
    @Test
    void shouldPassCompanionPersonaToSessionStart() {
        RoleplayUserPersona persona = new RoleplayUserPersona(
                "阿明", null, null, "住在附近", null);
        RoleplayWorkspaceSaveRequest request = new RoleplayWorkspaceSaveRequest(
                editedCard(), List.of(), "chapter010", true, false,
                RoleplayConversationMode.COMPANION, persona);

        service.saveCore("rpw_1", request);

        org.mockito.ArgumentCaptor<RoleplaySessionStartRequest> captor =
                org.mockito.ArgumentCaptor.forClass(RoleplaySessionStartRequest.class);
        verify(sessionService).start(eq("char_1"), captor.capture());
        assertThat(captor.getValue().conversationMode()).isEqualTo(RoleplayConversationMode.COMPANION);
        assertThat(captor.getValue().userPersona()).isNotNull();
        assertThat(captor.getValue().userPersona().background()).isEqualTo("住在附近");
    }
}
