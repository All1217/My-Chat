package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.character.RoleplayCardValidator;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionStartRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionDetailVO;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.apps.roleplay.safety.GuardVerdict;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayConversationMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 保存事务边界：角色 + 初始 arc + 世界书 + 会话 + 导入幂等字段。 */
@Service
public class RoleplayWorkspaceSaveTxService {

    private final RoleplayWorkspaceImportMapper importMapper;
    private final RoleplayCharacterService characterService;
    private final RoleplayLorebookService lorebookService;
    private final RoleplaySessionService sessionService;
    private final RoleplayCardValidator cardValidator;
    private final RoleplayCardGuard cardGuard;
    private final RoleplayGuardRules guardRules;
    private final ObjectMapper objectMapper;

    /** 注入角色/世界书/会话服务与校验器。 */
    public RoleplayWorkspaceSaveTxService(RoleplayWorkspaceImportMapper importMapper,
                                          RoleplayCharacterService characterService,
                                          RoleplayLorebookService lorebookService,
                                          RoleplaySessionService sessionService,
                                          RoleplayCardValidator cardValidator,
                                          RoleplayCardGuard cardGuard,
                                          RoleplayGuardRules guardRules,
                                          ObjectMapper objectMapper) {
        this.importMapper = importMapper;
        this.characterService = characterService;
        this.lorebookService = lorebookService;
        this.sessionService = sessionService;
        this.cardValidator = cardValidator;
        this.cardGuard = cardGuard;
        this.guardRules = guardRules;
        this.objectMapper = objectMapper;
    }

    /** 事务内落库；已保存则幂等返回。 */
    @Transactional
    public CoreResult saveCore(String importId, RoleplayWorkspaceSaveRequest request) {
        RoleplayWorkspaceImport row = importMapper.selectById(importId);
        if (row == null) {
            throw new IllegalArgumentException("导入任务不存在");
        }
        if (!"SUCCEEDED".equals(row.getStatus())) {
            throw new IllegalStateException("导入任务尚未生成成功，无法保存");
        }
        RoleplayWorkspacePayload result = readPayload(row.getResultJson());
        if (result == null) {
            throw new IllegalStateException("导入结果为空，请重新生成");
        }
        if (StringUtils.hasText(row.getSavedCharacterId())) {
            String sessionId = row.getSavedSessionId();
            boolean startSession = request == null || request.startSession() == null || request.startSession();
            if (startSession && !StringUtils.hasText(sessionId)) {
                RoleplaySessionDetailVO session = sessionService.start(row.getSavedCharacterId(),
                        sessionStartRequest(request));
                sessionId = session == null || session.session() == null ? null : session.session().id();
                if (!StringUtils.hasText(sessionId)) {
                    throw new IllegalStateException("为已保存角色创建会话失败，请稍后重试");
                }
                row.setSavedSessionId(sessionId);
                row.setUpdatedAt(java.time.LocalDateTime.now());
                importMapper.updateById(row);
            }
            return new CoreResult(row.getSavedCharacterId(), sessionId,
                    result.initialArc() == null ? RoleplayArcRules.ALL : result.initialArc(),
                    List.of(), true);
        }
        if (request == null || request.card() == null) {
            throw new IllegalArgumentException("角色卡不能为空");
        }
        cardValidator.validate(request.card());
        cardGuard.check(request.card());

        // 1. 初始 arc 必须属于本次生成 arc 或 ALL
        Set<String> allowedArcs = new LinkedHashSet<>();
        allowedArcs.add(RoleplayArcRules.ALL);
        if (result.arcs() != null) {
            for (var arc : result.arcs()) {
                allowedArcs.add(arc.id());
            }
        }
        String initialArc = StringUtils.hasText(request.initialArc())
                ? request.initialArc().trim() : result.initialArc();
        initialArc = RoleplayArcRules.validate(initialArc);
        if (!allowedArcs.contains(initialArc)) {
            throw new IllegalArgumentException("初始篇章不属于本次生成的篇章列表");
        }

        // 2. 创建角色并设置初始 arc
        RoleplayCardVO card = characterService.create(request.card());
        String characterId = card.id();
        if (!RoleplayArcRules.ALL.equals(initialArc)) {
            characterService.updateCurrentArc(characterId, initialArc);
        }

        // 3. 保存世界书条目（清洗/Guard 不通过则丢弃并 warning）
        List<String> warnings = new ArrayList<>();
        if (request.lorebookEntries() != null) {
            int saved = 0;
            for (RoleplayLorebookEntryRequest raw : request.lorebookEntries()) {
                if (raw == null) {
                    continue;
                }
                List<String> keys = cleanKeys(raw.keys());
                String content = RoleplayWorkspaceTextUtils.truncate(
                        raw.content() == null ? "" : raw.content().trim(), 2000);
                if (keys.isEmpty() || content.isEmpty()) {
                    warnings.add("已跳过缺少关键词或内容的世界书条目");
                    continue;
                }
                String arc;
                try {
                    arc = RoleplayArcRules.validate(RoleplayArcRules.normalize(raw.arc()));
                } catch (Exception exception) {
                    warnings.add("已跳过篇章标识非法的世界书条目：" + raw.arc());
                    continue;
                }
                if (!allowedArcs.contains(arc)) {
                    warnings.add("已跳过不属于本次篇章的世界书条目：" + arc);
                    continue;
                }
                GuardVerdict verdict = guardRules.checkKnowledge(String.join(" ", keys) + "\n" + content);
                if (!verdict.allowed()) {
                    warnings.add("已跳过命中内容安全规则的世界书条目：" + verdict.message());
                    continue;
                }
                int priority = raw.priority() == null ? 100 : Math.max(0, Math.min(1000, raw.priority()));
                String position = "BEFORE_ROLE".equals(raw.position()) ? "BEFORE_ROLE" : "AFTER_ROLE";
                boolean enabled = raw.enabled() == null || raw.enabled();
                lorebookService.create(characterId, new RoleplayLorebookEntryRequest(
                        keys, content, priority, position, enabled, arc));
                saved++;
            }
            if (saved == 0 && !request.lorebookEntries().isEmpty()) {
                warnings.add("世界书条目均未保存成功，请检查后重试");
            }
        }

        // 4. 可选：直接开聊（会话冻结当前初始 arc）
        boolean startSession = request.startSession() == null || request.startSession();
        String sessionId = null;
        if (startSession) {
            RoleplaySessionDetailVO session = sessionService.start(characterId,
                    sessionStartRequest(request));
            sessionId = session == null || session.session() == null ? null : session.session().id();
            if (!StringUtils.hasText(sessionId)) {
                throw new IllegalStateException("创建会话失败，请稍后在角色详情页重试");
            }
        }

        // 5. 幂等保存字段
        row.setSavedCharacterId(characterId);
        row.setSavedSessionId(sessionId);
        row.setUpdatedAt(java.time.LocalDateTime.now());
        importMapper.updateById(row);
        return new CoreResult(characterId, sessionId, initialArc, warnings, false);
    }

    private RoleplayWorkspacePayload readPayload(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, RoleplayWorkspacePayload.class);
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 解析 Workspace 开聊请求：显式模式按模式处理；旧请求未传模式时按是否带身份推断，
     * 无身份默认自由陪伴（兼容一键生成），有身份视为剧情模式。
     */
    private RoleplaySessionStartRequest sessionStartRequest(RoleplayWorkspaceSaveRequest request) {
        String rawMode = request == null ? null : request.conversationMode();
        RoleplayUserPersona persona = request == null ? null : request.userPersona();
        if (StringUtils.hasText(rawMode)) {
            String mode = RoleplayConversationMode.normalize(rawMode);
            return new RoleplaySessionStartRequest(mode,
                    RoleplayConversationMode.STORY.equals(mode) ? persona : null);
        }
        String inferred = persona == null ? RoleplayConversationMode.COMPANION : RoleplayConversationMode.STORY;
        return new RoleplaySessionStartRequest(inferred, persona);
    }

    private List<String> cleanKeys(List<String> rawKeys) {
        if (rawKeys == null) {
            return List.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String raw : rawKeys) {
            if (keys.size() >= 20) {
                break;
            }
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            String key = raw.trim();
            if (key.length() <= 40) {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }

    /** 事务内保存结果。 */
    public record CoreResult(String characterId, String sessionId, String initialArc,
                             List<String> warnings, boolean alreadySaved) {
    }
}
