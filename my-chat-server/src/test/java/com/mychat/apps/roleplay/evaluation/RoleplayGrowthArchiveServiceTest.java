package com.mychat.apps.roleplay.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayGrowthArchive;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.entity.vo.RoleplayGrowthArchiveVO;
import com.mychat.apps.roleplay.mapper.RoleplayGrowthArchiveMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 复盘成长档案：每会话最新一次成功评估、按角色+模式最近 2 条、可清除。 */
class RoleplayGrowthArchiveServiceTest {

    @Test
    void shouldUpsertOneArchiveRowPerSession() {
        RoleplayGrowthArchiveMapper mapper = mock(RoleplayGrowthArchiveMapper.class);
        RoleplayGrowthArchiveService service =
                new RoleplayGrowthArchiveService(mapper, new ObjectMapper());
        when(mapper.selectOne(any())).thenReturn(null);
        RoleplaySession session = new RoleplaySession();
        session.setId("s1");
        session.setCharacterId("c1");
        session.setConversationMode("COMPANION");
        RoleplayEvaluation evaluation = new RoleplayEvaluation();
        evaluation.setId("e1");
        evaluation.setOverallComment("整体不错");
        evaluation.setImprovements("[\"建议一\"]");
        evaluation.setFlags("[]");

        service.archive(session, evaluation);

        ArgumentCaptor<RoleplayGrowthArchive> captor =
                ArgumentCaptor.forClass(RoleplayGrowthArchive.class);
        verify(mapper).insert(captor.capture());
        RoleplayGrowthArchive row = captor.getValue();
        assertThat(row.getCharacterId()).isEqualTo("c1");
        assertThat(row.getSessionId()).isEqualTo("s1");
        assertThat(row.getConversationMode()).isEqualTo("COMPANION");
        assertThat(row.getCleared()).isFalse();

        when(mapper.selectOne(any())).thenReturn(row);
        service.archive(session, evaluation);
        verify(mapper).updateById(any(RoleplayGrowthArchive.class));
        verify(mapper, times(1)).insert(any(RoleplayGrowthArchive.class));
    }

    @Test
    void shouldListLatestTwoPerModeAndMapEntry() throws Exception {
        RoleplayGrowthArchiveMapper mapper = mock(RoleplayGrowthArchiveMapper.class);
        RoleplayGrowthArchiveService service =
                new RoleplayGrowthArchiveService(mapper, new ObjectMapper());
        RoleplayGrowthArchive story1 = row("g1", "STORY", "[\"剧情建议1\"]", 3);
        RoleplayGrowthArchive story2 = row("g2", "STORY", "[\"剧情建议2\"]", 2);
        RoleplayGrowthArchive story3 = row("g3", "STORY", "[\"剧情建议3\"]", 1);
        RoleplayGrowthArchive companion = row("g4", "COMPANION", "[\"陪伴建议\"]", 4);
        when(mapper.selectList(any())).thenReturn(List.of(companion, story1, story2, story3));

        RoleplayGrowthArchiveVO archive = service.list("c1");

        assertThat(archive.story()).extracting(RoleplayGrowthArchiveVO.Entry::id)
                .containsExactly("g1", "g2");
        assertThat(archive.companion()).extracting(RoleplayGrowthArchiveVO.Entry::id)
                .containsExactly("g4");
        assertThat(archive.story().get(0).improvements()).containsExactly("剧情建议1");
    }

    @Test
    void shouldClearOnlySelectedMode() {
        RoleplayGrowthArchiveMapper mapper = mock(RoleplayGrowthArchiveMapper.class);
        RoleplayGrowthArchiveService service =
                new RoleplayGrowthArchiveService(mapper, new ObjectMapper());
        RoleplayGrowthArchive active = row("g1", "COMPANION", "[\"建议\"]", 1);
        when(mapper.selectList(any())).thenReturn(List.of(active));

        int cleared = service.clear("c1", "COMPANION");

        assertThat(cleared).isEqualTo(1);
        assertThat(active.getCleared()).isTrue();
        verify(mapper).updateById(active);
    }

    private RoleplayGrowthArchive row(String id, String mode, String improvements, int daysAgo) {
        RoleplayGrowthArchive row = new RoleplayGrowthArchive();
        row.setId(id);
        row.setCharacterId("c1");
        row.setSessionId("s-" + id);
        row.setEvaluationId("e-" + id);
        row.setConversationMode(mode);
        row.setImprovements(improvements);
        row.setFlags("[]");
        row.setCleared(false);
        row.setCreatedAt(LocalDateTime.now().minusDays(daysAgo));
        return row;
    }
}
