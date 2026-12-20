package com.mychat.apps.roleplay;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.creation.RoleplayCreationService;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.evaluation.RoleplayEvaluationService;
import com.mychat.apps.roleplay.evaluation.RoleplayGrowthArchiveService;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayTurnService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 角色/会话篇章接口：读写、非法篇章 400、ENDED 409。 */
class RoleplayControllerArcTest {

    private final RoleplayCharacterService characterService = mock(RoleplayCharacterService.class);
    private final RoleplaySessionService sessionService = mock(RoleplaySessionService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RoleplayController(
            characterService,
            sessionService,
            mock(RoleplayTurnService.class),
            mock(RoleplayEvaluationService.class),
            mock(RoleplayEventService.class),
            mock(RoleplayKnowledgeBindingService.class),
            mock(RoleplayLorebookService.class),
            mock(RoleplayCreationService.class),
            mock(RoleplayGrowthArchiveService.class))).build();

    /** 角色当前篇章读写。 */
    @Test
    void shouldReadAndUpdateCharacterArc() throws Exception {
        when(characterService.currentArc("c1")).thenReturn("chapter010");
        when(characterService.updateCurrentArc("c1", "chapter020")).thenReturn("chapter020");

        mockMvc.perform(get("/ai/apps/roleplay/characters/c1/arc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.currentArc").value("chapter010"));
        mockMvc.perform(put("/ai/apps/roleplay/characters/c1/arc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"arc\":\"chapter020\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentArc").value("chapter020"));
    }

    /** 内置模板改篇章 → 400；非法篇章 → 400。 */
    @Test
    void shouldMapCharacterArcErrorsTo400() throws Exception {
        when(characterService.updateCurrentArc(eq("t1"), any()))
                .thenThrow(new IllegalArgumentException("内置模板只读，请先复制为我的角色"));
        when(characterService.updateCurrentArc(eq("c1"), any()))
                .thenThrow(new IllegalArgumentException("篇章标识需为 1–32 位字母/数字/下划线/连字符，或 ALL"));

        mockMvc.perform(put("/ai/apps/roleplay/characters/t1/arc")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"arc\":\"chapter010\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(put("/ai/apps/roleplay/characters/c1/arc")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"arc\":\"bad arc!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    /** 会话篇章读取与覆盖；ENDED 409。 */
    @Test
    void shouldReadUpdateSessionArcAndRejectEnded() throws Exception {
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setCharacterId("c1");
        when(sessionService.require("s1")).thenReturn(session);
        when(sessionService.storyArc("s1")).thenReturn("chapter010");
        when(characterService.currentArc("c1")).thenReturn("chapter020");
        when(sessionService.updateStoryArc("s1", "chapter020")).thenReturn("chapter020");

        mockMvc.perform(get("/ai/apps/roleplay/sessions/s1/arc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.storyArc").value("chapter010"))
                .andExpect(jsonPath("$.data.characterArc").value("chapter020"));
        mockMvc.perform(put("/ai/apps/roleplay/sessions/s1/arc")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"arc\":\"chapter020\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.storyArc").value("chapter020"));

        when(sessionService.updateStoryArc("s2", "chapter020"))
                .thenThrow(new IllegalStateException("会话已结束，请新开会话"));
        mockMvc.perform(put("/ai/apps/roleplay/sessions/s2/arc")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"arc\":\"chapter020\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
    }
}
