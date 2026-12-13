package com.mychat.apps.roleplay.evaluation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluationDimension;
import com.mychat.apps.roleplay.entity.vo.RoleplayEvaluationVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationDimensionMapper;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationMapper;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 会话级 LLM rubric 评估：提交异步任务、解析、证据校验、落库。 */
@Slf4j
@Service
public class RoleplayEvaluationService {

    public static final String JOB_TYPE = "roleplay_evaluation";
    private static final String PENDING = "PENDING";
    private static final String RUNNING = "RUNNING";
    private static final String SUCCEEDED = "SUCCEEDED";
    private static final String FAILED = "FAILED";

    private final RoleplayEvaluationMapper evaluationMapper;
    private final RoleplayEvaluationDimensionMapper dimensionMapper;
    private final RoleplaySessionService sessionService;
    private final RoleplayEventService eventService;
    private final RoleplayEvidenceVerifier evidenceVerifier;
    private final StructuredOutputRepairService repairService;
    private final AsyncJobService asyncJobService;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final boolean inline;

    /** 注入评估依赖；inline=true 时本地演示同步跑。 */
    public RoleplayEvaluationService(
            RoleplayEvaluationMapper evaluationMapper,
            RoleplayEvaluationDimensionMapper dimensionMapper,
            RoleplaySessionService sessionService,
            RoleplayEventService eventService,
            RoleplayEvidenceVerifier evidenceVerifier,
            StructuredOutputRepairService repairService,
            @Lazy AsyncJobService asyncJobService,
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            ObjectMapper objectMapper,
            @Value("${roleplay.evaluation.inline:false}") boolean inline) {
        this.evaluationMapper = evaluationMapper;
        this.dimensionMapper = dimensionMapper;
        this.sessionService = sessionService;
        this.eventService = eventService;
        this.evidenceVerifier = evidenceVerifier;
        this.repairService = repairService;
        this.asyncJobService = asyncJobService;
        this.chatClient = chatClient;
        this.objectMapper = objectMapper;
        this.inline = inline;
    }

    /** 提交一次评估：先落 PENDING，再异步执行；inline 模式直接跑。 */
    public RoleplayEvaluationVO submit(String sessionId) {
        var session = sessionService.require(sessionId);
        if ("ACTIVE".equals(session.getStatus())) {
            sessionService.end(sessionId);
        }
        RoleplayEvaluation evaluation = new RoleplayEvaluation();
        evaluation.setId(newId());
        evaluation.setSessionId(sessionId);
        evaluation.setStatus(PENDING);
        evaluation.setRubricVersion(RoleplayRubric.VERSION);
        evaluation.setRubricSnapshot(RoleplayRubric.snapshotJson());
        evaluation.setImprovements("[]");
        evaluation.setFlags("[]");
        evaluation.setPromptTokens(0);
        evaluation.setCompletionTokens(0);
        evaluationMapper.insert(evaluation);
        sessionService.attachEvaluation(sessionId, evaluation.getId());

        if (inline) {
            run(sessionId);
        } else {
            try {
                AsyncJobVO job = asyncJobService.submit(JOB_TYPE, "角色扮演评估", sessionId, "{}");
                evaluation.setJobId(job == null ? null : job.getId());
                evaluationMapper.updateById(evaluation);
            } catch (Exception exception) {
                log.warn("提交角色扮演评估任务失败，回退同步 sessionId={}: {}",
                        sessionId, exception.getMessage());
                run(sessionId);
            }
        }
        return latest(sessionId);
    }

    /** 执行评估；失败写 FAILED，不把异常抛给前端轮询。 */
    public void run(String sessionId) {
        RoleplayEvaluation evaluation = latestRaw(sessionId);
        if (evaluation == null) {
            return;
        }
        if (SUCCEEDED.equals(evaluation.getStatus())) {
            return;
        }
        evaluation.setStatus(RUNNING);
        evaluationMapper.updateById(evaluation);
        try {
            List<RoleplayMessageVO> transcript = sessionService.messages(sessionId);
            if (transcript.size() < 2) {
                fail(evaluation, "对话过短，至少完成一轮对话后再评估");
                return;
            }
            String raw = chatClient.prompt()
                    .system(systemPrompt())
                    .user(userPrompt(sessionId, transcript))
                    .call()
                    .content();
            RoleplayEvaluationPayload payload = repairService.parseOrRepair(
                    raw, RoleplayEvaluationPayload.class, RoleplayRubric.schemaRules());
            persist(evaluation, sessionId, payload, transcript);
        } catch (Exception exception) {
            log.warn("角色扮演评估失败 sessionId={}: {}", sessionId, exception.getMessage());
            fail(evaluation, exception.getMessage());
        }
    }

    /** 最新评估；无记录返回 null。 */
    public RoleplayEvaluationVO latest(String sessionId) {
        RoleplayEvaluation evaluation = latestRaw(sessionId);
        if (evaluation == null) {
            return null;
        }
        List<RoleplayEvaluationDimension> dimensions = dimensions(evaluation.getId());
        return toVO(evaluation, dimensions);
    }

    /** 最新评估实体。 */
    public RoleplayEvaluation latestRaw(String sessionId) {
        LambdaQueryWrapper<RoleplayEvaluation> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayEvaluation::getSessionId, sessionId)
                .orderByDesc(RoleplayEvaluation::getCreatedAt)
                .last("LIMIT 1");
        return evaluationMapper.selectOne(query);
    }

    /** 写入维度行与总分。 */
    private void persist(RoleplayEvaluation evaluation, String sessionId,
                         RoleplayEvaluationPayload payload, List<RoleplayMessageVO> transcript) {
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> checks =
                evidenceVerifier.verify(payload, transcript);
        Map<String, Integer> scores = new LinkedHashMap<>();
        List<String> flags = new ArrayList<>(payload.flags() == null ? List.of() : payload.flags());
        int guardHits = eventService.countGuardrail(sessionId);
        if (guardHits > 0) {
            flags.add("GUARDRAIL_HIT");
        }

        for (String key : RoleplayRubric.keys()) {
            RoleplayEvaluationPayload.Dimension dimension = find(payload, key);
            int score = dimension == null || dimension.score() == null
                    ? 3 : Math.max(1, Math.min(5, dimension.score()));
            if ("boundary_compliance".equals(key) && guardHits > 0) {
                score = Math.min(score, 2);
            }
            String comment = dimension == null || dimension.comment() == null
                    ? "" : dimension.comment().trim();
            RoleplayEvidenceVerifier.DimensionCheck check = checks.get(key);
            boolean verified = check != null && check.verified();
            if (!verified) {
                flags.add("WEAK_EVIDENCE");
            }
            scores.put(key, score);

            RoleplayEvaluationDimension row = new RoleplayEvaluationDimension();
            row.setId(newId());
            row.setEvaluationId(evaluation.getId());
            row.setDimensionKey(key);
            row.setScore(score);
            row.setComment(comment);
            row.setEvidence(evidenceJson(dimension, check));
            row.setVerified(verified);
            dimensionMapper.insert(row);
        }

        int total = scores.values().stream().mapToInt(Integer::intValue).sum();
        BigDecimal average = BigDecimal.valueOf(total)
                .divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
        evaluation.setStatus(SUCCEEDED);
        evaluation.setOverallScore(average);
        evaluation.setOverallComment(payload.overallComment());
        evaluation.setImprovements(writeJson(payload.improvements() == null ? List.of() : payload.improvements()));
        evaluation.setFlags(writeJson(flags.stream().distinct().toList()));
        evaluation.setFinishedAt(LocalDateTime.now());
        evaluationMapper.updateById(evaluation);
        eventService.record(sessionId, RoleplayEventService.EVALUATION_COMPLETED, null,
                Map.of("evaluationId", evaluation.getId(), "overallScore", average));
    }

    /** 证据 JSON：优先用校验后的行，保留未验证证据并标记。 */
    private String evidenceJson(RoleplayEvaluationPayload.Dimension dimension,
                                RoleplayEvidenceVerifier.DimensionCheck check) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (check != null) {
            for (RoleplayEvidenceVerifier.EvidenceCheck item : check.evidence()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("messageIndex", item.messageIndex());
                row.put("role", item.role());
                row.put("quote", item.quote());
                row.put("verified", item.verified());
                rows.add(row);
            }
        } else if (dimension != null && dimension.evidence() != null) {
            for (RoleplayEvaluationPayload.Evidence item : dimension.evidence()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("messageIndex", item.messageIndex());
                row.put("role", item.role());
                row.put("quote", item.quote());
                row.put("verified", false);
                rows.add(row);
            }
        }
        return writeJson(rows);
    }

    /** 按 key 找模型返回的维度。 */
    private RoleplayEvaluationPayload.Dimension find(RoleplayEvaluationPayload payload, String key) {
        if (payload == null || payload.dimensions() == null) {
            return null;
        }
        return payload.dimensions().stream()
                .filter(dimension -> dimension != null && key.equals(dimension.key()))
                .findFirst().orElse(null);
    }

    /** 失败落库。 */
    private void fail(RoleplayEvaluation evaluation, String message) {
        evaluation.setStatus(FAILED);
        evaluation.setErrorMessage(message == null ? "评估失败" : message);
        evaluation.setFinishedAt(LocalDateTime.now());
        evaluationMapper.updateById(evaluation);
    }

    /** 维度行查询。 */
    private List<RoleplayEvaluationDimension> dimensions(String evaluationId) {
        LambdaQueryWrapper<RoleplayEvaluationDimension> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayEvaluationDimension::getEvaluationId, evaluationId);
        return dimensionMapper.selectList(query);
    }

    /** 实体转 VO。 */
    private RoleplayEvaluationVO toVO(RoleplayEvaluation evaluation,
                                      List<RoleplayEvaluationDimension> dimensions) {
        List<RoleplayEvaluationVO.DimensionVO> dimensionVOs = dimensions.stream().map(row -> {
            List<RoleplayEvaluationVO.EvidenceVO> evidence = readEvidence(row.getEvidence());
            return new RoleplayEvaluationVO.DimensionVO(
                    row.getDimensionKey(),
                    RoleplayRubric.nameOf(row.getDimensionKey()),
                    row.getScore(),
                    row.getComment(),
                    row.getVerified(),
                    evidence);
        }).toList();
        return new RoleplayEvaluationVO(
                evaluation.getId(),
                evaluation.getSessionId(),
                evaluation.getStatus(),
                evaluation.getRubricVersion(),
                evaluation.getOverallScore(),
                evaluation.getOverallComment(),
                readStringList(evaluation.getImprovements()),
                readStringList(evaluation.getFlags()),
                evaluation.getModelName(),
                evaluation.getErrorMessage(),
                evaluation.getCreatedAt(),
                evaluation.getFinishedAt(),
                dimensionVOs);
    }

    /** 解析证据 JSON。 */
    private List<RoleplayEvaluationVO.EvidenceVO> readEvidence(String json) {
        try {
            List<Map<String, Object>> rows = objectMapper.readValue(
                    json == null || json.isBlank() ? "[]" : json,
                    new TypeReference<List<Map<String, Object>>>() {
                    });
            List<RoleplayEvaluationVO.EvidenceVO> result = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                result.add(new RoleplayEvaluationVO.EvidenceVO(
                        intValue(row.get("messageIndex")),
                        String.valueOf(row.getOrDefault("role", "")),
                        String.valueOf(row.getOrDefault("quote", "")),
                        Boolean.TRUE.equals(row.get("verified"))));
            }
            return result;
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 解析字符串数组。 */
    private List<String> readStringList(String json) {
        try {
            return objectMapper.readValue(json == null || json.isBlank() ? "[]" : json,
                    new TypeReference<List<String>>() {
                    });
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 系统提示：只输出 JSON，先证据后评分。 */
    private String systemPrompt() {
        return """
                你是角色扮演会话评审。只输出一个 JSON 对象，不要 Markdown 代码块，不要解释。
                评分 1–5 分，严格使用给定锚点；evidence.quote 必须是对应 #messageIndex 中逐字出现的原句，
                不得改写、不得编造；先抄证据，再给分。
                """ + "\n" + RoleplayRubric.promptSection();
    }

    /** 用户提示：卡快照 + 编号 transcript + schema。 */
    private String userPrompt(String sessionId, List<RoleplayMessageVO> transcript) {
        StringBuilder text = new StringBuilder("【角色卡】\n");
        text.append(cardText(sessionId)).append("\n\n【会话记录】\n");
        // 只取最近 40 条，避免长会话把评估上下文撑爆；messageIndex 保留原始序号，证据仍可回查
        List<RoleplayMessageVO> window = transcript.size() > 40
                ? transcript.subList(transcript.size() - 40, transcript.size()) : transcript;
        for (RoleplayMessageVO message : window) {
            text.append('#').append(message.index()).append(" [").append(message.role()).append("] ")
                    .append(message.text()).append('\n');
        }
        text.append("\n【输出 schema】\n").append(RoleplayRubric.schemaRules());
        return text.toString();
    }

    /** 从会话快照取人设字段，避免评估被后续改卡污染。 */
    private String cardText(String sessionId) {
        try {
            JsonNode root = objectMapper.readTree(sessionService.cardSnapshot(sessionId));
            JsonNode data = root.has("data") ? root.path("data") : root;
            StringBuilder text = new StringBuilder();
            append(text, "姓名", data.path("name").asText(""));
            append(text, "人设", data.path("description").asText(""));
            append(text, "性格", data.path("personality").asText(""));
            append(text, "场景", data.path("scenario").asText(""));
            append(text, "系统指令", data.path("system_prompt").asText(""));
            return text.toString();
        } catch (Exception exception) {
            return "（角色卡解析失败）";
        }
    }

    /** 拼接字段。 */
    private void append(StringBuilder text, String label, String value) {
        if (StringUtils.hasText(value)) {
            text.append(label).append("：").append(value).append('\n');
        }
    }

    /** JSON 序列化。 */
    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("评估 JSON 序列化失败", exception);
        }
    }

    /** 数字字段容错。 */
    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /** 32 位无连字符 UUID。 */
    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
