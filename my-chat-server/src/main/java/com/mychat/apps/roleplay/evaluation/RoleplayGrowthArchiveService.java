package com.mychat.apps.roleplay.evaluation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayGrowthArchive;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.entity.vo.RoleplayGrowthArchiveVO;
import com.mychat.apps.roleplay.mapper.RoleplayGrowthArchiveMapper;
import com.mychat.apps.roleplay.session.RoleplayConversationMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 角色复盘成长档案：按「角色 + 会话模式」保留最近成功复盘的改进建议。
 * <p>结构化数据库精确查询，不走向量/混合检索；注入下次会话时只给改进建议，不给评分/证据。</p>
 */
@Service
public class RoleplayGrowthArchiveService {

    private static final int MAX_ENTRIES_PER_MODE = 2;

    private final RoleplayGrowthArchiveMapper mapper;
    private final ObjectMapper objectMapper;

    /** 注入档案 Mapper 与 JSON 解析。 */
    public RoleplayGrowthArchiveService(RoleplayGrowthArchiveMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /** 评估成功后写入/更新该会话档案；同一会话重评只保留最新成功结果并重新激活。 */
    public void archive(RoleplaySession session, RoleplayEvaluation evaluation) {
        if (session == null || evaluation == null || !StringUtils.hasText(session.getId())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        RoleplayGrowthArchive row = findBySession(session.getId());
        boolean insert = row == null;
        if (insert) {
            row = new RoleplayGrowthArchive();
            row.setId(UUID.randomUUID().toString().replace("-", ""));
            row.setCharacterId(session.getCharacterId());
            row.setSessionId(session.getId());
        }
        row.setEvaluationId(evaluation.getId());
        row.setConversationMode(RoleplayConversationMode.normalizeOrDefault(
                session.getConversationMode()));
        row.setOverallComment(evaluation.getOverallComment());
        row.setImprovements(StringUtils.hasText(evaluation.getImprovements())
                ? evaluation.getImprovements() : "[]");
        row.setFlags(StringUtils.hasText(evaluation.getFlags())
                ? evaluation.getFlags() : "[]");
        row.setCleared(false);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        if (insert) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
    }

    /** 角色详情展示：STORY/COMPANION 各自最多最近 2 条未清除档案。 */
    public RoleplayGrowthArchiveVO list(String characterId) {
        List<RoleplayGrowthArchive> rows = mapper.selectList(
                new LambdaQueryWrapper<RoleplayGrowthArchive>()
                        .eq(RoleplayGrowthArchive::getCharacterId, characterId)
                        .eq(RoleplayGrowthArchive::getCleared, false)
                        .orderByDesc(RoleplayGrowthArchive::getCreatedAt));
        List<RoleplayGrowthArchiveVO.Entry> story = new ArrayList<>();
        List<RoleplayGrowthArchiveVO.Entry> companion = new ArrayList<>();
        for (RoleplayGrowthArchive row : rows) {
            String mode = RoleplayConversationMode.normalizeOrDefault(row.getConversationMode());
            if (RoleplayConversationMode.COMPANION.equals(mode)) {
                if (companion.size() < MAX_ENTRIES_PER_MODE) {
                    companion.add(toEntry(row));
                }
            } else if (story.size() < MAX_ENTRIES_PER_MODE) {
                story.add(toEntry(row));
            }
        }
        return new RoleplayGrowthArchiveVO(story, companion);
    }

    /** 下次会话注入用：同角色同模式最近 2 条未清除改进建议。 */
    public List<RoleplayGrowthArchiveVO.Entry> latestForPrompt(String characterId, String mode) {
        String normalized = RoleplayConversationMode.normalizeOrDefault(mode);
        List<RoleplayGrowthArchive> rows = mapper.selectList(
                new LambdaQueryWrapper<RoleplayGrowthArchive>()
                        .eq(RoleplayGrowthArchive::getCharacterId, characterId)
                        .eq(RoleplayGrowthArchive::getConversationMode, normalized)
                        .eq(RoleplayGrowthArchive::getCleared, false)
                        .orderByDesc(RoleplayGrowthArchive::getCreatedAt)
                        .last("LIMIT " + MAX_ENTRIES_PER_MODE));
        return rows.stream().map(this::toEntry).toList();
    }

    /** 手动清除：按角色+模式（mode 为空时清除该角色全部模式）；返回清除条数。 */
    @Transactional
    public int clear(String characterId, String mode) {
        String normalized = StringUtils.hasText(mode)
                ? RoleplayConversationMode.normalize(mode) : null;
        LambdaQueryWrapper<RoleplayGrowthArchive> query =
                new LambdaQueryWrapper<RoleplayGrowthArchive>()
                        .eq(RoleplayGrowthArchive::getCharacterId, characterId)
                        .eq(RoleplayGrowthArchive::getCleared, false);
        if (normalized != null) {
            query.eq(RoleplayGrowthArchive::getConversationMode, normalized);
        }
        List<RoleplayGrowthArchive> rows = mapper.selectList(query);
        LocalDateTime now = LocalDateTime.now();
        for (RoleplayGrowthArchive row : rows) {
            row.setCleared(true);
            row.setUpdatedAt(now);
            mapper.updateById(row);
        }
        return rows.size();
    }

    /** 查会话对应档案行。 */
    private RoleplayGrowthArchive findBySession(String sessionId) {
        return mapper.selectOne(new LambdaQueryWrapper<RoleplayGrowthArchive>()
                .eq(RoleplayGrowthArchive::getSessionId, sessionId)
                .last("LIMIT 1"));
    }

    /** 实体转 VO，解析 JSON 数组。 */
    private RoleplayGrowthArchiveVO.Entry toEntry(RoleplayGrowthArchive row) {
        return new RoleplayGrowthArchiveVO.Entry(
                row.getId(), row.getSessionId(), row.getEvaluationId(),
                row.getConversationMode(), row.getOverallComment(),
                readList(row.getImprovements()), readList(row.getFlags()), row.getCreatedAt());
    }

    /** 解析字符串数组；坏数据降级为空。 */
    private List<String> readList(String json) {
        try {
            return objectMapper.readValue(json == null || json.isBlank() ? "[]" : json,
                    new TypeReference<List<String>>() {
                    });
        } catch (Exception exception) {
            return List.of();
        }
    }
}
