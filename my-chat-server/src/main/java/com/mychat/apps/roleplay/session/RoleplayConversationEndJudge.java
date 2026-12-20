package com.mychat.apps.roleplay.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.creation.workspace.RoleplayWorkspaceStructuredClient;
import com.mychat.apps.roleplay.entity.dto.RoleplayEndDecision;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Optional;

/**
 * 角色主动结束对话判定器（独立于角色回复生成）。
 * <p>在角色最终回复之后调用，只有确认「本轮回复已经明确离开/告别/拒绝并收尾」且高置信度时才结束；
 * 解析/输出异常向上抛出，由调用方 fail-open 处理。</p>
 */
@Slf4j
@Component
public class RoleplayConversationEndJudge {

    private static final String SYSTEM = """
            你是角色扮演会话的「自然收场判定器」。只判断本轮角色回复之后是否应该结束本次对话，不重写回复。
            只输出一个 JSON 对象，不要 Markdown 代码块，不要解释。
            """;

    private static final String SCHEMA = """
            只输出一个 JSON 对象：
            {"shouldEnd":true|false,"endType":"NONE|NATURAL_EXIT|BOUNDARY_EXIT",
             "reason":"判定理由(<=120字)","summary":"给用户看的结束摘要(<=80字)","confidence":0.0-1.0}
            判定规则：
            1) 只有【本轮角色最终回复】已经明确表达离开、去办事、结束会面、告别或拒绝继续时才可能 shouldEnd=true；
               如果回复仍在提问、邀请继续聊、转移话题或只是态度强硬但没有离场/收尾动作，一律 shouldEnd=false, endType=NONE；
            2) NATURAL_EXIT：角色有明确且具体的理由自然离开/去办事/场景收束（例如得到工作线索决定马上去看看、双方自然道别）；
               不能仅因为用户提到新地点、新任务、观点分歧、试探追问就结束；
            3) BOUNDARY_EXIT：用户持续侮辱、贬低、骚扰、不尊重角色明确边界或越界要求，让角色明确不悦并决定退出；
               允许不先警告直接退出；普通剧情冲突、纠错设定、开玩笑或一次性争论不算；
            4) 不要替用户决定行动，不要因为“对话聊了很久”而结束，不要为了制造戏剧性而结束；
            5) 不确定时 shouldEnd=false, endType=NONE；结束摘要必须是角色已离场的简短原因，不要编造未发生剧情。
            """;

    private final RoleplayWorkspaceStructuredClient structuredClient;
    private final RoleplaySessionEndProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入禁思考结构化客户端、判定配置与 JSON 解析。 */
    public RoleplayConversationEndJudge(RoleplayWorkspaceStructuredClient structuredClient,
                                        RoleplaySessionEndProperties properties,
                                        ObjectMapper objectMapper) {
        this.structuredClient = structuredClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 判定是否结束；仅当 shouldEnd=true、类型合法且置信度达到阈值时返回结果。 */
    public Optional<RoleplayEndDecision> decide(RoleplaySession session, String userPrompt,
                                                String finalReply, String dialogueHistory) {
        String mode = RoleplayConversationMode.normalizeOrDefault(session.getConversationMode());
        String prompt = buildPrompt(session, mode, userPrompt, finalReply, dialogueHistory);
        RoleplayEndDecision raw = structuredClient.callAndParse(
                RoleplayWorkspaceStructuredClient.ROLE_REVIEW, SYSTEM, prompt,
                RoleplayEndDecision.class, SCHEMA);
        if (raw == null || !Boolean.TRUE.equals(raw.shouldEnd())) {
            return Optional.empty();
        }
        String endType = normalizeEndType(raw.endType());
        if (endType == null) {
            return Optional.empty();
        }
        double confidence = raw.confidence() == null ? 0.0 : raw.confidence();
        if (confidence < properties.getConfidenceThreshold()) {
            log.debug("角色结束判定置信度不足 sessionId={} type={} confidence={} threshold={}",
                    session.getId(), endType, confidence, properties.getConfidenceThreshold());
            return Optional.empty();
        }
        String reason = truncate(raw.reason(), 200);
        String summary = truncate(raw.summary(), 120);
        if (!StringUtils.hasText(summary)) {
            summary = StringUtils.hasText(reason) ? reason : "对方结束了这次对话";
        }
        return Optional.of(new RoleplayEndDecision(true, endType, reason, summary, confidence));
    }

    /** 拼判定输入：模式、角色卡、历史、本轮发言/最终回复。 */
    private String buildPrompt(RoleplaySession session, String mode, String userPrompt,
                               String finalReply, String dialogueHistory) {
        StringBuilder text = new StringBuilder();
        text.append("【会话模式】").append(mode).append('\n');
        text.append("【已进行角色回合】").append(session.getTurnCount() == null ? 0 : session.getTurnCount())
                .append("（本轮为下一回合）\n\n");
        text.append("【角色卡】\n").append(cardText(session.getCardSnapshot(), mode)).append("\n\n");
        text.append("【最近对话】\n")
                .append(truncate(dialogueHistory, properties.getMaxDialogueChars())).append("\n\n");
        text.append("【本轮用户发言】\n").append(truncate(userPrompt, 2000)).append("\n\n");
        text.append("【本轮角色最终回复】\n").append(truncate(finalReply, 3000)).append("\n\n");
        text.append("【输出 schema】\n").append(SCHEMA);
        return text.toString();
    }

    /** 从卡快照提取判定所需人设字段；陪伴模式省略场景。 */
    private String cardText(String cardJson, String mode) {
        try {
            JsonNode root = objectMapper.readTree(cardJson == null ? "{}" : cardJson);
            JsonNode data = root.has("data") ? root.path("data") : root;
            StringBuilder text = new StringBuilder();
            append(text, "姓名", data.path("name").asText(""));
            append(text, "人设", data.path("description").asText(""));
            append(text, "性格", data.path("personality").asText(""));
            if (!RoleplayConversationMode.COMPANION.equals(mode)) {
                append(text, "场景", data.path("scenario").asText(""));
            }
            append(text, "系统指令", data.path("system_prompt").asText(""));
            return text.toString();
        } catch (Exception exception) {
            return "（角色卡解析失败）";
        }
    }

    private void append(StringBuilder text, String label, String value) {
        if (StringUtils.hasText(value)) {
            text.append(label).append("：").append(value).append('\n');
        }
    }

    private String normalizeEndType(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if ("NATURAL_EXIT".equals(value) || "BOUNDARY_EXIT".equals(value)) {
            return value;
        }
        return null;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String text = value.trim();
        return text.length() <= max ? text : text.substring(0, max);
    }
}
