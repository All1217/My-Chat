package com.mychat.agent.memory.longterm;

import com.mychat.entity.po.PerformanceHistory;
import com.mychat.entity.po.ScenarioState;
import com.mychat.entity.po.UserProfile;
import com.mychat.mapper.PerformanceHistoryMapper;
import com.mychat.mapper.ScenarioStateMapper;
import com.mychat.mapper.UserProfileMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 长期记忆服务单测：覆盖新增/更新、状态版本递增、表现倒序截断、三表删除与参数校验。 */
class LongTermMemoryServiceTest {

    private static final String USER_KEY = "user-1";
    private static final String SCENARIO = "MAIN_CHAT";

    private final UserProfileMapper userProfileMapper = mock(UserProfileMapper.class);
    private final ScenarioStateMapper scenarioStateMapper = mock(ScenarioStateMapper.class);
    private final PerformanceHistoryMapper performanceHistoryMapper = mock(PerformanceHistoryMapper.class);
    private final LongTermMemoryService service =
            new LongTermMemoryService(userProfileMapper, scenarioStateMapper, performanceHistoryMapper);

    /** 未建档时 profile 返回空。 */
    @Test
    void profileShouldReturnEmptyWhenMissing() {
        when(userProfileMapper.selectByUserKey(USER_KEY)).thenReturn(null);

        assertThat(service.profile(USER_KEY)).isEmpty();
        verify(userProfileMapper).selectByUserKey(USER_KEY);
    }

    /** 命中时返回行，并把 user_key 去除首尾空白后查询。 */
    @Test
    void profileShouldTrimUserKeyAndReturnRow() {
        UserProfile row = profileRow("p-1");
        when(userProfileMapper.selectByUserKey(USER_KEY)).thenReturn(row);

        assertThat(service.profile("  " + USER_KEY + "  ")).contains(row);
    }

    /** 首次 upsert 走 insert：生成 32 位 ID、写入规整后的字段与更新时间。 */
    @Test
    void upsertProfileShouldInsertWhenMissing() {
        when(userProfileMapper.selectByUserKey(USER_KEY)).thenReturn(null);

        service.upsertProfile(" " + USER_KEY + " ", "  小明  ", "{\"tone\":\"brief\"}", "备注");

        ArgumentCaptor<UserProfile> captor = ArgumentCaptor.forClass(UserProfile.class);
        verify(userProfileMapper).insertProfile(captor.capture());
        verify(userProfileMapper, never()).updateProfile(any());
        UserProfile saved = captor.getValue();
        assertThat(saved.getId()).hasSize(32).doesNotContain("-");
        assertThat(saved.getUserKey()).isEqualTo(USER_KEY);
        assertThat(saved.getDisplayName()).isEqualTo("小明");
        assertThat(saved.getPreferences()).isEqualTo("{\"tone\":\"brief\"}");
        assertThat(saved.getNotes()).isEqualTo("备注");
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    /** 已存在 upsert 走 update：保留原 ID，null 字段表示清空。 */
    @Test
    void upsertProfileShouldUpdateExistingKeepingId() {
        UserProfile existing = profileRow("p-1");
        when(userProfileMapper.selectByUserKey(USER_KEY)).thenReturn(existing);

        service.upsertProfile(USER_KEY, "新名字", null, null);

        ArgumentCaptor<UserProfile> captor = ArgumentCaptor.forClass(UserProfile.class);
        verify(userProfileMapper).updateProfile(captor.capture());
        verify(userProfileMapper, never()).insertProfile(any());
        UserProfile saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo("p-1");
        assertThat(saved.getDisplayName()).isEqualTo("新名字");
        assertThat(saved.getPreferences()).isNull();
        assertThat(saved.getNotes()).isNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    /** 首次写场景状态：version=1，走 insert。 */
    @Test
    void upsertStateShouldInsertWithVersionOne() {
        when(scenarioStateMapper.selectByUserAndScenario(USER_KEY, SCENARIO)).thenReturn(null);

        service.upsertState(USER_KEY, SCENARIO, "{\"stage\":\"intro\"}");

        ArgumentCaptor<ScenarioState> captor = ArgumentCaptor.forClass(ScenarioState.class);
        verify(scenarioStateMapper).insertState(captor.capture());
        verify(scenarioStateMapper, never()).updateState(any());
        ScenarioState saved = captor.getValue();
        assertThat(saved.getId()).hasSize(32).doesNotContain("-");
        assertThat(saved.getVersion()).isEqualTo(1);
        assertThat(saved.getState()).isEqualTo("{\"stage\":\"intro\"}");
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    /** 已存在再写：version 在旧值上加一，走 update。 */
    @Test
    void upsertStateShouldIncrementVersionWhenPresent() {
        ScenarioState existing = new ScenarioState();
        existing.setId("s-1");
        existing.setUserKey(USER_KEY);
        existing.setScenario(SCENARIO);
        existing.setState("{\"stage\":\"intro\"}");
        existing.setVersion(3);
        when(scenarioStateMapper.selectByUserAndScenario(USER_KEY, SCENARIO)).thenReturn(existing);

        service.upsertState(USER_KEY, SCENARIO, "{\"stage\":\"deep\"}");

        ArgumentCaptor<ScenarioState> captor = ArgumentCaptor.forClass(ScenarioState.class);
        verify(scenarioStateMapper).updateState(captor.capture());
        verify(scenarioStateMapper, never()).insertState(any());
        ScenarioState saved = captor.getValue();
        assertThat(saved.getVersion()).isEqualTo(4);
        assertThat(saved.getState()).isEqualTo("{\"stage\":\"deep\"}");
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    /** 记录表现：追加一行，字段与时间齐全。 */
    @Test
    void recordPerformanceShouldInsertRow() {
        service.recordPerformance("  " + USER_KEY + "  ", SCENARIO, " run-1 ",
                new BigDecimal("88.500"), "{\"sharpe\":1.2}");

        ArgumentCaptor<PerformanceHistory> captor = ArgumentCaptor.forClass(PerformanceHistory.class);
        verify(performanceHistoryMapper).insertHistory(captor.capture());
        PerformanceHistory saved = captor.getValue();
        assertThat(saved.getId()).hasSize(32).doesNotContain("-");
        assertThat(saved.getUserKey()).isEqualTo(USER_KEY);
        assertThat(saved.getScenario()).isEqualTo(SCENARIO);
        assertThat(saved.getRunId()).isEqualTo("run-1");
        assertThat(saved.getScore()).isEqualByComparingTo("88.500");
        assertThat(saved.getMetrics()).isEqualTo("{\"sharpe\":1.2}");
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    /** 可选项为空：runId / score / metrics 允许为 null。 */
    @Test
    void recordPerformanceShouldNormalizeOptionalFields() {
        service.recordPerformance(USER_KEY, SCENARIO, "   ", null, "  ");

        ArgumentCaptor<PerformanceHistory> captor = ArgumentCaptor.forClass(PerformanceHistory.class);
        verify(performanceHistoryMapper).insertHistory(captor.capture());
        PerformanceHistory saved = captor.getValue();
        assertThat(saved.getRunId()).isNull();
        assertThat(saved.getScore()).isNull();
        assertThat(saved.getMetrics()).isNull();
    }

    /** 最近表现：即使 Mapper 顺序错乱也按 created_at 倒序，并截断到 limit。 */
    @Test
    void recentPerformanceShouldSortByCreatedAtDescAndLimit() {
        PerformanceHistory newest = historyRow("h-new", "2026-12-11T12:00:00Z");
        PerformanceHistory oldest = historyRow("h-old", "2026-12-11T08:00:00Z");
        PerformanceHistory middle = historyRow("h-mid", "2026-12-11T10:00:00Z");
        when(performanceHistoryMapper.selectRecent(USER_KEY, SCENARIO, 2))
                .thenReturn(List.of(oldest, newest, middle));

        List<PerformanceHistory> result = service.recentPerformance(USER_KEY, SCENARIO, 2);

        verify(performanceHistoryMapper).selectRecent(USER_KEY, SCENARIO, 2);
        assertThat(result).extracting(PerformanceHistory::getId)
                .containsExactly("h-new", "h-mid");
    }

    /** limit 超过上限时按 MAX_RECENT_LIMIT 查询。 */
    @Test
    void recentPerformanceShouldCapLimit() {
        when(performanceHistoryMapper.selectRecent(USER_KEY, SCENARIO, LongTermMemoryService.MAX_RECENT_LIMIT))
                .thenReturn(List.of());

        assertThat(service.recentPerformance(USER_KEY, SCENARIO, 10_000)).isEmpty();
        verify(performanceHistoryMapper)
                .selectRecent(USER_KEY, SCENARIO, LongTermMemoryService.MAX_RECENT_LIMIT);
    }

    /** Mapper 返回 null 时归一为空列表。 */
    @Test
    void recentPerformanceShouldReturnEmptyWhenMapperReturnsNull() {
        when(performanceHistoryMapper.selectRecent(USER_KEY, SCENARIO, 5)).thenReturn(null);

        assertThat(service.recentPerformance(USER_KEY, SCENARIO, 5)).isEmpty();
    }

    /** 删除用户：三表都删，顺序为先表现、再状态、最后画像。 */
    @Test
    void deleteUserShouldDeleteAllThreeTables() {
        service.deleteUser(" " + USER_KEY + " ");

        InOrder order = inOrder(performanceHistoryMapper, scenarioStateMapper, userProfileMapper);
        order.verify(performanceHistoryMapper).delete(any());
        order.verify(scenarioStateMapper).delete(any());
        order.verify(userProfileMapper).delete(any());
    }

    /** 必填标识为空时抛 IllegalArgumentException，且不触库。 */
    @Test
    void shouldRejectBlankIdentifiers() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.profile("  "));
        assertThatIllegalArgumentException().isThrownBy(() -> service.upsertProfile(null, "n", null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.upsertState("", SCENARIO, null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.state(USER_KEY, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recordPerformance(USER_KEY, " ", null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.deleteUser(null));

        verifyNoInteractions(userProfileMapper, scenarioStateMapper, performanceHistoryMapper);
    }

    /** 非法 JSON 在触库前就被拒绝。 */
    @Test
    void shouldRejectInvalidJsonBeforeTouchingDb() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.upsertProfile(USER_KEY, null, "{bad", null))
                .withMessageContaining("preferencesJson");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.upsertState(USER_KEY, SCENARIO, "[1,]"))
                .withMessageContaining("stateJson");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recordPerformance(USER_KEY, SCENARIO, null, null, "not-json"))
                .withMessageContaining("metricsJson");

        verifyNoInteractions(userProfileMapper, scenarioStateMapper, performanceHistoryMapper);
    }

    /** 标识超长时拒绝，避免最后在数据库列长度上报错。 */
    @Test
    void shouldRejectTooLongIdentifiers() {
        String tooLongUserKey = "a".repeat(LongTermMemoryService.USER_KEY_MAX_CHARS + 1);
        String tooLongScenario = "b".repeat(LongTermMemoryService.SCENARIO_MAX_CHARS + 1);

        assertThatIllegalArgumentException().isThrownBy(() -> service.profile(tooLongUserKey));
        assertThatIllegalArgumentException().isThrownBy(() -> service.state(USER_KEY, tooLongScenario));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recordPerformance(USER_KEY, SCENARIO, "r".repeat(65), null, null));
        verifyNoInteractions(userProfileMapper, scenarioStateMapper, performanceHistoryMapper);
    }

    /** limit 非正时拒绝。 */
    @Test
    void shouldRejectNonPositiveLimit() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recentPerformance(USER_KEY, SCENARIO, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recentPerformance(USER_KEY, SCENARIO, -1));
        verifyNoInteractions(performanceHistoryMapper);
    }

    /** 评分超出 numeric(6,3) 范围时拒绝。 */
    @Test
    void shouldRejectOutOfRangeScore() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recordPerformance(USER_KEY, SCENARIO, null,
                        new BigDecimal("1000"), null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.recordPerformance(USER_KEY, SCENARIO, null,
                        new BigDecimal("-999.9995"), "{}"));
        verifyNoInteractions(performanceHistoryMapper);
    }

    /** 构造画像行。 */
    private static UserProfile profileRow(String id) {
        UserProfile row = new UserProfile();
        row.setId(id);
        row.setUserKey(USER_KEY);
        row.setDisplayName("旧名字");
        return row;
    }

    /** 构造表现行；createdAt 传 ISO-8601 文本。 */
    private static PerformanceHistory historyRow(String id, String createdAt) {
        PerformanceHistory row = new PerformanceHistory();
        row.setId(id);
        row.setUserKey(USER_KEY);
        row.setScenario(SCENARIO);
        row.setCreatedAt(OffsetDateTime.parse(createdAt));
        return row;
    }
}
