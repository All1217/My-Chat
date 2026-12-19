package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.config.IngestProperties;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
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
 * 自动知识库：按 arc 重建派生文档 → 建 KB → 本地入库 → 绑定角色（arc=该篇章）。
 * <p>失败只回 warnings，不抛异常；角色/会话保存不因 KB 失败而回滚。</p>
 */
@Slf4j
@Service
public class RoleplayWorkspaceAutoKbService {

    private final RoleplayWorkspaceTextService textService;
    private final RoleplayWorkspaceProperties properties;
    private final IngestProperties ingestProperties;
    private final KnowledgeFacade knowledgeFacade;
    private final DocumentIngestService documentIngestService;
    private final RoleplayKnowledgeBindingService bindingService;

    /** 注入文本服务、知识库门面/入库与角色知识库绑定。 */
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

    /** 按 arc 建库/入库/绑定；返回绑定结果与 warnings（不抛业务异常）。 */
    public Outcome bind(String importId, RoleplayWorkspaceManifest manifest,
                        RoleplayWorkspacePayload result, String characterId) {
        List<String> warnings = new ArrayList<>();
        if (!StringUtils.hasText(characterId) || result == null || result.arcs() == null
                || result.arcs().isEmpty()) {
            return new Outcome(List.of(), warnings);
        }
        Path tempDir = tempDir(importId);
        List<RoleplayKnowledgeBindingRequest.BindingItem> items = new ArrayList<>();
        String sourceName = sourceName(manifest);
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
                // 整本大作品一次性建 12 个 KB 会把向量额度打满并产生大量失败任务；先跳过，让用户显式选择
                warnings.add("自动知识库已跳过：资料约 " + content.totalChars() + " 字，超过自动建库上限 "
                        + maxChars + " 字（避免向量额度/限流报错；可关闭自动建库，或调大 "
                        + "roleplay.workspace.auto-kb-max-total-chars 并确认向量额度充足后重试）");
                return new Outcome(List.of(), warnings);
            }
            int order = 0;
            for (var arc : result.arcs()) {
                order++;
                try {
                    String text = textService.arcText(manifest, content, arc.id());
                    if (!StringUtils.hasText(text)) {
                        warnings.add("篇章 " + arc.id() + " 无可用文本，未建知识库");
                        continue;
                    }
                    String docName = "arc-" + safeName(arc.id()) + ".md";
                    Path docPath = tempDir.resolve(docName).normalize();
                    if (!docPath.startsWith(tempDir)) {
                        warnings.add("篇章 " + arc.id() + " 派生文件名非法，已跳过");
                        continue;
                    }
                    Files.writeString(docPath, text, StandardCharsets.UTF_8);
                    String kbName = RoleplayWorkspaceTextUtils.truncate(
                            sourceName + " · " + (StringUtils.hasText(arc.label()) ? arc.label() : arc.id()), 100);
                    String kbDesc = "角色扮演自动导入：" + arc.id();
                    KnowledgeBaseView kb = knowledgeFacade.createKnowledgeBase(kbName, kbDesc);
                    if (kb == null || !StringUtils.hasText(kb.getId())) {
                        throw new IllegalStateException("知识库创建未返回 ID");
                    }
                    documentIngestService.acceptLocalFiles(kb.getId(), List.of(docPath));
                    items.add(new RoleplayKnowledgeBindingRequest.BindingItem(
                            kb.getId(), 100 + order, true, arc.id()));
                } catch (Exception exception) {
                    log.warn("自动知识库处理篇章失败 importId={} arc={}: {}", importId, arc.id(),
                            exception.getMessage());
                    warnings.add("篇章 " + arc.id() + " 自动建库失败：" + safeMessage(exception));
                }
            }
            if (items.isEmpty()) {
                return new Outcome(List.of(), warnings);
            }
            List<RoleplayKnowledgeBindingVO> bindings = bindingService.replaceCharacter(
                    characterId, new RoleplayKnowledgeBindingRequest(items));
            return new Outcome(bindings == null ? List.of() : bindings, warnings);
        } catch (Exception exception) {
            warnings.add("自动知识库失败：" + safeMessage(exception));
            return new Outcome(List.of(), warnings);
        } finally {
            cleanup(tempDir);
        }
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
