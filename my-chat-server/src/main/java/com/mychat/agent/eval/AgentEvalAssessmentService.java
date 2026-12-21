package com.mychat.agent.eval;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.mapper.AgentEvalAssessmentMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 统一评估台账读写：幂等写入、窗口查询、人工复核、采样/预算辅助。
 * <p>
 * 机评字段写入后只由同一来源幂等覆盖；人工复核只写 human_* 列，不覆盖机评。
 */
@Service
public class AgentEvalAssessmentService {

    private final AgentEvalAssessmentMapper mapper;

    /** 注入台账 Mapper。 */
    public AgentEvalAssessmentService(AgentEvalAssessmentMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 幂等写入（唯一键：definition + subject + source）：已存在则按来源重写机评字段并保留人工复核列。
     */
    public AgentEvalAssessment record(AgentEvalAssessment row) {
        LocalDateTime now = LocalDateTime.now();
        if (!StringUtils.hasText(row.getId())) {
            row.setId("as-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        }
        if (row.getCreatedAt() == null) {
            row.setCreatedAt(now);
        }
        if (row.getOccurredAt() == null) {
            row.setOccurredAt(now);
        }
        if (row.getFinishedAt() == null) {
            row.setFinishedAt(now);
        }
        if (!StringUtils.hasText(row.getVerdict())) {
            row.setVerdict("UNKNOWN");
        }
        if (row.getReviewStatus() == null) {
            row.setReviewStatus("NONE");
        }
        if (row.getManualReviewRequired() == null) {
            row.setManualReviewRequired(false);
        }
        if (row.getTokens() == null) {
            row.setTokens(0);
        }
        if (row.getElapsedMs() == null) {
            row.setElapsedMs(0L);
        }
        AgentEvalAssessment existing = findSource(row.getDefinitionId(), row.getSubjectType(),
                row.getSubjectId(), row.getSourceType(), row.getSourceId());
        if (existing != null) {
            row.setId(existing.getId());
            row.setCreatedAt(existing.getCreatedAt());
            if (existing.getReviewStatus() != null && !"NONE".equals(existing.getReviewStatus())) {
                row.setReviewStatus(existing.getReviewStatus());
                row.setHumanVerdict(existing.getHumanVerdict());
                row.setHumanScore(existing.getHumanScore());
                row.setHumanNote(existing.getHumanNote());
                row.setReviewedBy(existing.getReviewedBy());
                row.setReviewedAt(existing.getReviewedAt());
            }
            mapper.updateById(row);
            return row;
        }
        mapper.insert(row);
        return row;
    }

    /** 按唯一来源查已有台账。 */
    public AgentEvalAssessment findSource(String definitionId, String subjectType, String subjectId,                                          String sourceType, String sourceId) {
        List<AgentEvalAssessment> rows = mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .eq(AgentEvalAssessment::getDefinitionId, definitionId)
                .eq(AgentEvalAssessment::getSubjectType, subjectType)
                .eq(AgentEvalAssessment::getSubjectId, subjectId)
                .eq(AgentEvalAssessment::getSourceType, sourceType)
                .eq(AgentEvalAssessment::getSourceId, sourceId)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 按 ID 取台账；不存在抛 IllegalArgumentException。 */
    public AgentEvalAssessment require(String id) {
        AgentEvalAssessment row = mapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("评估记录不存在: " + id);
        }
        return row;
    }

    /** 窗口内台账（按发生时间，可选场景过滤）。 */
    public List<AgentEvalAssessment> listInWindow(EvaluationWindow window, String scenario) {
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .ge(AgentEvalAssessment::getOccurredAt, window.from())
                .le(AgentEvalAssessment::getOccurredAt, window.to())
                .eq(StringUtils.hasText(scenario), AgentEvalAssessment::getScenario, scenario)
                .orderByDesc(AgentEvalAssessment::getOccurredAt)
                .last("LIMIT 2000"));
    }

    /** 某 Run 的全部台账（诊断抽屉用）。 */
    public List<AgentEvalAssessment> listByRun(String runId) {
        if (!StringUtils.hasText(runId)) {
            return List.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .eq(AgentEvalAssessment::getRunId, runId)
                .orderByDesc(AgentEvalAssessment::getOccurredAt)
                .last("LIMIT 50"));
    }

    /** 某会话的全部台账（角色扮演复盘展示）。 */
    public List<AgentEvalAssessment> listBySubject(String subjectType, String subjectId) {
        if (!StringUtils.hasText(subjectType) || !StringUtils.hasText(subjectId)) {
            return List.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .eq(AgentEvalAssessment::getSubjectType, subjectType)
                .eq(AgentEvalAssessment::getSubjectId, subjectId)
                .orderByDesc(AgentEvalAssessment::getOccurredAt)
                .last("LIMIT 20"));
    }

    /** 每个 Run 的最新质量结论：优先非确定性定义，其次确定性；无则缺省。 */
    public Map<String, AgentEvalAssessment> latestQualityByRun(Collection<String> runIds) {
        Map<String, AgentEvalAssessment> out = new LinkedHashMap<>();
        if (runIds == null || runIds.isEmpty()) {
            return out;
        }
        List<AgentEvalAssessment> rows = mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .in(AgentEvalAssessment::getRunId, runIds)
                .eq(AgentEvalAssessment::getFamily, "QUALITY")
                .orderByDesc(AgentEvalAssessment::getOccurredAt));
        Set<String> seenNonDet = new LinkedHashSet<>();
        for (AgentEvalAssessment row : rows) {
            String runId = row.getRunId();
            if (runId == null) {
                continue;
            }
            boolean deterministic = EvalDefinitions.QUALITY_DETERMINISTIC.equals(row.getDefinitionId());
            if (deterministic) {
                out.putIfAbsent(runId, row);
            } else if (seenNonDet.add(runId)) {
                out.put(runId, row);
            }
        }
        return out;
    }

    /** 待人工复核队列（最久等待在前）。 */
    public List<AgentEvalAssessment> reviewQueue() {
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .eq(AgentEvalAssessment::getReviewStatus, "PENDING")
                .orderByAsc(AgentEvalAssessment::getOccurredAt)
                .last("LIMIT 200"));
    }

    /** 人工复核统计。 */
    public ReviewStats reviewStats() {
        List<AgentEvalAssessment> pending = reviewQueue();
        List<AgentEvalAssessment> reviewed = mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                .eq(AgentEvalAssessment::getReviewStatus, "DONE")
                .isNotNull(AgentEvalAssessment::getHumanVerdict)
                .orderByDesc(AgentEvalAssessment::getReviewedAt)
                .last("LIMIT 500"));
        int disagree = 0;
        for (AgentEvalAssessment row : reviewed) {
            String human = row.getHumanVerdict();
            String machine = row.getVerdict();
            boolean humanPass = "PASS".equals(human);
            boolean machinePass = "PASS".equals(machine);
            if (humanPass != machinePass) {
                disagree++;
            }
        }
        Double oldestHours = null;
        if (!pending.isEmpty() && pending.get(0).getOccurredAt() != null) {
            oldestHours = Math.round(Duration.between(pending.get(0).getOccurredAt(),
                    LocalDateTime.now()).toMinutes() / 6.0) / 10.0;
        }
        double overrideRate = reviewed.isEmpty() ? 0.0
                : Math.round((double) disagree / reviewed.size() * 1000.0) / 1000.0;
        return new ReviewStats(pending.size(), oldestHours, reviewed.size(), overrideRate);
    }

    /** 人工复核：只写 human_* 与 review 状态，不覆盖机评字段。 */
    public AgentEvalAssessment review(String id, String verdict, String note, List<String> tags,
                                      String reviewer) {
        AgentEvalAssessment row = mapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("评估记录不存在: " + id);
        }
        String normalized = verdict == null ? "" : verdict.trim().toUpperCase();
        if (!List.of("PASS", "FAIL", "UNSURE").contains(normalized)) {
            throw new IllegalArgumentException("人工复核结论只能是 PASS / FAIL / UNSURE");
        }
        Map<String, Object> attributes = row.getAttributes() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(row.getAttributes());
        if (tags != null && !tags.isEmpty()) {
            attributes.put("humanTags", new ArrayList<>(tags));
        }
        row.setAttributes(attributes);
        row.setHumanVerdict(normalized);
        row.setHumanNote(note == null ? "" : AgentEvalSanitizer.truncate(note.trim(), 500));
        row.setReviewedBy(StringUtils.hasText(reviewer) ? reviewer.trim() : "local");
        row.setReviewedAt(LocalDateTime.now());
        row.setReviewStatus("DONE");
        mapper.updateById(row);
        return row;
    }

    /** 本周（周一 00:00 起，上海时区）已消耗的 LLM 评估 token。 */
    public int llmTokensThisWeek() {
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalAssessment>()
                        .ge(AgentEvalAssessment::getOccurredAt, weekStart())
                        .eq(AgentEvalAssessment::getEvaluatorType, "LLM"))
                .stream()
                .mapToInt(row -> row.getTokens() == null ? 0 : row.getTokens())
                .sum();
    }

    /** 本周某定义已执行的评估条数。 */
    public int countThisWeek(String definitionId, String... verdicts) {
        LambdaQueryWrapper<AgentEvalAssessment> wrapper = new LambdaQueryWrapper<AgentEvalAssessment>()
                .ge(AgentEvalAssessment::getOccurredAt, weekStart())
                .eq(AgentEvalAssessment::getDefinitionId, definitionId);
        if (verdicts != null && verdicts.length > 0) {
            wrapper.in(AgentEvalAssessment::getVerdict, List.of(verdicts));
        }
        return Math.toIntExact(mapper.selectCount(wrapper));
    }

    /** 当前自然周起点（上海时区周一 00:00）。 */
    public static LocalDateTime weekStart() {
        LocalDateTime now = LocalDateTime.now(EvaluationWindow.ZONE);
        return now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay();
    }

    /** 复核统计。 */
    public record ReviewStats(int pending, Double oldestPendingHours, int reviewed,
                              double overrideRate) {
    }
}
