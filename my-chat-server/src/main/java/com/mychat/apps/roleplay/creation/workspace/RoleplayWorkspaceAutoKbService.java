package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.config.IngestProperties;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.api.DocumentView;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 自动知识库：一本书/一次导入只建 1 个 KB，库内按 arc 放多个派生文档；
 * 角色绑定该单库并标记 arcScoped，由检索按当前篇章过滤；旧按篇章分库的自动 KB 会被迁移/清理。
 */
@Slf4j
@Service
public class RoleplayWorkspaceAutoKbService {

    /** 新单库标记前缀（后接来源目录/集合，便于复用同一本书的 KB）。 */
    public static final String AUTO_KB_DESC_PREFIX = "角色扮演自动导入｜";
    /** 旧版按篇章分库的描述前缀（用于识别并清理/迁移）。 */
    public static final String OLD_AUTO_KB_DESC_PREFIX = "角色扮演自动导入：";

    private final RoleplayWorkspaceTextService textService;
    private final RoleplayWorkspaceProperties properties;
    private final IngestProperties ingestProperties;
    private final KnowledgeFacade knowledgeFacade;
    private final DocumentIngestService documentIngestService;
    private final RoleplayKnowledgeBindingService bindingService;

    /** 注入文本服务、配置、知识库门面/入库与角色知识库绑定。 */
    public RoleplayWorkspaceAutoKbService(RoleplayWorkspaceTextService textService,
                                          RoleplayWorkspaceProperties properties,
                                          IngestProperties ingestProperties,
                                          KnowledgeFacade knowledgeFacade,
                                          DocumentIngestService documentIngestService,
                                          RoleplayKnowledgeBindingService bindingService) {
        this.textService = textService;
        this.properties = properties;
        this.ingestProperties = ingestProperties;
        this.knowledgeFacade = knowledgeFacade;
        this.documentIngestService = documentIngestService;
        this.bindingService = bindingService;
    }

    /** 建立/复用单库 → 按 arc 写派生文档并入库 → 清理旧按篇章 KB → 绑定角色；失败只回 warning。 */
    public Outcome bind(String importId, RoleplayWorkspaceManifest manifest,
                        RoleplayWorkspacePayload result, String characterId) {
        List<String> warnings = new ArrayList<>();
        if (!StringUtils.hasText(characterId) || result == null || result.arcs() == null
                || result.arcs().isEmpty()) {
            return new Outcome(List.of(), warnings);
        }
        Path tempDir = tempDir(importId);
        try {
            Files.createDirectories(tempDir);
            RoleplayWorkspaceTextService.ParsedContent content;
            try {
                content = textService.parse(manifest);
            } catch (Exception exception) {
                warnings.add("自动知识库跳过：解析资料失败（" + exception.getMessage() + "）");
                return new Outcome(List.of(), warnings);
            }
            long maxChars = properties.getAutoKbMaxTotalChars();
            if (maxChars > 0 && content.totalChars() > maxChars) {
                warnings.add("自动知识库已跳过：资料约 " + content.totalChars() + " 字，超过自动建库上限 "
                        + maxChars + " 字（避免向量额度/限流报错；可关闭自动建库，或调大 "
                        + "roleplay.workspace.auto-kb-max-total-chars 并确认向量额度充足后重试）");
                return new Outcome(List.of(), warnings);
            }

            // 1. 每 arc 派生一个独立 md 文档，统一写进临时目录，供同一 KB 入库
            List<DocumentIngestService.LocalDocumentFile> docs = new ArrayList<>();
            for (var arc : result.arcs()) {
                String text = textService.arcText(manifest, content, arc.id());
                if (!StringUtils.hasText(text)) {
                    warnings.add("篇章 " + arc.id() + " 无可用文本，未写入知识库");
                    continue;
                }
                String docName = "arc-" + safeName(arc.id()) + ".md";
                Path docPath = tempDir.resolve(docName).normalize();
                if (!docPath.startsWith(tempDir)) {
                    warnings.add("篇章 " + arc.id() + " 派生文件名非法，已跳过");
                    continue;
                }
                Files.writeString(docPath, text, StandardCharsets.UTF_8);
                docs.add(new DocumentIngestService.LocalDocumentFile(docPath, arc.id()));
            }
            if (docs.isEmpty()) {
                warnings.add("自动知识库跳过：没有可入库的篇章文本");
                return new Outcome(List.of(), warnings);
            }

            // 2. 复用同源单库；没有则创建（名称一本书一个 KB）
            String sourceName = sourceName(manifest);
            String marker = marker(manifest);
            List<KnowledgeBaseView> allKbs = safeListKbs();
            KnowledgeBaseView kb = findExistingSingleKb(allKbs, marker);
            if (kb == null || !StringUtils.hasText(kb.getId())) {
                kb = knowledgeFacade.createKnowledgeBase(
                        RoleplayWorkspaceTextUtils.truncate(sourceName + " · 角色知识库", 100),
                        RoleplayWorkspaceTextUtils.truncate(marker, 500));
            }
            if (kb == null || !StringUtils.hasText(kb.getId())) {
                throw new IllegalStateException("知识库创建未返回 ID");
            }
            String kbId = kb.getId();

            // 3. 清理/迁移旧版按篇章分库：
            //    同源旧库 → 绑定迁移到新单库后删除；其它来源旧库 → 直接删除（级联清理绑定/文档/向量）
            List<String> legacyIds = allKbs.stream()
                    .filter(item -> item != null && StringUtils.hasText(item.getId()))
                    .filter(item -> !kbId.equals(item.getId()))
                    .filter(this::isLegacyAutoKb)
                    .map(KnowledgeBaseView::getId)
                    .toList();
            List<String> sameSourceOldIds = legacyIds.stream()
                    .filter(oldId -> allKbs.stream().anyMatch(item -> oldId.equals(item.getId())
                            && isOldAutoKbForSource(item, sourceName)))
                    .toList();
            if (!sameSourceOldIds.isEmpty()) {
                bindingService.migrateBindingsFromKbs(sameSourceOldIds, kbId);
            }
            for (String oldId : legacyIds) {
                try {
                    knowledgeFacade.deleteKnowledgeBase(oldId);
                } catch (Exception exception) {
                    log.warn("清理旧自动知识库失败 kbId={}: {}", oldId, exception.getMessage());
                    warnings.add("旧自动知识库清理失败（" + oldId + "）：" + safeMessage(exception));
                }
            }
            if (!legacyIds.isEmpty()) {
                log.info("已清理旧版按篇章自动知识库 count={} (sameSourceMigrated={})",
                        legacyIds.size(), sameSourceOldIds.size());
            }

            // 4. 入库：新库或空库提交 kb_ingest 异步向量化（单库多文档，每文档带 arc）；已有文档则复用
            List<DocumentView> existingDocs = safeListDocs(kbId);
            if (existingDocs.isEmpty()) {
                documentIngestService.acceptLocalFilesWithArcs(kbId, docs);
            } else {
                warnings.add("复用已有知识库（" + existingDocs.size() + " 个文档），未重复入库");
            }

            // 5. 确保当前角色绑定该单库（arcScoped=true；保留非本流程的手工绑定）
            ensureCharacterBinding(characterId, kbId);
            List<RoleplayKnowledgeBindingVO> bindings = bindingService.listCharacter(characterId);
            return new Outcome(bindings == null ? List.of() : bindings, warnings);
        } catch (Exception exception) {
            warnings.add("自动知识库失败：" + safeMessage(exception));
            return new Outcome(List.of(), warnings);
        } finally {
            cleanup(tempDir);
        }
    }

    /** 确保角色绑定新单库；已有该库绑定则补齐 arcScoped，否则保留其它绑定并追加一条。 */
    private void ensureCharacterBinding(String characterId, String kbId) {
        List<RoleplayKnowledgeBindingVO> current = bindingService.listCharacter(characterId);
        if (current == null) {
            current = List.of();
        }
        boolean hasNew = false;
        boolean needUpdate = false;
        List<RoleplayKnowledgeBindingRequest.BindingItem> items = new ArrayList<>();
        for (RoleplayKnowledgeBindingVO binding : current) {
            boolean isNew = kbId.equals(binding.kbId());
            if (isNew) {
                hasNew = true;
                if (!Boolean.TRUE.equals(binding.arcScoped())) {
                    needUpdate = true;
                }
            }
            items.add(new RoleplayKnowledgeBindingRequest.BindingItem(
                    binding.kbId(), binding.priority(), binding.enabled(), binding.arc(),
                    isNew ? true : binding.arcScoped()));
        }
        if (!hasNew) {
            items.add(new RoleplayKnowledgeBindingRequest.BindingItem(
                    kbId, 100, true, RoleplayArcRules.ALL, true));
        } else if (!needUpdate) {
            return;
        }
        bindingService.replaceCharacter(characterId, new RoleplayKnowledgeBindingRequest(items));
    }

    /** 查询现有知识库；异常时返回空表（后续会尝试新建，不阻断）。 */
    private List<KnowledgeBaseView> safeListKbs() {
        try {
            List<KnowledgeBaseView> list = knowledgeFacade.listKnowledgeBases();
            return list == null ? List.of() : list;
        } catch (Exception exception) {
            log.warn("读取知识库列表失败：{}", exception.getMessage());
            return List.of();
        }
    }

    /** 查询某 KB 已有文档；异常时视为空。 */
    private List<DocumentView> safeListDocs(String kbId) {
        try {
            List<DocumentView> list = knowledgeFacade.listDocuments(kbId);
            return list == null ? List.of() : list;
        } catch (Exception exception) {
            log.warn("读取知识库文档失败 kbId={}: {}", kbId, exception.getMessage());
            return List.of();
        }
    }

    /** 同源单库标记：来源目录 + 集合 + 是否纳入外传；相同来源复用同一 KB。 */
    private String marker(RoleplayWorkspaceManifest manifest) {
        return AUTO_KB_DESC_PREFIX + manifest.sourcePath()
                + "｜" + (manifest.collectionId() == null ? "" : manifest.collectionId())
                + "｜" + manifest.includeExtras();
    }

    /** 查找已存在的同源单库（按描述标记匹配）。 */
    private KnowledgeBaseView findExistingSingleKb(List<KnowledgeBaseView> allKbs, String marker) {
        for (KnowledgeBaseView item : allKbs) {
            if (item != null && marker.equals(item.getDescription())) {
                return item;
            }
        }
        return null;
    }

    /** 识别旧版按篇章自动生成的 KB：旧描述前缀。 */
    private boolean isLegacyAutoKb(KnowledgeBaseView kb) {
        String description = kb.getDescription() == null ? "" : kb.getDescription();
        return description.startsWith(OLD_AUTO_KB_DESC_PREFIX);
    }

    /** 旧版 KB 是否属于当前来源（按名称前缀）。 */
    private boolean isOldAutoKbForSource(KnowledgeBaseView kb, String sourceName) {
        String description = kb.getDescription() == null ? "" : kb.getDescription();
        String name = kb.getName() == null ? "" : kb.getName();
        return description.startsWith(OLD_AUTO_KB_DESC_PREFIX)
                && StringUtils.hasText(sourceName)
                && name.startsWith(RoleplayWorkspaceTextUtils.truncate(sourceName, 100));
    }

    private Path tempDir(String importId) {
        Path root = Paths.get(ingestProperties.getRoot()).toAbsolutePath().normalize();
        Path dir = root.resolve("roleplay-workspace").resolve(importId).normalize();
        if (!dir.startsWith(root)) {
            throw new IllegalArgumentException("非法工作区临时路径");
        }
        return dir;
    }

    private String sourceName(RoleplayWorkspaceManifest manifest) {
        try {
            Path path = Paths.get(manifest.sourcePath());
            Path name = path.getFileName();
            return name == null ? "资料" : name.toString();
        } catch (Exception exception) {
            return "资料";
        }
    }

    private String safeName(String value) {
        String safe = value == null ? "" : value.replaceAll("[^A-Za-z0-9_-]", "_");
        return safe.isEmpty() ? "arc" : safe;
    }

    private String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return RoleplayWorkspaceTextUtils.truncate(
                message == null ? exception.getClass().getSimpleName() : message, 200);
    }

    private void cleanup(Path dir) {
        try {
            if (!Files.exists(dir)) {
                return;
            }
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 单个临时文件清理失败不影响结果
                    }
                });
            }
        } catch (IOException exception) {
            log.warn("清理自动知识库临时目录失败 dir={}: {}", dir, exception.getMessage());
        }
    }

    /** 自动建库结果。 */
    public record Outcome(List<RoleplayKnowledgeBindingVO> bindings, List<String> warnings) {
    }
}
