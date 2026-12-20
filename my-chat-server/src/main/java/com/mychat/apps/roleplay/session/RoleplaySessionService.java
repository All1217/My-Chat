package com.mychat.apps.roleplay.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionStartRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;
import com.mychat.apps.roleplay.entity.po.RoleplayCharacter;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionDetailVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionVO;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.mapper.RoleplaySessionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 角色 1:N 会话：创建、开场白、列表、结束与消息读取。 */
@Slf4j
@Service
public class RoleplaySessionService {

    private static final String ACTIVE = "ACTIVE";
    private static final String ENDED = "ENDED";
    private static final String SCHEMA_VERSION = "rp-card-v1";

    private final RoleplaySessionMapper mapper;
    private final RoleplayCharacterService characterService;
    private final RoleplayEventService eventService;
    private final SessionService sessionService;
    private final ObjectMapper objectMapper;

    /** 注入会话 Mapper、角色服务、事件账本、Session Memory 与 JSON 编解码。 */
    public RoleplaySessionService(RoleplaySessionMapper mapper,
                                  RoleplayCharacterService characterService,
                                  RoleplayEventService eventService,
                                  SessionService sessionService,
                                  ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.characterService = characterService;
        this.eventService = eventService;
        this.sessionService = sessionService;
        this.objectMapper = objectMapper;
    }

    /** 为角色开新会话；id 即 conversationId。 */
    public RoleplaySessionDetailVO start(String characterId) {
        // 兼容旧内部调用：剧情模式但允许旧数据没有用户身份
        return start(characterId, null, true);
    }

    /** 为角色开新会话（新接口）：STORY 强制用户身份；COMPANION 可选填用户人设。 */
    public RoleplaySessionDetailVO start(String characterId, RoleplaySessionStartRequest request) {
        return start(characterId, request, false);
    }

    /** 创建会话核心：按模式决定开场白、身份与 Session Memory 初始化。 */
    private RoleplaySessionDetailVO start(String characterId, RoleplaySessionStartRequest request,
                                          boolean legacyNoPersonaAllowed) {
        RoleplayCharacter character = characterService.require(characterId);
        String mode = RoleplayConversationMode.normalize(
                request == null ? null : request.conversationMode());
        RoleplayUserPersona persona = null;
        if (RoleplayConversationMode.STORY.equals(mode)) {
            if (request != null && request.userPersona() != null) {
                persona = request.userPersona().validated();
            } else if (!legacyNoPersonaAllowed) {
                throw new IllegalArgumentException("剧情模式必须填写你的身份（称呼、身份）");
            }
        } else if (request != null && request.userPersona() != null) {
            persona = request.userPersona().validatedOptional();
        }
        RoleplaySession session = new RoleplaySession();
        session.setId("rps_" + UUID.randomUUID().toString().replace("-", ""));
        session.setConversationId(session.getId());
        session.setCharacterId(character.getId());
        session.setUserKey("default");
        session.setTitle("《" + character.getName() + "》· #" + (countByCharacter(characterId) + 1));
        session.setStatus(ACTIVE);
        session.setTurnCount(0);
        session.setCardSnapshot(character.getCardJson());
        session.setSchemaVersion(SCHEMA_VERSION);
        // 会话创建时冻结角色当前篇章；之后角色变更不回溯，会话内可覆盖
        session.setStoryArc(RoleplayArcRules.normalize(character.getCurrentArc()));
        session.setConversationMode(mode);
        session.setUserPersona(writePersona(persona));
        // 自由陪伴模式严格无开场白；剧情模式沿用角色卡 firstMessage
        session.setOpeningMessage(RoleplayConversationMode.STORY.equals(mode)
                ? firstMessage(character.getCardJson()) : "");
        session.setStartedAt(LocalDateTime.now());
        mapper.insert(session);

        // Session Memory：陪伴模式只建空会话（用户先发言）；剧情模式写入开场白
        try {
            sessionService.findOrCreate(CreateSessionRequest.builder().id(session.getId()).build());
            if (RoleplayConversationMode.STORY.equals(mode)
                    && StringUtils.hasText(session.getOpeningMessage())) {
                sessionService.appendMessage(session.getId(),
                        new AssistantMessage(session.getOpeningMessage()));
            }
        } catch (Exception exception) {
            log.warn("初始化会话记忆失败 sessionId={}: {}", session.getId(), exception.getMessage());
        }
        Map<String, Object> startedPayload = new LinkedHashMap<>();
        startedPayload.put("characterId", character.getId());
        startedPayload.put("characterName", character.getName());
        startedPayload.put("storyArc", session.getStoryArc());
        startedPayload.put("conversationMode", mode);
        startedPayload.put("hasUserPersona", persona != null);
        eventService.record(session.getId(), RoleplayEventService.SESSION_STARTED, 0, startedPayload);
        return detail(session.getId());
    }

    /** 会话模式（旧数据缺省 STORY）。 */
    public String conversationMode(RoleplaySession session) {
        return RoleplayConversationMode.normalizeOrDefault(
                session == null ? null : session.getConversationMode());
    }

    /** 解析会话用户身份快照；无/损坏返回 null。 */
    public RoleplayUserPersona userPersona(RoleplaySession session) {
        if (session == null || !StringUtils.hasText(session.getUserPersona())) {
            return null;
        }
        try {
            return objectMapper.readValue(session.getUserPersona(), RoleplayUserPersona.class);
        } catch (Exception exception) {
            log.warn("解析会话用户身份失败 sessionId={}: {}", session.getId(), exception.getMessage());
            return null;
        }
    }

    /** 会话生效篇章；旧会话空值归一为 ALL。 */
    public String storyArc(String sessionId) {
        return RoleplayArcRules.normalize(require(sessionId).getStoryArc());
    }

    /** 覆盖会话篇章；仅 ACTIVE 会话可改（ENDED 抛 IllegalStateException → 409），只影响后续轮次。 */
    public String updateStoryArc(String sessionId, String arc) {
        RoleplaySession session = requireActive(sessionId);
        String normalized = RoleplayArcRules.validate(arc);
        session.setStoryArc(normalized);
        mapper.updateById(session);
        return normalized;
    }

    /** 角色下的会话列表（新→旧）。 */
    public List<RoleplaySessionVO> listByCharacter(String characterId) {
        LambdaQueryWrapper<RoleplaySession> query = new LambdaQueryWrapper<>();
        query.eq(RoleplaySession::getCharacterId, characterId)
                .orderByDesc(RoleplaySession::getStartedAt);
        return mapper.selectList(query).stream().map(this::toVO).toList();
    }

    /** 会话详情。 */
    public RoleplaySessionDetailVO detail(String sessionId) {
        RoleplaySession session = require(sessionId);
        return new RoleplaySessionDetailVO(
                toVO(session),
                characterService.detail(session.getCharacterId()),
                null);
    }

    /** 取会话；不存在抛 400。 */
    public RoleplaySession require(String sessionId) {
        RoleplaySession session = mapper.selectById(sessionId);
        if (session == null) {
            throw new IllegalArgumentException("会话不存在");
        }
        return session;
    }

    /** 只允许 ACTIVE 会话继续对话。 */
    public RoleplaySession requireActive(String sessionId) {
        RoleplaySession session = require(sessionId);
        if (!ACTIVE.equals(session.getStatus())) {
            throw new IllegalStateException("会话已结束，请新开会话");
        }
        return session;
    }

    /** 结束会话；重复结束幂等。 */
    public RoleplaySessionVO end(String sessionId) {
        RoleplaySession session = require(sessionId);
        if (ACTIVE.equals(session.getStatus())) {
            session.setStatus(ENDED);
            session.setEndedAt(LocalDateTime.now());
            session.setEndedBy(RoleplaySessionEnd.ENDED_BY_USER);
            session.setEndReason(RoleplaySessionEnd.REASON_USER_MANUAL);
            session.setEndSummary(null);
            mapper.updateById(session);
            eventService.record(sessionId, RoleplayEventService.SESSION_ENDED,
                    session.getTurnCount(), Map.of(
                            "endedBy", RoleplaySessionEnd.ENDED_BY_USER,
                            "endReason", RoleplaySessionEnd.REASON_USER_MANUAL));
        }
        return toVO(session);
    }

    /**
     * 角色主动结束对话：自然离场或边界退出；只允许 ACTIVE → ENDED 一次，幂等。
     *
     * @return true=本次成功锁定会话；false=会话已结束/不存在
     */
    public boolean endByCharacter(String sessionId, String endType, String summary) {
        RoleplaySession session = require(sessionId);
        if (!ACTIVE.equals(session.getStatus())) {
            return false;
        }
        String reason = RoleplaySessionEnd.normalizeCharacterExitType(endType);
        String cleanSummary = truncateText(summary, 300);
        session.setStatus(ENDED);
        session.setEndedAt(LocalDateTime.now());
        session.setEndedBy(RoleplaySessionEnd.ENDED_BY_CHARACTER);
        session.setEndReason(reason);
        session.setEndSummary(StringUtils.hasText(cleanSummary) ? cleanSummary : "对方结束了这次对话");
        mapper.updateById(session);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("endedBy", RoleplaySessionEnd.ENDED_BY_CHARACTER);
        payload.put("endReason", reason);
        payload.put("endSummary", session.getEndSummary());
        eventService.record(sessionId, RoleplayEventService.SESSION_ENDED,
                session.getTurnCount(), payload);
        return true;
    }

    /** 一轮结束后累加 turn_count。 */
    public void touchTurn(String sessionId) {
        RoleplaySession session = mapper.selectById(sessionId);
        if (session == null) {
            return;
        }
        session.setTurnCount((session.getTurnCount() == null ? 0 : session.getTurnCount()) + 1);
        session.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(session);
    }

    /** 把最新评估挂到会话上。 */
    public void attachEvaluation(String sessionId, String evaluationId) {
        RoleplaySession session = require(sessionId);
        session.setEvaluationId(evaluationId);
        session.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(session);
    }

    /** 会话消息：直接从 Session Memory 读，供对话页与评估共用。 */
    public List<RoleplayMessageVO> messages(String sessionId) {
        require(sessionId);
        List<Message> messages = sessionService.getActiveMessages(sessionId);
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        List<RoleplayMessageVO> result = new java.util.ArrayList<>();
        for (Message message : messages) {
            String role = message.getMessageType() == null ? "USER" : message.getMessageType().name();
            if ("SYSTEM".equals(role)) {
                continue;
            }
            String text = message.getText() == null ? "" : message.getText();
            result.add(new RoleplayMessageVO(result.size(), role, text));
        }
        return result;
    }

    /** 会话冻结的卡快照 JSON。 */
    public String cardSnapshot(String sessionId) {
        return require(sessionId).getCardSnapshot();
    }

    /** 会话标题。 */
    public String title(String sessionId) {
        return require(sessionId).getTitle();
    }

    /** 修改会话标题：去空白后 1–100 字；任意状态会话都可改，仅影响标题展示。 */
    public RoleplaySessionVO updateTitle(String sessionId, String title) {
        RoleplaySession session = require(sessionId);
        String cleaned = title == null ? "" : title.trim();
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("会话标题不能为空");
        }
        if (cleaned.length() > 100) {
            throw new IllegalArgumentException("会话标题不能超过 100 字");
        }
        session.setTitle(cleaned);
        mapper.updateById(session);
        return toVO(session);
    }

    /** 角色名（归档也可读）。 */
    private String characterName(String characterId) {
        return characterService.name(characterId);
    }

    /** 该角色的会话数。 */
    private long countByCharacter(String characterId) {
        LambdaQueryWrapper<RoleplaySession> query = new LambdaQueryWrapper<>();
        query.eq(RoleplaySession::getCharacterId, characterId);
        return mapper.selectCount(query);
    }

    /** 实体转摘要 VO。 */
    private RoleplaySessionVO toVO(RoleplaySession session) {
        return new RoleplaySessionVO(
                session.getId(),
                session.getCharacterId(),
                characterName(session.getCharacterId()),
                session.getTitle(),
                session.getStatus(),
                session.getTurnCount(),
                session.getOpeningMessage(),
                session.getEvaluationId(),
                conversationMode(session),
                userPersona(session),
                session.getEndedBy(),
                session.getEndReason(),
                session.getEndSummary(),
                session.getStartedAt(),
                session.getEndedAt());
    }

    /** 截断结束摘要。 */
    private String truncateText(String value, int max) {
        if (value == null) {
            return "";
        }
        String text = value.trim();
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** 序列化用户身份；null 返回 null（JSONB 列存 NULL）。 */
    private String writePersona(RoleplayUserPersona persona) {
        if (persona == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(persona);
        } catch (Exception exception) {
            throw new IllegalStateException("用户身份序列化失败", exception);
        }
    }

    /** 从卡片 JSON 取 first_mes。 */
    private String firstMessage(String cardJson) {
        try {
            JsonNode root = objectMapper.readTree(cardJson == null ? "{}" : cardJson);
            JsonNode data = root.has("data") ? root.path("data") : root;
            JsonNode value = data.get("first_mes");
            return value == null || value.isNull() ? "" : value.asText("");
        } catch (Exception exception) {
            return "";
        }
    }
}
