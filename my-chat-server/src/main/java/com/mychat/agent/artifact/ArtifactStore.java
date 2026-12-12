package com.mychat.agent.artifact;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.AgentArtifact;
import com.mychat.mapper.AgentArtifactMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 证据全文存储：动作观察整体入库，支持按 id 字符分页读取与按关键词检索。
 * 任何 DB 异常都 fail-open：只 WARN，不打断 Run。
 */
@Service
public class ArtifactStore {

    private static final Logger log = LoggerFactory.getLogger(ArtifactStore.class);

    /** 单次读取默认字符数。 */
    public static final int DEFAULT_LIMIT_CHARS = 8_000;
    /** 单次读取上限，避免一次把超长证据全塞回模型上下文。 */
    public static final int MAX_LIMIT_CHARS = 32_000;
    /** 检索片段最大字符数。 */
    private static final int SNIPPET_CHARS = 120;
    /** 单次检索最多返回条数。 */
    private static final int MAX_SEARCH_LIMIT = 50;

    private final AgentArtifactMapper mapper;

    /** 注入证据 Mapper。 */
    public ArtifactStore(AgentArtifactMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 保存步骤观察全文；content 为空则不存并返回 null。
     * tokens 用 content.length()/3 估算；保存失败只 WARN 不抛。
     */
    public String save(String runId, int stepIndex, String kind, String content,
                       Map<String, Object> metadata) {
        if (runId == null || runId.isBlank() || content == null || content.isBlank()) {
            return null;
        }
        try {
            AgentArtifact artifact = new AgentArtifact();
            artifact.setId(UUID.randomUUID().toString().replace("-", ""));
            artifact.setRunId(runId);
            artifact.setStepIndex(stepIndex);
            artifact.setKind(kind);
            artifact.setContent(content);
            artifact.setTokens(content.length() / 3);
            artifact.setMetadata(metadata == null ? Map.of() : new LinkedHashMap<>(metadata));
            mapper.insert(artifact);
            return artifact.getId();
        } catch (RuntimeException exception) {
            log.warn("保存证据全文失败: {}", exception.getMessage());
            return null;
        }
    }

    /**
     * 按 id 读取证据，offset/limit 以字符计。
     * 找不到或 offset 越界时 found=false，header 里写明合法区间，模型可据此改参数。
     */
    /**
     * 按 run + 步骤号查证据 id；供 read_artifact 解析工作集里的 art:sN 句柄。
     */
    public String findIdByRunStep(String runId, int stepIndex) {
        if (runId == null || runId.isBlank()) {
            return null;
        }
        try {
            AgentArtifact row = mapper.selectOne(new LambdaQueryWrapper<AgentArtifact>()
                    .eq(AgentArtifact::getRunId, runId)
                    .eq(AgentArtifact::getStepIndex, stepIndex)
                    .notIn(AgentArtifact::getKind, META_KINDS)
                    .orderByDesc(AgentArtifact::getCreatedAt)
                    .last("LIMIT 1"));
            return row == null ? null : row.getId();
        } catch (RuntimeException exception) {
            log.warn("解析证据句柄失败 runId={} step={}: {}", runId, stepIndex,
                    exception.getMessage());
            return null;
        }
    }

    /** 按 id 读取一段正文；未命中或下标非法时返回 found=false 与原因。 */
    public Slice read(String id, int offsetChars, int limitChars) {
        if (id == null || id.isBlank()) {
            return notFound("");
        }
        String artifactId = id.trim();
        AgentArtifact artifact;
        try {
            artifact = mapper.selectById(artifactId);
        } catch (RuntimeException exception) {
            log.warn("读取证据全文失败: {}", exception.getMessage());
            return notFound(artifactId);
        }
        if (artifact == null) {
            return notFound(artifactId);
        }
        String content = artifact.getContent() == null ? "" : artifact.getContent();
        int total = content.length();
        if (offsetChars < 0 || offsetChars >= total) {
            return outOfRange(artifactId, offsetChars, total);
        }
        int limit = limitChars <= 0 ? DEFAULT_LIMIT_CHARS
                : Math.min(limitChars, MAX_LIMIT_CHARS);
        int end = Math.min(offsetChars + limit, total);
        boolean hasMore = end < total;
        String header = header(artifactId, offsetChars, end, total, hasMore);
        return new Slice(true, content.substring(offsetChars, end), offsetChars, end,
                total, hasMore, header);
    }

    /** 只读元动作：不进检索，避免检索结果/回读头被再次命中。 */
    private static final List<String> META_KINDS =
            List.of("search_evidence", "recall", "read_artifact");

    /**
     * 在本次 Run 的证据库里按关键词检索（PostgreSQL ILIKE），返回截断后的片段。
     * keyword 为空或 limit<=0 直接返回空列表；检索失败 fail-open 返回空列表。
     */
    public List<Hit> search(String runId, String keyword, int limit) {
        if (runId == null || runId.isBlank() || keyword == null || keyword.isBlank()
                || limit <= 0) {
            return List.of();
        }
        String pattern = "%" + escapeLike(keyword.trim()) + "%";
        try {
            List<AgentArtifact> rows = mapper.selectList(new LambdaQueryWrapper<AgentArtifact>()
                    .eq(AgentArtifact::getRunId, runId)
                    .notIn(AgentArtifact::getKind, META_KINDS)
                    .apply("content ILIKE {0}", pattern)
                    .orderByDesc(AgentArtifact::getCreatedAt)
                    .last("LIMIT " + Math.min(limit, MAX_SEARCH_LIMIT)));
            List<Hit> hits = new ArrayList<>(rows.size());
            for (AgentArtifact row : rows) {
                String content = row.getContent() == null ? "" : row.getContent();
                int tokens = row.getTokens() == null
                        ? content.length() / 3 : row.getTokens();
                hits.add(new Hit(row.getId(), snippet(content), tokens));
            }
            return hits;
        } catch (RuntimeException exception) {
            log.warn("检索证据全文失败: {}", exception.getMessage());
            return List.of();
        }
    }

    /** 头部：全文、分页、末段三种；模型据此判断是否读完、下一步 offset。 */
    private static String header(String id, int offset, int end, int total, boolean hasMore) {
        if (offset == 0 && !hasMore) {
            return "【证据 " + id + "｜共 " + total + " 字｜已返回全文】";
        }
        StringBuilder head = new StringBuilder("【证据 ").append(id)
                .append("｜字符 ").append(offset).append('-').append(end)
                .append(" / 共 ").append(total);
        if (hasMore) {
            head.append("｜后续 offset=").append(end);
        } else {
            head.append("｜本次已返回末段");
        }
        return head.append("】").toString();
    }

    /** 未找到证据。 */
    private static Slice notFound(String id) {
        return new Slice(false, "", 0, 0, 0, false, "【证据 " + id + "｜未找到该证据】");
    }

    /** offset 越界：header 回合法区间，避免模型继续猜。 */
    private static Slice outOfRange(String id, int offset, int total) {
        String header = total == 0
                ? "【证据 " + id + "｜证据为空，无法读取】"
                : "【证据 " + id + "｜offset=" + offset + " 越界：共 " + total
                        + " 字，合法 offset 范围 0-" + total + "】";
        return new Slice(false, "", Math.max(0, offset), Math.max(0, offset),
                total, false, header);
    }

    /** 片段：压平空白后截 120 字，超长补省略号。 */
    private static String snippet(String content) {
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= SNIPPET_CHARS
                ? flat : flat.substring(0, SNIPPET_CHARS) + "…";
    }

    /** 转义 LIKE 通配符，让关键词按字面匹配（反斜杠是 PG 的默认 ESCAPE）。 */
    private static String escapeLike(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 一次读取结果；found=false 时 content 为空，header 说明原因/合法区间。 */
    public record Slice(boolean found, String content, int offset, int end, int total,
                        boolean hasMore, String header) {
    }

    /** 一条检索命中：id 可用于 read_artifact 精读，snippet 供模型判断相关性。 */
    public record Hit(String id, String snippet, int tokens) {
    }
}
