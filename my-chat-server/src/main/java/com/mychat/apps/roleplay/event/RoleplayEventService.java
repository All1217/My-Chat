package com.mychat.apps.roleplay.event;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayEvent;
import com.mychat.apps.roleplay.mapper.RoleplayEventMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 角色扮演事件账本：只追加，供复盘与未来状态推导。 */
@Service
public class RoleplayEventService {

    public static final String SESSION_STARTED = "SESSION_STARTED";
    public static final String SESSION_ENDED = "SESSION_ENDED";
    public static final String TURN_COMPLETED = "TURN_COMPLETED";
    public static final String GUARDRAIL_INPUT = "GUARDRAIL_INPUT";
    public static final String GUARDRAIL_OUTPUT = "GUARDRAIL_OUTPUT";
    public static final String EVALUATION_COMPLETED = "EVALUATION_COMPLETED";
    public static final String KNOWLEDGE_RETRIEVED = "KNOWLEDGE_RETRIEVED";
    public static final String KNOWLEDGE_RETRIEVAL_FAILED = "KNOWLEDGE_RETRIEVAL_FAILED";
    public static final String KNOWLEDGE_FILTERED = "KNOWLEDGE_FILTERED";
    public static final String LORE_TRIGGERED = "LORE_TRIGGERED";

    private final RoleplayEventMapper mapper;
    private final ObjectMapper objectMapper;

    /** 注入 Mapper 与 JSON 编解码。 */
    public RoleplayEventService(RoleplayEventMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /** 追加一条事件；payload 为空时写 {}。 */
    public void record(String sessionId, String eventType, Integer turnNo, Map<String, Object> payload) {
        RoleplayEvent event = new RoleplayEvent();
        event.setId(UUID.randomUUID().toString().replace("-", ""));
        event.setSessionId(sessionId);
        event.setEventType(eventType);
        event.setTurnNo(turnNo);
        event.setPayload(write(payload == null ? Map.of() : payload));
        mapper.insert(event);
    }

    /** 会话内 guardrail 命中次数，供评估的确定性边界降分。 */
    public int countGuardrail(String sessionId) {
        LambdaQueryWrapper<RoleplayEvent> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayEvent::getSessionId, sessionId)
                .likeRight(RoleplayEvent::getEventType, "GUARDRAIL_");
        return Math.toIntExact(mapper.selectCount(query));
    }

    /** 会话事件列表（按时间升序）。 */
    public List<RoleplayEvent> list(String sessionId) {
        LambdaQueryWrapper<RoleplayEvent> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayEvent::getSessionId, sessionId)
                .orderByAsc(RoleplayEvent::getCreatedAt);
        return mapper.selectList(query);
    }

    /** 事件摘要，供前端调试/复盘。 */
    public List<Map<String, Object>> summary(String sessionId) {
        return list(sessionId).stream().map(event -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", event.getEventType());
            row.put("turnNo", event.getTurnNo());
            row.put("payload", read(event.getPayload()));
            row.put("createdAt", event.getCreatedAt());
            return row;
        }).toList();
    }

    /** JSON 序列化。 */
    private String write(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new IllegalStateException("事件 payload 序列化失败", exception);
        }
    }

    /** JSON 反序列化；失败返回空 Map。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(String json) {
        try {
            return json == null || json.isBlank() ? Map.of() : objectMapper.readValue(json, Map.class);
        } catch (Exception exception) {
            return Map.of();
        }
    }
}
