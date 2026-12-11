package com.mychat.agent.memory.longterm;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.entity.po.PerformanceHistory;
import com.mychat.entity.po.ScenarioState;
import com.mychat.entity.po.UserProfile;
import com.mychat.mapper.PerformanceHistoryMapper;
import com.mychat.mapper.ScenarioStateMapper;
import com.mychat.mapper.UserProfileMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 长期记忆读写服务：用户画像（{@code user_profile}）、场景状态（{@code scenario_state}）、
 * 历史表现（{@code performance_history}）三表的唯一读写入口。
 * <p>
 * 语义约定：
 * <ul>
 *   <li><b>upsert 即整体覆盖</b>：{@code displayName / preferences / notes / state} 传 null 会清空对应列；
 *       调用方需要「只改一部分」时先读 {@link #profile(String)} / {@link #state(String, String)} 再写。</li>
 *   <li><b>版本号</b>：{@link #upsertState(String, String, String)} 在记录已存在时把 {@code version} +1，
 *       新建为 1。先读后写，在单进程内顺序写安全；并发首建由唯一约束兜底（后写者会得到主键冲突，需重试）。</li>
 *   <li><b>参数校验</b>：{@code userKey / scenario} 为必填标识，空或超长抛 {@link IllegalArgumentException}；
 *       JSON 参数为空串视为 null，非法 JSON 抛 {@link IllegalArgumentException} 以便调用方尽早暴露问题。</li>
 *   <li><b>性能上限</b>：{@link #recentPerformance(String, String, int)} 的 {@code limit} 必须为正，
 *       超过 {@link #MAX_RECENT_LIMIT} 时封顶，防止误传大值拖垮查询。</li>
 * </ul>
 * <p>
 * 本服务不做 fail-open 包装：读写失败直接抛出，由上层决定降级；这与工作记忆
 * {@code PersistentWorkingMemoryStore} 的「不影响决策」策略不同——长期记忆是显式调用。
 */
@Slf4j
@Service
public class LongTermMemoryService {

    /** user_key 列长度上限。 */
    public static final int USER_KEY_MAX_CHARS = 128;
    /** scenario 列长度上限。 */
    public static final int SCENARIO_MAX_CHARS = 64;
    /** run_id 列长度上限。 */
    public static final int RUN_ID_MAX_CHARS = 64;
    /** display_name 列长度上限。 */
    public static final int DISPLAY_NAME_MAX_CHARS = 128;
    /** 历史表现单次查询条数上限。 */
    public static final int MAX_RECENT_LIMIT = 200;
    /** score 列 numeric(6,3) 的绝对值上限。 */
    private static final BigDecimal SCORE_LIMIT = new BigDecimal("999.999");

    /** JSON 校验用（只读树，不保留结果）。 */
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final UserProfileMapper userProfileMapper;
    private final ScenarioStateMapper scenarioStateMapper;
    private final PerformanceHistoryMapper performanceHistoryMapper;

    /** 注入三张长期记忆表的 Mapper。 */
    public LongTermMemoryService(UserProfileMapper userProfileMapper,
                                 ScenarioStateMapper scenarioStateMapper,
                                 PerformanceHistoryMapper performanceHistoryMapper) {
        this.userProfileMapper = userProfileMapper;
        this.scenarioStateMapper = scenarioStateMapper;
        this.performanceHistoryMapper = performanceHistoryMapper;
    }

    /**
     * 读用户画像。
     *
     * @param userKey 业务用户键（必填）
     * @return 画像；未建档返回 {@link Optional#empty()}
     */
    public Optional<UserProfile> profile(String userKey) {
        String key = requireUserKey(userKey);
        return Optional.ofNullable(userProfileMapper.selectByUserKey(key));
    }

    /**
     * 新建或整体覆盖用户画像。
     *
     * @param userKey         业务用户键（必填）
     * @param displayName     展示名，null/空白表示清空
     * @param preferencesJson 偏好画像 JSON，null/空白表示清空
     * @param notes           自由文本备注，null 表示清空
     */
    @Transactional(rollbackFor = Exception.class)
    public void upsertProfile(String userKey, String displayName, String preferencesJson, String notes) {
        String key = requireUserKey(userKey);
        String name = normalizeOptionalText(displayName, "displayName", DISPLAY_NAME_MAX_CHARS);
        String preferences = normalizeJson(preferencesJson, "preferencesJson");
        UserProfile existing = userProfileMapper.selectByUserKey(key);
        UserProfile row = existing != null ? existing : new UserProfile();
        row.setUserKey(key);
        row.setDisplayName(name);
        row.setPreferences(preferences);
        row.setNotes(notes);
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) {
            row.setId(newId());
            userProfileMapper.insertProfile(row);
            log.debug("新建用户画像 userKey={}", key);
        } else {
            userProfileMapper.updateProfile(row);
            log.debug("更新用户画像 userKey={}", key);
        }
    }

    /**
     * 读场景状态。
     *
     * @param userKey  业务用户键（必填）
     * @param scenario 场景 ID（必填）
     * @return 状态；未建档返回 {@link Optional#empty()}
     */
    public Optional<ScenarioState> state(String userKey, String scenario) {
        String key = requireUserKey(userKey);
        String scene = requireScenario(scenario);
        return Optional.ofNullable(scenarioStateMapper.selectByUserAndScenario(key, scene));
    }

    /**
     * 新建或整体覆盖场景状态；已存在时 {@code version} 在旧值上加 1。
     *
     * @param userKey   业务用户键（必填）
     * @param scenario  场景 ID（必填）
     * @param stateJson 场景状态 JSON，null/空白表示清空
     */
    @Transactional(rollbackFor = Exception.class)
    public void upsertState(String userKey, String scenario, String stateJson) {
        String key = requireUserKey(userKey);
        String scene = requireScenario(scenario);
        String state = normalizeJson(stateJson, "stateJson");
        ScenarioState existing = scenarioStateMapper.selectByUserAndScenario(key, scene);
        OffsetDateTime now = OffsetDateTime.now();
        if (existing == null) {
            ScenarioState row = new ScenarioState();
            row.setId(newId());
            row.setUserKey(key);
            row.setScenario(scene);
            row.setState(state);
            row.setVersion(1);
            row.setUpdatedAt(now);
            scenarioStateMapper.insertState(row);
            log.debug("新建场景状态 userKey={} scenario={}", key, scene);
            return;
        }
        existing.setUserKey(key);
        existing.setScenario(scene);
        existing.setState(state);
        existing.setVersion(existing.getVersion() == null ? 2 : existing.getVersion() + 1);
        existing.setUpdatedAt(now);
        scenarioStateMapper.updateState(existing);
        log.debug("更新场景状态 userKey={} scenario={} version={}",
                key, scene, existing.getVersion());
    }

    /**
     * 追加一条历史表现。
     *
     * @param userKey     业务用户键（必填）
     * @param scenario    场景 ID（必填）
     * @param runId       关联 Run id，可为空
     * @param score       评分，可空；须在 numeric(6,3) 范围内
     * @param metricsJson 指标明细 JSON，null/空白表示空
     */
    @Transactional(rollbackFor = Exception.class)
    public void recordPerformance(String userKey, String scenario, String runId,
                                  BigDecimal score, String metricsJson) {
        String key = requireUserKey(userKey);
        String scene = requireScenario(scenario);
        String run = normalizeOptionalText(runId, "runId", RUN_ID_MAX_CHARS);
        BigDecimal normalizedScore = normalizeScore(score);
        String metrics = normalizeJson(metricsJson, "metricsJson");
        PerformanceHistory row = new PerformanceHistory();
        row.setId(newId());
        row.setUserKey(key);
        row.setScenario(scene);
        row.setRunId(run);
        row.setScore(normalizedScore);
        row.setMetrics(metrics);
        row.setCreatedAt(OffsetDateTime.now());
        performanceHistoryMapper.insertHistory(row);
        log.debug("追加历史表现 userKey={} scenario={} runId={}", key, scene, run);
    }

    /**
     * 取最近的表现记录，按记录时间倒序。
     *
     * @param userKey  业务用户键（必填）
     * @param scenario 场景 ID（必填）
     * @param limit    条数，必须为正；超过 {@link #MAX_RECENT_LIMIT} 时封顶
     * @return 倒序记录；无记录返回空列表
     */
    public List<PerformanceHistory> recentPerformance(String userKey, String scenario, int limit) {
        String key = requireUserKey(userKey);
        String scene = requireScenario(scenario);
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须为正数，实际=" + limit);
        }
        int capped = Math.min(limit, MAX_RECENT_LIMIT);
        List<PerformanceHistory> rows = performanceHistoryMapper.selectRecent(key, scene, capped);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        // SQL 已按 created_at DESC 排序；这里再兜底过滤 null 并按时间倒序、截断，便于调用方直接使用。
        return rows.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(PerformanceHistory::getCreatedAt,
                        Comparator.nullsLast(Comparator.<OffsetDateTime>reverseOrder())))
                .limit(capped)
                .toList();
    }

    /**
     * 删除某用户的全部长期记忆（三表级联式删除）。
     * <p>
     * 先删无唯一约束、行数最多的历史表现，再删场景状态，最后删画像；
     * 整体在一个事务内，避免部分删除后残留无主数据。
     *
     * @param userKey 业务用户键（必填）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(String userKey) {
        String key = requireUserKey(userKey);
        performanceHistoryMapper.delete(Wrappers.<PerformanceHistory>lambdaQuery()
                .eq(PerformanceHistory::getUserKey, key));
        scenarioStateMapper.delete(Wrappers.<ScenarioState>lambdaQuery()
                .eq(ScenarioState::getUserKey, key));
        userProfileMapper.delete(Wrappers.<UserProfile>lambdaQuery()
                .eq(UserProfile::getUserKey, key));
        log.info("已删除用户长期记忆 userKey={}", key);
    }

    /** 校验并规整必填 userKey。 */
    private static String requireUserKey(String userKey) {
        return requireText(userKey, "userKey", USER_KEY_MAX_CHARS);
    }

    /** 校验并规整必填 scenario。 */
    private static String requireScenario(String scenario) {
        return requireText(scenario, "scenario", SCENARIO_MAX_CHARS);
    }

    /** 必填文本：去空白、非空、限长。 */
    private static String requireText(String value, String field, int maxChars) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxChars) {
            throw new IllegalArgumentException(field + " 超过长度上限 " + maxChars + "，实际=" + trimmed.length());
        }
        return trimmed;
    }

    /** 可选文本：空白归一为 null，限长。 */
    private static String normalizeOptionalText(String value, String field, int maxChars) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxChars) {
            throw new IllegalArgumentException(field + " 超过长度上限 " + maxChars + "，实际=" + trimmed.length());
        }
        return trimmed;
    }

    /** 可选 JSON：空白归一为 null；非空时校验语法，避免把非法 JSON 拖到数据库层才报错。 */
    private static String normalizeJson(String json, String field) {
        if (json == null || json.isBlank()) {
            return null;
        }
        String trimmed = json.trim();
        try {
            JSON_MAPPER.readTree(trimmed);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(field + " 不是合法 JSON", exception);
        }
        return trimmed;
    }

    /** 可选评分：校验 numeric(6,3) 范围。 */
    private static BigDecimal normalizeScore(BigDecimal score) {
        if (score == null) {
            return null;
        }
        if (score.abs().compareTo(SCORE_LIMIT) > 0) {
            throw new IllegalArgumentException(
                    "score 超出 numeric(6,3) 范围 ±" + SCORE_LIMIT.toPlainString() + "，实际=" + score.toPlainString());
        }
        return score;
    }

    /** 32 位无连字符 UUID 主键。 */
    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
