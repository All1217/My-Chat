package com.mychat.apps.roleplay.lorebook;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayLorebookEntry;
import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import com.mychat.apps.roleplay.mapper.RoleplayLorebookEntryMapper;
import com.mychat.apps.roleplay.safety.GuardVerdict;
import com.mychat.apps.roleplay.safety.RoleplayGuardException;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 世界书条目 CRUD、校验与内容 guard。 */
@Service
public class RoleplayLorebookService {

    public static final String POSITION_BEFORE = "BEFORE_ROLE";
    public static final String POSITION_AFTER = "AFTER_ROLE";
    private static final int DEFAULT_PRIORITY = 100;
    private static final int MAX_ENTRIES_PER_CHARACTER = 200;
    private static final int MAX_KEYS = 20;
    private static final int MAX_KEY_CHARS = 40;
    private static final int MAX_CONTENT_CHARS = 2000;

    private final RoleplayLorebookEntryMapper mapper;
    private final RoleplayCharacterService characterService;
    private final RoleplayGuardRules guardRules;
    private final ObjectMapper objectMapper;

    /** 注入 Mapper、角色校验、guard 与 JSON 编解码。 */
    public RoleplayLorebookService(RoleplayLorebookEntryMapper mapper,
                                   RoleplayCharacterService characterService,
                                   RoleplayGuardRules guardRules,
                                   ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.characterService = characterService;
        this.guardRules = guardRules;
        this.objectMapper = objectMapper;
    }

    /** 角色世界书列表（含禁用行，按优先级降序）。 */
    public List<RoleplayLorebookEntryVO> list(String characterId) {
        characterService.require(characterId);
        return listRows(characterId, false, null);
    }

    /** 启用条目（兼容旧调用）：只返回 ALL 通用篇章。 */
    public List<RoleplayLorebookEntryVO> listEnabled(String characterId) {
        return listEnabled(characterId, RoleplayArcRules.ALL);
    }

    /** 指定章节下启用的条目：当前篇章 + ALL 通用；供关键词匹配。不重复校验角色，供装配器热路径使用。 */
    public List<RoleplayLorebookEntryVO> listEnabled(String characterId, String effectiveArc) {
        return listRows(characterId, true, RoleplayArcRules.normalize(effectiveArc));
    }

    /** 新增条目。 */
    @Transactional
    public RoleplayLorebookEntryVO create(String characterId, RoleplayLorebookEntryRequest request) {
        characterService.require(characterId);
        Normalized normalized = validate(request);
        if (countByCharacter(characterId) >= MAX_ENTRIES_PER_CHARACTER) {
            throw new IllegalArgumentException("单个角色最多配置 " + MAX_ENTRIES_PER_CHARACTER + " 条世界书");
        }
        RoleplayLorebookEntry row = new RoleplayLorebookEntry();
        row.setId(newId());
        row.setCharacterId(characterId);
        fill(row, normalized);
        mapper.insert(row);
        return toVO(row);
    }

    /** 编辑条目。 */
    @Transactional
    public RoleplayLorebookEntryVO update(String entryId, RoleplayLorebookEntryRequest request) {
        RoleplayLorebookEntry row = require(entryId);
        characterService.require(row.getCharacterId());
        Normalized normalized = validate(request);
        fill(row, normalized);
        mapper.updateById(row);
        return toVO(row);
    }

    /** 删除条目。 */
    @Transactional
    public void delete(String entryId) {
        require(entryId);
        mapper.deleteById(entryId);
    }

    /** 取条目，不存在抛 400。 */
    public RoleplayLorebookEntry require(String entryId) {
        RoleplayLorebookEntry row = mapper.selectById(entryId);
        if (row == null) {
            throw new IllegalArgumentException("世界书条目不存在");
        }
        return row;
    }

    /** 校验并归一化请求；内容违规抛 422。 */
    private Normalized validate(RoleplayLorebookEntryRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("世界书条目不能为空");
        }
        if (request.keys() == null || request.keys().isEmpty()) {
            throw new IllegalArgumentException("至少填写一个关键词");
        }
        if (request.keys().size() > MAX_KEYS) {
            throw new IllegalArgumentException("关键词最多 " + MAX_KEYS + " 个");
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String raw : request.keys()) {
            String key = raw == null ? "" : raw.trim();
            if (key.isEmpty()) {
                continue;
            }
            if (key.length() > MAX_KEY_CHARS) {
                throw new IllegalArgumentException("单个关键词不能超过 " + MAX_KEY_CHARS + " 字");
            }
            keys.add(key);
        }
        if (keys.isEmpty()) {
            throw new IllegalArgumentException("至少填写一个有效关键词");
        }
        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("条目内容不能为空");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw new IllegalArgumentException("条目内容不能超过 " + MAX_CONTENT_CHARS + " 字");
        }
        int priority = request.priority() == null ? DEFAULT_PRIORITY : request.priority();
        if (priority < 0 || priority > 1000) {
            throw new IllegalArgumentException("优先级须在 0–1000 之间");
        }
        String position = StringUtils.hasText(request.position())
                ? request.position().trim() : POSITION_AFTER;
        if (!POSITION_BEFORE.equals(position) && !POSITION_AFTER.equals(position)) {
            throw new IllegalArgumentException("注入位置仅支持 BEFORE_ROLE / AFTER_ROLE");
        }
        boolean enabled = request.enabled() == null || request.enabled();
        String arc = RoleplayArcRules.validate(request.arc());
        GuardVerdict verdict = guardRules.checkKnowledge(String.join(" ", keys) + "\n" + content);
        if (!verdict.allowed()) {
            throw new RoleplayGuardException(verdict.rule(), verdict.message());
        }
        return new Normalized(new ArrayList<>(keys), content, priority, position, enabled, arc);
    }

    /** 把归一化值写入实体。 */
    private void fill(RoleplayLorebookEntry row, Normalized normalized) {
        row.setKeys(writeKeys(normalized.keys()));
        row.setContent(normalized.content());
        row.setPriority(normalized.priority());
        row.setPosition(normalized.position());
        row.setEnabled(normalized.enabled());
        row.setArc(normalized.arc());
    }

    /** 查询行；onlyEnabled 用于触发路径，有效篇章非空时只取当前篇章 + ALL。 */
    private List<RoleplayLorebookEntryVO> listRows(String characterId, boolean onlyEnabled, String effectiveArc) {
        LambdaQueryWrapper<RoleplayLorebookEntry> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayLorebookEntry::getCharacterId, characterId);
        if (onlyEnabled) {
            query.eq(RoleplayLorebookEntry::getEnabled, Boolean.TRUE);
            if (effectiveArc != null) {
                String arc = RoleplayArcRules.normalize(effectiveArc);
                query.and(w -> w.eq(RoleplayLorebookEntry::getArc, arc)
                        .or().eq(RoleplayLorebookEntry::getArc, RoleplayArcRules.ALL));
            }
        }
        query.orderByDesc(RoleplayLorebookEntry::getPriority)
                .orderByAsc(RoleplayLorebookEntry::getId);
        List<RoleplayLorebookEntry> rows = mapper.selectList(query);
        List<RoleplayLorebookEntryVO> result = new ArrayList<>();
        if (rows == null) {
            return result;
        }
        for (RoleplayLorebookEntry row : rows) {
            // 内存兜底：旧行/非 SQL 过滤结果同样按篇章收窄
            if (onlyEnabled && effectiveArc != null
                    && !RoleplayArcRules.matches(row.getArc(), effectiveArc)) {
                continue;
            }
            result.add(toVO(row));
        }
        return result;
    }

    /** 角色条目数。 */
    private long countByCharacter(String characterId) {
        LambdaQueryWrapper<RoleplayLorebookEntry> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayLorebookEntry::getCharacterId, characterId);
        Long count = mapper.selectCount(query);
        return count == null ? 0 : count;
    }

    /** 行转 VO，解析 keys JSON。 */
    private RoleplayLorebookEntryVO toVO(RoleplayLorebookEntry row) {
        return new RoleplayLorebookEntryVO(
                row.getId(), row.getCharacterId(), readKeys(row.getKeys()), row.getContent(),
                row.getPriority(), row.getPosition(), row.getEnabled(),
                RoleplayArcRules.normalize(row.getArc()),
                row.getCreatedAt(), row.getUpdatedAt());
    }

    /** 解析 keys JSON，失败返回空列表。 */
    private List<String> readKeys(String json) {
        try {
            if (!StringUtils.hasText(json)) {
                return List.of();
            }
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 序列化 keys。 */
    private String writeKeys(List<String> keys) {
        try {
            return objectMapper.writeValueAsString(keys);
        } catch (Exception exception) {
            throw new IllegalStateException("世界书关键词序列化失败", exception);
        }
    }

    /** 32 位无连字符 UUID。 */
    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 校验后的请求值。 */
    private record Normalized(List<String> keys, String content, int priority,
                              String position, boolean enabled, String arc) {
    }
}
