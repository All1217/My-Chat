package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.document.DocumentProcessingService;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 工作区文本服务：解析章节文件、切块、确定性采样、派生 arc 文档。 */
@Slf4j
@Service
public class RoleplayWorkspaceTextService {

    private final DocumentProcessingService documentProcessingService;
    private final RoleplayWorkspaceProperties properties;

    /** 注入文档处理与工作区配置。 */
    public RoleplayWorkspaceTextService(DocumentProcessingService documentProcessingService,
                                       RoleplayWorkspaceProperties properties) {
        this.documentProcessingService = documentProcessingService;
        this.properties = properties;
    }

    /** 解析清单中的全部章节与补充资料；单文件失败只记 warning。 */
    public ParsedContent parse(RoleplayWorkspaceManifest manifest) {
        Path sourcePath = Paths.get(manifest.sourcePath()).toAbsolutePath().normalize();
        List<String> warnings = new ArrayList<>();
        List<ParsedChapter> chapters = new ArrayList<>();
        Map<String, String> arcByChapter = arcChapterMap(manifest);
        long totalChars = 0;
        for (RoleplayWorkspaceManifest.ManifestChapter chapter : manifest.chapters()) {
            StringBuilder text = new StringBuilder();
            List<String> sourceFiles = new ArrayList<>();
            for (String rel : chapter.files()) {
                Path file = resolveSafe(sourcePath, rel);
                if (file == null || !Files.isRegularFile(file)) {
                    warnings.add("章节 " + chapter.id() + " 缺少文件：" + rel);
                    continue;
                }
                String parsed = parseFile(file, rel);
                if (!StringUtils.hasText(parsed)) {
                    warnings.add("文件未解析出文本：" + rel);
                    continue;
                }
                if (text.length() > 0) {
                    text.append("\n\n");
                }
                text.append("## ").append(rel).append("\n").append(parsed.trim());
                sourceFiles.add(rel);
            }
            String chapterText = text.toString();
            if (!StringUtils.hasText(chapterText)) {
                warnings.add("章节无有效文本：" + chapter.id());
                continue;
            }
            String arcId = arcByChapter.getOrDefault(chapter.id(), chapter.id());
            chapters.add(new ParsedChapter(chapter.id(), chapter.label(), chapter.order(),
                    arcId, chapter.extra(), chapterText, sourceFiles, chapterText.length()));
            totalChars += chapterText.length();
        }
        StringBuilder notes = new StringBuilder();
        for (String rel : manifest.supplementaryFiles() == null ? List.<String>of() : manifest.supplementaryFiles()) {
            Path file = resolveSafe(sourcePath, rel);
            if (file == null || !Files.isRegularFile(file)) {
                continue;
            }
            String parsed = parseFile(file, rel);
            if (StringUtils.hasText(parsed)) {
                if (notes.length() > 0) {
                    notes.append("\n\n");
                }
                notes.append("## ").append(rel).append("\n").append(parsed.trim());
            }
        }
        return new ParsedContent(chapters, notes.toString(), totalChars, warnings);
    }

    /** 切块并按深度采样：初始 arc 优先完整，其余 arc 均匀覆盖。 */
    public SamplingResult sample(RoleplayWorkspaceManifest manifest, ParsedContent content,
                                 String requestedDepth) {
        String requested = normalizeDepth(requestedDepth);
        String effective = resolveDepth(requested, content.totalChars());
        long budget;
        if ("deep".equals(effective)) {
            budget = Long.MAX_VALUE;
        } else if ("standard".equals(effective)) {
            budget = Math.max(1, properties.getStandardSampleChars());
        } else {
            budget = Math.max(1, properties.getQuickSampleChars());
        }
        Map<String, String> arcByChapter = arcChapterMap(manifest);
        Path sourcePath = Paths.get(manifest.sourcePath()).toAbsolutePath().normalize();
        List<Chunk> all = new ArrayList<>();
        for (ParsedChapter chapter : content.chapters()) {
            String arcId = arcByChapter.getOrDefault(chapter.id(), chapter.id());
            List<Chunk> chunks = splitChapter(chapter, arcId, arcIdOrder(manifest, arcId));
            all.addAll(chunks);
        }
        List<Chunk> selected;
        if ("deep".equals(effective) || content.totalChars() <= budget) {
            selected = new ArrayList<>(all);
        } else {
            selected = selectChunks(manifest, content, all, budget);
        }
        selected.sort((a, b) -> {
            int arcCmp = Integer.compare(a.arcOrder(), b.arcOrder());
            if (arcCmp != 0) {
                return arcCmp;
            }
            int chapterCmp = Integer.compare(a.chapterOrder(), b.chapterOrder());
            if (chapterCmp != 0) {
                return chapterCmp;
            }
            return Integer.compare(a.chunkIndex(), b.chunkIndex());
        });
        long sampledChars = selected.stream().mapToLong(c -> c.text().length()).sum();
        List<String> warnings = new ArrayList<>(content.warnings());
        if (sampledChars < content.totalChars()) {
            warnings.add(String.format(Locale.ROOT, "高效采样：选中 %d/%d 字符（%.1f%%），知识库仍会入全量原文",
                    sampledChars, content.totalChars(), content.totalChars() == 0 ? 0
                            : sampledChars * 100.0 / content.totalChars()));
        }
        return new SamplingResult(requested, effective, content.totalChars(), sampledChars,
                all.size(), selected, budget, warnings);
    }

    /** 取某 arc 的合并文本（用于自动知识库派生文档）。 */
    public String arcText(RoleplayWorkspaceManifest manifest, ParsedContent content, String arcId) {
        List<String> sourceChapters = manifest.arcs() == null ? List.of() : manifest.arcs().stream()
                .filter(a -> a.id().equals(arcId))
                .findFirst()
                .map(RoleplayWorkspaceManifest.ManifestArc::sourceChapters)
                .orElse(List.of());
        StringBuilder builder = new StringBuilder();
        for (ParsedChapter chapter : content.chapters()) {
            if (!sourceChapters.isEmpty() && !sourceChapters.contains(chapter.id())) {
                continue;
            }
            if (!sourceChapters.isEmpty() && "ALL".equals(arcId) && !sourceChapters.contains(chapter.id())) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append("\n\n");
            }
            builder.append("# ").append(chapter.label()).append("\n\n").append(chapter.text());
        }
        return builder.toString();
    }

    /** 解析单个文件：md/txt 直读，其余复用 DocumentProcessingService。 */
    private String parseFile(Path file, String rel) {
        String ext = extensionOf(file.getFileName().toString());
        try {
            if ("md".equals(ext) || "txt".equals(ext)) {
                return RoleplayWorkspaceTextUtils.readText(file);
            }
            byte[] bytes = Files.readAllBytes(file);
            ProcessingProfile profile = documentProcessingService.resolveProfile(
                    "structured", "structure", 800, 0, false, "off", null);
            ProcessedDocument document = documentProcessingService.process(new DocumentProcessingRequest(
                    "rpws-" + RoleplayWorkspaceTextUtils.sha256(rel) + "-" + file.getFileName(),
                    null, new DocumentSource(file.getFileName().toString(), bytes), profile, false));
            if (document == null) {
                return "";
            }
            if (StringUtils.hasText(document.getContextText())) {
                return document.getContextText();
            }
            if (document.getBlocks() == null) {
                return "";
            }
            StringBuilder text = new StringBuilder();
            for (var block : document.getBlocks()) {
                if (block != null && StringUtils.hasText(block.getText())) {
                    text.append(block.getText()).append('\n');
                }
            }
            return text.toString();
        } catch (Exception exception) {
            log.warn("解析工作区文件失败 file={}: {}", rel, exception.getMessage());
            return "";
        }
    }

    /** 单章切块：按 chunkChars 切，优先在换行/段落边界断开。 */
    private List<Chunk> splitChapter(ParsedChapter chapter, String arcId, int arcOrder) {
        int size = Math.max(1000, properties.getChunkChars());
        String text = chapter.text();
        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + size);
            if (end < text.length()) {
                int cut = text.lastIndexOf('\n', end);
                if (cut > start + size / 2) {
                    end = cut + 1;
                }
            }
            String part = text.substring(start, end).trim();
            if (!part.isEmpty()) {
                chunks.add(new Chunk(arcId, chapter.id(), chapter.label(), chapter.order(), arcOrder,
                        index, start, end, part));
                index++;
            }
            start = end;
        }
        return chunks;
    }

    /** 预算内确定性选块：初始 arc 优先完整，其余 arc 至少一块后均匀补充。 */
    private List<Chunk> selectChunks(RoleplayWorkspaceManifest manifest, ParsedContent content,
                                     List<Chunk> all, long budget) {
        List<Chunk> chosen = new ArrayList<>();
        Set<String> chosenKeys = new HashSet<>();
        String initialArc = manifest.arcs() == null || manifest.arcs().isEmpty()
                ? (content.chapters().isEmpty() ? "ALL" : content.chapters().get(0).arcId())
                : manifest.arcs().get(0).id();
        List<Chunk> initial = all.stream().filter(c -> c.arcId().equals(initialArc)).toList();
        long initialBudget = Math.min(budget, Math.max(1, properties.getInitialArcMaxChars()));
        addEvenly(initial, chosen, chosenKeys, initialBudget);
        long used = chosen.stream().mapToLong(c -> c.text().length()).sum();
        long remaining = budget - used;
        if (remaining <= 200) {
            return chosen;
        }
        // 其余 arc 每个先保底一块（优先中点），再按剩余预算均匀补充
        Map<String, List<Chunk>> byArc = new LinkedHashMap<>();
        for (Chunk chunk : all) {
            if (!chunk.arcId().equals(initialArc)) {
                byArc.computeIfAbsent(chunk.arcId(), k -> new ArrayList<>()).add(chunk);
            }
        }
        for (Map.Entry<String, List<Chunk>> entry : byArc.entrySet()) {
            List<Chunk> list = entry.getValue();
            if (list.isEmpty()) {
                continue;
            }
            Chunk pick = list.get(list.size() / 2);
            if (remaining >= pick.text().length() || chosen.isEmpty()) {
                if (chosenKeys.add(key(pick))) {
                    chosen.add(pick);
                    remaining -= pick.text().length();
                }
            }
            if (remaining <= 200) {
                return chosen;
            }
        }
        // 用剩余预算在其余未选块里均匀采样
        List<Chunk> rest = all.stream()
                .filter(c -> !chosenKeys.contains(key(c)) && !c.arcId().equals(initialArc))
                .toList();
        addEvenly(rest, chosen, chosenKeys, remaining);
        return chosen;
    }

    /** 从列表按均匀索引选块，直到达到字符预算（至少保证已有块）。 */
    private void addEvenly(List<Chunk> source, List<Chunk> chosen, Set<String> chosenKeys, long budget) {
        if (source.isEmpty() || budget <= 0) {
            return;
        }
        long total = source.stream().mapToLong(c -> c.text().length()).sum();
        if (total <= budget) {
            for (Chunk chunk : source) {
                if (chosenKeys.add(key(chunk))) {
                    chosen.add(chunk);
                }
            }
            return;
        }
        long used = 0;
        int n = source.size();
        double step = Math.max(1.0, (double) n / Math.max(1, budget / Math.max(1, properties.getChunkChars())));
        for (double pos = 0; pos < n && used < budget; pos += step) {
            Chunk chunk = source.get(Math.min(n - 1, (int) pos));
            if (chosenKeys.add(key(chunk))) {
                chosen.add(chunk);
                used += chunk.text().length();
            }
            if (step == 1.0 && pos > n) {
                break;
            }
        }
        // 保证至少选一块
        if (chosen.isEmpty()) {
            Chunk first = source.get(0);
            if (chosenKeys.add(key(first))) {
                chosen.add(first);
            }
        }
    }

    private String key(Chunk chunk) {
        return chunk.arcId() + "|" + chunk.chapterId() + "|" + chunk.chunkIndex();
    }

    private int arcIdOrder(RoleplayWorkspaceManifest manifest, String arcId) {
        if (manifest.arcs() == null) {
            return 0;
        }
        for (int i = 0; i < manifest.arcs().size(); i++) {
            if (manifest.arcs().get(i).id().equals(arcId)) {
                return manifest.arcs().get(i).order();
            }
        }
        return 0;
    }

    private Map<String, String> arcChapterMap(RoleplayWorkspaceManifest manifest) {
        Map<String, String> map = new LinkedHashMap<>();
        if (manifest.arcs() != null) {
            for (RoleplayWorkspaceManifest.ManifestArc arc : manifest.arcs()) {
                for (String chapterId : arc.sourceChapters()) {
                    map.put(chapterId, arc.id());
                }
            }
        }
        return map;
    }

    private String normalizeDepth(String depth) {
        if (!StringUtils.hasText(depth)) {
            return "auto";
        }
        String value = depth.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "quick", "standard", "deep" -> value;
            default -> "auto";
        };
    }

    private String resolveDepth(String requested, long totalChars) {
        if ("auto".equals(requested)) {
            return totalChars <= 1_500_000L ? "standard" : "quick";
        }
        return requested;
    }

    private Path resolveSafe(Path root, String rel) {
        if (rel == null || rel.isBlank()) {
            return null;
        }
        Path resolved = root.resolve(rel).normalize();
        return resolved.startsWith(root) ? resolved : null;
    }

    private String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 解析后的章节。 */
    public record ParsedChapter(
            String id,
            String label,
            int order,
            String arcId,
            boolean extra,
            String text,
            List<String> sourceFiles,
            long charCount) {
    }

    /** 解析后的工作区内容。 */
    public record ParsedContent(
            List<ParsedChapter> chapters,
            String notesText,
            long totalChars,
            List<String> warnings) {
    }

    /** 单块。 */
    public record Chunk(
            String arcId,
            String chapterId,
            String chapterLabel,
            int chapterOrder,
            int arcOrder,
            int chunkIndex,
            int charStart,
            int charEnd,
            String text) {
    }

    /** 采样结果。 */
    public record SamplingResult(
            String requestedDepth,
            String effectiveDepth,
            long totalChars,
            long sampledChars,
            int totalChunks,
            List<Chunk> chunks,
            long budgetChars,
            List<String> warnings) {
    }
}
