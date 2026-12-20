package com.mychat.apps.roleplay.character;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayCharacter;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.mapper.RoleplayCharacterMapper;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 角色卡 CRUD、模板与卡片 JSON 编解码。 */
@Service
public class RoleplayCharacterService {

    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String SOURCE_USER = "USER";
    private static final String SOURCE_TEMPLATE = "TEMPLATE";
    private static final String SCHEMA_VERSION = "rp-card-v1";

    private final RoleplayCharacterMapper mapper;
    private final RoleplayCardValidator validator;
    private final RoleplayCardGuard guard;
    private final ObjectMapper objectMapper;

    /** 注入 Mapper、校验、guard 与 JSON 编解码。 */
    public RoleplayCharacterService(RoleplayCharacterMapper mapper,
                                    RoleplayCardValidator validator,
                                    RoleplayCardGuard guard,
                                    ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.validator = validator;
        this.guard = guard;
        this.objectMapper = objectMapper;
    }

    /** 角色库列表（仅用户角色）；keyword 匹配名称与简介。内置模板由 templates() 单独提供。 */
    public List<RoleplayCardVO> list(String keyword) {
        LambdaQueryWrapper<RoleplayCharacter> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayCharacter::getStatus, STATUS_ACTIVE)
                .eq(RoleplayCharacter::getSource, SOURCE_USER);
        if (StringUtils.hasText(keyword)) {
            String value = keyword.trim();
            query.and(w -> w.like(RoleplayCharacter::getName, value)
                    .or().like(RoleplayCharacter::getSummary, value));
        }
        query.orderByDesc(RoleplayCharacter::getUpdatedAt);
        // 内存兜底：历史/异常 source 不混入“我的角色”
        return mapper.selectList(query).stream()
                .filter(character -> SOURCE_USER.equals(character.getSource()))
                .map(this::toVO)
                .toList();
    }

    /** 取启用角色；不存在/已归档抛 400。 */
    public RoleplayCharacter require(String id) {
        RoleplayCharacter character = mapper.selectById(id);
        if (character == null || !STATUS_ACTIVE.equals(character.getStatus())) {
            throw new IllegalArgumentException("角色不存在或已归档");
        }
        return character;
    }

    /** 角色详情。 */
    public RoleplayCardVO detail(String id) {
        return toVO(require(id));
    }

    /** 角色名；归档或不存在也能返回，供历史会话展示。 */
    public String name(String id) {
        RoleplayCharacter character = id == null ? null : mapper.selectById(id);
        return character == null ? "未知角色" : character.getName();
    }

    /** 新建用户角色。 */
    @Transactional
    public RoleplayCardVO create(RoleplayCardRequest request) {
        validator.validate(request);
        guard.check(request);
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId(newId());
        character.setSource(SOURCE_USER);
        character.setStatus(STATUS_ACTIVE);
        character.setSchemaVersion(SCHEMA_VERSION);
        character.setCardVersion(1);
        character.setCurrentArc(RoleplayArcRules.ALL);
        fill(character, request);
        mapper.insert(character);
        return toVO(character);
    }

    /** 角色当前篇章；旧数据/空值归一为 ALL。 */
    public String currentArc(String id) {
        return RoleplayArcRules.normalize(require(id).getCurrentArc());
    }

    /** 设置角色当前篇章；仅影响之后新建的会话，不回溯已有会话；内置模板只读。 */
    @Transactional
    public String updateCurrentArc(String id, String arc) {
        RoleplayCharacter character = require(id);
        if (SOURCE_TEMPLATE.equals(character.getSource()) || character.getBuiltinKey() != null) {
            throw new IllegalArgumentException("内置模板只读，请先复制为我的角色");
        }
        String normalized = RoleplayArcRules.validate(arc);
        character.setCurrentArc(normalized);
        mapper.updateById(character);
        return normalized;
    }

    /** 编辑用户角色；内置模板只读。 */
    @Transactional
    public RoleplayCardVO update(String id, RoleplayCardRequest request) {
        RoleplayCharacter character = require(id);
        if (SOURCE_TEMPLATE.equals(character.getSource()) || character.getBuiltinKey() != null) {
            throw new IllegalArgumentException("内置模板只读，请先复制为我的角色");
        }
        validator.validate(request);
        guard.check(request);
        // 前端表单不认识的历史扩展字段原样保留，避免改卡即丢 CCv2 兼容数据
        RoleplayCardRequest effective = request.extensions() == null
                ? new RoleplayCardRequest(request.name(), request.tagline(), request.description(),
                request.personality(), request.scenario(), request.firstMessage(),
                request.exampleDialogue(), request.systemPrompt(), request.tags(),
                request.avatarUrl(), existingExtensions(character))
                : request;
        fill(character, effective);
        character.setCardVersion(Math.max(1, character.getCardVersion()) + 1);
        mapper.updateById(character);
        return toVO(character);
    }

    /** 归档（软删）；内置模板不允许归档。 */
    @Transactional
    public void archive(String id) {
        RoleplayCharacter character = require(id);
        if (character.getBuiltinKey() != null) {
            throw new IllegalArgumentException("内置模板不能删除");
        }
        character.setStatus("ARCHIVED");
        mapper.updateById(character);
    }

    /** 内置模板列表。 */
    public List<RoleplayCardVO> templates() {
        LambdaQueryWrapper<RoleplayCharacter> query = new LambdaQueryWrapper<>();
        query.isNotNull(RoleplayCharacter::getBuiltinKey)
                .eq(RoleplayCharacter::getStatus, STATUS_ACTIVE)
                .orderByAsc(RoleplayCharacter::getName);
        return mapper.selectList(query).stream().map(this::toVO).toList();
    }

    /** 复制模板为用户角色。 */
    @Transactional
    public RoleplayCardVO copyTemplate(String builtinKey) {
        LambdaQueryWrapper<RoleplayCharacter> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayCharacter::getBuiltinKey, builtinKey)
                .eq(RoleplayCharacter::getStatus, STATUS_ACTIVE)
                .last("LIMIT 1");
        RoleplayCharacter template = mapper.selectOne(query);
        if (template == null) {
            throw new IllegalArgumentException("模板不存在");
        }
        RoleplayCardVO card = toVO(template);
        RoleplayCardRequest request = new RoleplayCardRequest(
                card.name() + "（副本）", card.tagline(), card.description(), card.personality(),
                card.scenario(), card.firstMessage(), card.exampleDialogue(), card.systemPrompt(),
                card.tags(), card.avatarUrl(), Map.of());
        return create(request);
    }

    /** 幂等写入内置模板；已存在则跳过。 */
    @Transactional
    public void seedBuiltin(String key, RoleplayCardRequest request) {
        LambdaQueryWrapper<RoleplayCharacter> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayCharacter::getBuiltinKey, key).last("LIMIT 1");
        if (mapper.selectOne(query) != null) {
            return;
        }
        validator.validate(request);
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId(newId());
        character.setSource(SOURCE_TEMPLATE);
        character.setBuiltinKey(key);
        character.setStatus(STATUS_ACTIVE);
        character.setSchemaVersion(SCHEMA_VERSION);
        character.setCardVersion(1);
        character.setCurrentArc(RoleplayArcRules.ALL);
        fill(character, request);
        mapper.insert(character);
    }

    /** 把请求字段写入实体（含卡片 JSON、标签、摘要）。 */
    private void fill(RoleplayCharacter character, RoleplayCardRequest request) {
        character.setName(request.name().trim());
        character.setSummary(summary(request.description()));
        character.setTags(writeJson(request.tags() == null ? List.of() : request.tags()));
        character.setAvatarUrl(StringUtils.hasText(request.avatarUrl())
                ? request.avatarUrl().trim() : null);
        character.setCardJson(writeCard(request));
        character.setSchemaVersion(SCHEMA_VERSION);
    }

    /** 组装 V2 兼容形卡片 JSON。 */
    private String writeCard(RoleplayCardRequest request) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", request.name().trim());
        data.put("tagline", text(request.tagline()));
        data.put("description", request.description().trim());
        data.put("personality", text(request.personality()));
        data.put("scenario", text(request.scenario()));
        data.put("first_mes", request.firstMessage().trim());
        data.put("mes_example", text(request.exampleDialogue()));
        data.put("system_prompt", text(request.systemPrompt()));
        data.put("tags", request.tags() == null ? List.of() : request.tags());
        data.put("extensions", request.extensions() == null ? Map.of() : request.extensions());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("spec", "mychat_card_v1");
        root.put("spec_version", "1.0");
        root.put("data", data);
        return writeJson(root);
    }

    /** 实体转 VO；解析失败时回退到列字段。 */
    private RoleplayCardVO toVO(RoleplayCharacter character) {
        JsonNode data = cardData(character.getCardJson());
        List<String> tags = readTags(character.getTags());
        return new RoleplayCardVO(
                character.getId(),
                character.getName(),
                textNode(data, "tagline", ""),
                character.getSummary(),
                textNode(data, "description", ""),
                textNode(data, "personality", ""),
                textNode(data, "scenario", ""),
                textNode(data, "first_mes", ""),
                textNode(data, "mes_example", ""),
                textNode(data, "system_prompt", ""),
                tags,
                character.getAvatarUrl(),
                character.getSource(),
                character.getBuiltinKey(),
                character.getStatus(),
                character.getCardVersion(),
                character.getCreatedAt(),
                character.getUpdatedAt());
    }

    /** 取卡片 data 节点；兼容直接平铺。 */
    private JsonNode cardData(String cardJson) {
        try {
            JsonNode root = objectMapper.readTree(cardJson == null ? "{}" : cardJson);
            return root.has("data") ? root.path("data") : root;
        } catch (Exception exception) {
            return objectMapper.createObjectNode();
        }
    }

    /** 读取已有 extensions；解析失败返回空 Map，保证更新可用。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> existingExtensions(RoleplayCharacter character) {
        JsonNode node = cardData(character.getCardJson()).get("extensions");
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, Map.class);
    }

    /** 读文本字段。 */
    private String textNode(JsonNode node, String field, String fallback) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? fallback : value.asText("");
    }

    /** 解析标签数组。 */
    private List<String> readTags(String json) {
        try {
            if (!StringUtils.hasText(json)) {
                return List.of();
            }
            JsonNode node = objectMapper.readTree(json);
            List<String> tags = new ArrayList<>();
            if (node.isArray()) {
                node.forEach(item -> tags.add(item.asText("")));
            }
            return tags;
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 生成一句话摘要。 */
    private String summary(String description) {
        String text = description == null ? "" : description.replaceAll("[#*`>\\-]", "").trim();
        return text.length() <= 120 ? text : text.substring(0, 120) + "…";
    }

    /** 空值转空串。 */
    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    /** JSON 序列化，失败抛业务异常。 */
    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("角色卡 JSON 序列化失败", exception);
        }
    }

    /** 32 位无连字符 UUID。 */
    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
