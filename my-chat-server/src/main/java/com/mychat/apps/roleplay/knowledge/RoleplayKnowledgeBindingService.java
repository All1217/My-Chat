package com.mychat.apps.roleplay.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayKnowledgeBinding;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionKnowledgeVO;
import com.mychat.apps.roleplay.mapper.RoleplayKnowledgeBindingMapper;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.mapper.KnowledgeBaseMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 角色/会话知识库绑定的校验、替换与生效解析。 */
@Service
public class RoleplayKnowledgeBindingService {

    public static final String OWNER_CHARACTER = "CHARACTER";
    public static final String OWNER_SESSION = "SESSION";
    private static final int DEFAULT_PRIORITY = 100;

    private final RoleplayKnowledgeBindingMapper mapper;
    private final RoleplayCharacterService characterService;
    private final RoleplaySessionService sessionService;
    private final KnowledgeBaseMapper knowledgeBaseMapper;

    /** 注入绑定 Mapper、角色/会话校验与知识库查询。 */
    public RoleplayKnowledgeBindingService(RoleplayKnowledgeBindingMapper mapper,
                                           RoleplayCharacterService characterService,
                                           RoleplaySessionService sessionService,
                                           KnowledgeBaseMapper knowledgeBaseMapper) {
        this.mapper = mapper;
        this.characterService = characterService;
        this.sessionService = sessionService;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
    }

    /** 角色绑定列表（含禁用行，按优先级）。 */
    public List<RoleplayKnowledgeBindingVO> listCharacter(String characterId) {
        characterService.require(characterId);
        return list(OWNER_CHARACTER, characterId, false);
    }

    /** 替换角色绑定；空列表表示清空。 */
    @Transactional
    public List<RoleplayKnowledgeBindingVO> replaceCharacter(
            String characterId, RoleplayKnowledgeBindingRequest request) {
        characterService.require(characterId);
        return replace(OWNER_CHARACTER, characterId, request);
    }

    /** 会话级覆盖绑定列表（含禁用行）。 */
    public List<RoleplayKnowledgeBindingVO> listSession(String sessionId) {
        sessionService.require(sessionId);
        return list(OWNER_SESSION, sessionId, false);
    }

    /** 替换会话级覆盖绑定；空列表表示清空并回退角色绑定。 */
    @Transactional
    public List<RoleplayKnowledgeBindingVO> replaceSession(
            String sessionId, RoleplayKnowledgeBindingRequest request) {
        sessionService.require(sessionId);
        return replace(OWNER_SESSION, sessionId, request);
    }

    /** 会话维度视图：角色绑定、会话覆盖与最终生效列表（按会话当前篇章过滤）。 */
    public RoleplaySessionKnowledgeVO sessionKnowledge(String sessionId) {
        var session = sessionService.require(sessionId);
        List<RoleplayKnowledgeBindingVO> character = list(OWNER_CHARACTER, session.getCharacterId(), false);
        List<RoleplayKnowledgeBindingVO> sessionBindings = list(OWNER_SESSION, sessionId, false);
        String arc = RoleplayArcRules.normalize(session.getStoryArc());
        List<RoleplayKnowledgeBindingVO> effective =
                effectiveBindings(session.getCharacterId(), sessionId, arc);
        return new RoleplaySessionKnowledgeVO(character, sessionBindings, effective);
    }

    /** 生效绑定（兼容旧调用）：等效于通用篇章 ALL。 */
    public List<RoleplayKnowledgeBindingVO> effectiveBindings(String characterId, String sessionId) {
        return effectiveBindings(characterId, sessionId, RoleplayArcRules.ALL);
    }

    /**
     * 生效绑定：先取会话启用绑定并按生效篇章过滤（arc=当前篇章 或 ALL）；过滤后非空则覆盖，
     * 否则回退角色启用绑定并按同一规则过滤；保持 priority 升序。
     */
    public List<RoleplayKnowledgeBindingVO> effectiveBindings(
            String characterId, String sessionId, String effectiveArc) {
        String arc = RoleplayArcRules.normalize(effectiveArc);
        if (StringUtils.hasText(sessionId)) {
            List<RoleplayKnowledgeBindingVO> sessionBindings = list(OWNER_SESSION, sessionId, true)
                    .stream()
                    .filter(binding -> RoleplayArcRules.matches(binding.arc(), arc))
                    .toList();
            if (!sessionBindings.isEmpty()) {
                return dedupeByKb(sessionBindings);
            }
        }
        if (!StringUtils.hasText(characterId)) {
            return List.of();
        }
        return dedupeByKb(list(OWNER_CHARACTER, characterId, true).stream()
                .filter(binding -> RoleplayArcRules.matches(binding.arc(), arc))
                .toList());
    }

    /** 生效列表按 kbId 去重：同一 KB 同时命中具体篇章与 ALL 时只保留优先级靠前的一条。 */
    private List<RoleplayKnowledgeBindingVO> dedupeByKb(List<RoleplayKnowledgeBindingVO> bindings) {
        Map<String, RoleplayKnowledgeBindingVO> unique = new LinkedHashMap<>();
        for (RoleplayKnowledgeBindingVO binding : bindings) {
            unique.putIfAbsent(binding.kbId(), binding);
        }
        return new ArrayList<>(unique.values());
    }

    /** 生效知识库 ID 列表（按优先级顺序，按篇章过滤后去重）。 */
    public List<String> effectiveKbIds(String characterId, String sessionId, String effectiveArc) {
        return effectiveBindings(characterId, sessionId, effectiveArc).stream()
                .map(RoleplayKnowledgeBindingVO::kbId)
                .distinct()
                .toList();
    }

    /** 生效知识库 ID 列表（兼容旧调用）：通用篇章 ALL。 */
    public List<String> effectiveKbIds(String characterId, String sessionId) {
        return effectiveKbIds(characterId, sessionId, RoleplayArcRules.ALL);
    }

    /** 校验并替换绑定：先删后插，同一事务。 */
    private List<RoleplayKnowledgeBindingVO> replace(String ownerType, String ownerId,
                                                     RoleplayKnowledgeBindingRequest request) {
        Map<String, RoleplayKnowledgeBindingRequest.BindingItem> deduped = validateItems(request);
        LambdaQueryWrapper<RoleplayKnowledgeBinding> delete = new LambdaQueryWrapper<>();
        delete.eq(RoleplayKnowledgeBinding::getOwnerType, ownerType)
                .eq(RoleplayKnowledgeBinding::getOwnerId, ownerId);
        mapper.delete(delete);
        for (RoleplayKnowledgeBindingRequest.BindingItem item : deduped.values()) {
            RoleplayKnowledgeBinding row = new RoleplayKnowledgeBinding();
            row.setId(newId());
            row.setOwnerType(ownerType);
            row.setOwnerId(ownerId);
            row.setKbId(item.kbId().trim());
            row.setPriority(priorityOf(item));
            row.setEnabled(item.enabled() == null ? Boolean.TRUE : item.enabled());
            row.setArc(RoleplayArcRules.validate(item.arc()));
            row.setArcScoped(Boolean.TRUE.equals(item.arcScoped()));
            mapper.insert(row);
        }
        return list(ownerType, ownerId, false);
    }

    /**
     * 把指向旧自动知识库（按篇章分库）的所有角色/会话绑定迁移到新单库。
     * <p>保留其它非自动 KB 绑定；新单库绑定使用 arc=ALL + arcScoped=true，由检索按当前篇章过滤文档。
     * 调用方在迁移完成后负责删除旧 KB，级联清理残留绑定。</p>
     */
    @Transactional
    public void migrateBindingsFromKbs(Collection<String> oldKbIds, String newKbId) {
        if (oldKbIds == null || oldKbIds.isEmpty() || !StringUtils.hasText(newKbId)) {
            return;
        }
        Set<String> oldIds = new LinkedHashSet<>();
        for (String id : oldKbIds) {
            if (StringUtils.hasText(id) && !newKbId.equals(id)) {
                oldIds.add(id.trim());
            }
        }
        if (oldIds.isEmpty()) {
            return;
        }
        LambdaQueryWrapper<RoleplayKnowledgeBinding> query = new LambdaQueryWrapper<>();
        query.in(RoleplayKnowledgeBinding::getKbId, oldIds);
        List<RoleplayKnowledgeBinding> affected = mapper.selectList(query);
        if (affected == null || affected.isEmpty()) {
            return;
        }
        // 1. 收集受影响的 owner（角色/会话），每个 owner 只处理一次
        Set<String> owners = new LinkedHashSet<>();
        for (RoleplayKnowledgeBinding row : affected) {
            if (row != null && StringUtils.hasText(row.getOwnerType()) && StringUtils.hasText(row.getOwnerId())) {
                owners.add(row.getOwnerType() + "|" + row.getOwnerId());
            }
        }
        // 2. 每个 owner：移除旧库绑定，保留其它绑定，补一条新单库（arcScoped）绑定
        for (String ownerKey : owners) {
            int split = ownerKey.indexOf('|');
            if (split <= 0) {
                continue;
            }
            String ownerType = ownerKey.substring(0, split);
            String ownerId = ownerKey.substring(split + 1);
            List<RoleplayKnowledgeBinding> existing = listRaw(ownerType, ownerId, false);
            List<RoleplayKnowledgeBindingRequest.BindingItem> items = new ArrayList<>();
            boolean hasNew = false;
            for (RoleplayKnowledgeBinding row : existing) {
                if (oldIds.contains(row.getKbId())) {
                    continue;
                }
                if (newKbId.equals(row.getKbId())) {
                    hasNew = true;
                }
                items.add(new RoleplayKnowledgeBindingRequest.BindingItem(
                        row.getKbId(), row.getPriority(), row.getEnabled(), row.getArc(), row.getArcScoped()));
            }
            if (!hasNew) {
                items.add(new RoleplayKnowledgeBindingRequest.BindingItem(
                        newKbId, DEFAULT_PRIORITY, true, RoleplayArcRules.ALL, true));
            }
            replace(ownerType, ownerId, new RoleplayKnowledgeBindingRequest(items));
        }
    }

    /** 校验 items：知识库存在、kbId 不重复、priority 合法。 */
    private Map<String, RoleplayKnowledgeBindingRequest.BindingItem> validateItems(
            RoleplayKnowledgeBindingRequest request) {
        Map<String, RoleplayKnowledgeBindingRequest.BindingItem> deduped = new LinkedHashMap<>();
        if (request == null || request.items() == null) {
            return deduped;
        }
        for (RoleplayKnowledgeBindingRequest.BindingItem item : request.items()) {
            if (item == null || !StringUtils.hasText(item.kbId())) {
                throw new IllegalArgumentException("知识库 ID 不能为空");
            }
            String kbId = item.kbId().trim();
            String arc = RoleplayArcRules.validate(item.arc());
            // 同一 KB 可在不同篇章各绑一次；同 KB 同篇章不允许重复
            String dedupeKey = kbId + "|" + arc;
            if (deduped.containsKey(dedupeKey)) {
                throw new IllegalArgumentException("同一知识库在同一篇章不能重复绑定: " + kbId
                        + (RoleplayArcRules.ALL.equals(arc) ? "" : "（" + arc + "）"));
            }
            int priority = priorityOf(item);
            if (priority < 1 || priority > 999) {
                throw new IllegalArgumentException("绑定优先级须在 1–999 之间");
            }
            KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId);
            if (kb == null) {
                throw new IllegalArgumentException("知识库不存在: " + kbId);
            }
            deduped.put(dedupeKey, item);
        }
        return deduped;
    }

    /** 读取绑定行；onlyEnabled 用于生效列表。 */
    private List<RoleplayKnowledgeBindingVO> list(String ownerType, String ownerId, boolean onlyEnabled) {
        List<RoleplayKnowledgeBindingVO> result = new ArrayList<>();
        for (RoleplayKnowledgeBinding row : listRaw(ownerType, ownerId, onlyEnabled)) {
            result.add(toVO(row));
        }
        return result;
    }

    /** 读取原始绑定行（migration/替换时保留 arcScoped 等字段）。 */
    private List<RoleplayKnowledgeBinding> listRaw(String ownerType, String ownerId, boolean onlyEnabled) {
        LambdaQueryWrapper<RoleplayKnowledgeBinding> query = new LambdaQueryWrapper<>();
        query.eq(RoleplayKnowledgeBinding::getOwnerType, ownerType)
                .eq(RoleplayKnowledgeBinding::getOwnerId, ownerId);
        if (onlyEnabled) {
            query.eq(RoleplayKnowledgeBinding::getEnabled, Boolean.TRUE);
        }
        query.orderByAsc(RoleplayKnowledgeBinding::getPriority)
                .orderByAsc(RoleplayKnowledgeBinding::getId);
        List<RoleplayKnowledgeBinding> rows = mapper.selectList(query);
        if (rows == null) {
            return List.of();
        }
        return rows;
    }

    /** 行转 VO，补知识库名称。 */
    private RoleplayKnowledgeBindingVO toVO(RoleplayKnowledgeBinding row) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(row.getKbId());
        return new RoleplayKnowledgeBindingVO(
                row.getId(), row.getOwnerType(), row.getOwnerId(), row.getKbId(),
                kb == null ? "未知知识库" : kb.getName(),
                row.getPriority(), row.getEnabled(), RoleplayArcRules.normalize(row.getArc()),
                Boolean.TRUE.equals(row.getArcScoped()),
                row.getCreatedAt(), row.getUpdatedAt());
    }

    /** 优先级缺省 100。 */
    private int priorityOf(RoleplayKnowledgeBindingRequest.BindingItem item) {
        return item.priority() == null ? DEFAULT_PRIORITY : item.priority();
    }

    /** 32 位无连字符 UUID。 */
    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
