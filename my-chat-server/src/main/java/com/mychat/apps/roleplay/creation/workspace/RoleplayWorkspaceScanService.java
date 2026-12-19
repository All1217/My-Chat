package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.config.IngestProperties;
import com.mychat.utils.WorkspaceUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 最小工作区 W1：目录校验、递归扫描、忽略/去重、语言集合识别、章节与 arc 分组。
 * <p>全部确定性逻辑，不调用 LLM，不改动源目录。</p>
 */
@Slf4j
@Service
public class RoleplayWorkspaceScanService {

    private static final Set<String> IGNORED_DIRS = Set.of(
            ".git", ".github", "node_modules", "dist", "build", "out", "target",
            "book", "res", "assets", "imgs", "images", "static", "fonts",
            "__pycache__", "downloads", ".idea", ".vscode");
    private static final Pattern CHAPTER_DIR = Pattern.compile(
            "^(?i)(chapter|ch|vol|volume|part)[_-]?\\d+.*$");
    private static final Pattern EXTRA_NAME = Pattern.compile(
            "(?i)(^|[^a-z0-9])(999|if|extra|special)([^a-z0-9]|$)|番外|外传");
    private static final int MAX_WALK_FILES = 30_000;
    private static final int MAX_NOTES = 10;
    private static final long MAX_NOTE_BYTES = 2L * 1024L * 1024L;

    private final RoleplayWorkspaceProperties properties;
    private final IngestProperties ingestProperties;
    private final WorkspaceUtil workspaceUtil;

    /** 注入配置、入库白名单与工作区路径校验。 */
    public RoleplayWorkspaceScanService(RoleplayWorkspaceProperties properties,
                                        IngestProperties ingestProperties,
                                        WorkspaceUtil workspaceUtil) {
        this.properties = properties;
        this.ingestProperties = ingestProperties;
        this.workspaceUtil = workspaceUtil;
    }

    /** 预扫描：返回识别报告（不落库）。 */
    public RoleplayWorkspaceScanVO scan(String path, String collectionId, boolean includeExtras) {
        ScanOutcome outcome = doScan(path, collectionId, includeExtras);
        ManifestBuild build = outcome.build();
        RoleplayWorkspaceManifest manifest = build.manifest();
        List<RoleplayWorkspaceScanVO.ChapterInfo> chapterInfos = new ArrayList<>();
        for (RoleplayWorkspaceManifest.ManifestChapter chapter : manifest.chapters()) {
            chapterInfos.add(new RoleplayWorkspaceScanVO.ChapterInfo(
                    chapter.id(), chapter.label(), chapter.order(), chapter.files().size(),
                    chapter.charCount(), chapter.extra()));
        }
        int selectedFiles = manifest.chapters().stream().mapToInt(c -> c.files().size()).sum()
                + manifest.supplementaryFiles().size();
        long selectedBytes = outcome.selectedBytes();
        return new RoleplayWorkspaceScanVO(
                manifest.sourcePath(),
                outcome.rootPath(),
                build.collections(),
                manifest.collectionId(),
                chapterInfos,
                manifest.ignored(),
                new RoleplayWorkspaceScanVO.ScanStats(
                        manifest.totalFiles(), manifest.totalBytes(), selectedFiles, selectedBytes,
                        manifest.totalChars(), manifest.chapters().size(),
                        Math.max(0, manifest.totalFiles() - selectedFiles),
                        Math.max(0, manifest.totalBytes() - selectedBytes)),
                manifest.warnings());
    }

    /** 构建落库清单；start 与 scan 共用同一套确定性规则。 */
    public RoleplayWorkspaceManifest buildManifest(String path, String collectionId,
                                                   boolean includeExtras) {
        return doScan(path, collectionId, includeExtras).build().manifest();
    }

    /** 解析路径并执行一次扫描；build 封装按需生成 manifest/VO 数据。 */
    private ScanOutcome doScan(String rawPath, String requestedCollectionId, boolean includeExtras) {
        if (!StringUtils.hasText(rawPath)) {
            throw new IllegalArgumentException("目录路径不能为空");
        }
        Path sourcePath = Paths.get(rawPath.trim()).toAbsolutePath().normalize();
        workspaceUtil.validateWorkspacePath(sourcePath.toString());
        if (Files.isSymbolicLink(sourcePath)) {
            throw new IllegalArgumentException("暂不支持符号链接目录，请选择真实目录");
        }
        Set<String> allowed = ingestProperties.allowedExtSet();
        List<CandidateFile> candidates = new ArrayList<>();
        Map<String, IgnoredAccumulator> ignoredMap = new LinkedHashMap<>();
        int totalFiles = 0;
        long totalBytes = 0;
        long maxFileBytes = Math.min(
                (long) properties.getMaxFileMb() * 1024L * 1024L,
                ingestProperties.maxFileSizeBytes());

        try (Stream<Path> stream = Files.walk(sourcePath)) {
            List<Path> paths = stream.toList();
            for (Path p : paths) {
                if (Files.isDirectory(p)) {
                    continue;
                }
                if (++totalFiles > MAX_WALK_FILES) {
                    throw new IllegalArgumentException("目录文件过多（超过 " + MAX_WALK_FILES
                            + " 个），请先整理出正文目录后再导入");
                }
                if (Files.isSymbolicLink(p)) {
                    ignoredMap.computeIfAbsent("符号链接跳过", k -> new IgnoredAccumulator("符号链接跳过", "symbolic-link"))
                            .add(1, safeSize(p));
                    continue;
                }
                long size = safeSize(p);
                totalBytes += size;
                String rel = RoleplayWorkspaceTextUtils.slashPath(sourcePath.relativize(p));
                String ext = extensionOf(p.getFileName().toString());
                String ignoredDir = ignoredDirOf(rel);
                if (ignoredDir != null) {
                    addIgnored(ignoredMap, "忽略目录: " + ignoredDir, ignoredDir, 1, size);
                    continue;
                }
                if (!allowed.contains(ext)) {
                    String label = ext.isEmpty() ? "无扩展名" : "." + ext;
                    addIgnored(ignoredMap, "不支持的类型: " + label, label, 1, size);
                    continue;
                }
                if (size > maxFileBytes) {
                    addIgnored(ignoredMap, "超过单文件上限", "oversize", 1, size);
                    continue;
                }
                candidates.add(new CandidateFile(p, rel, ext, size, countCharsIfCheap(p, ext)));
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("扫描目录失败：" + exception.getMessage());
        }

        // 1. 发现章节集合（包含 chapterXXX 子目录的目录；忽略目录内文件已在候选外）
        Map<Path, Set<Path>> chapterDirsByCollection = new LinkedHashMap<>();
        for (CandidateFile file : candidates) {
            Path parent = file.path().getParent();
            while (parent != null && parent.startsWith(sourcePath) && !parent.equals(sourcePath)) {
                if (CHAPTER_DIR.matcher(parent.getFileName().toString()).matches()) {
                    Path collectionDir = parent.getParent();
                    if (collectionDir != null && collectionDir.startsWith(sourcePath)) {
                        chapterDirsByCollection.computeIfAbsent(collectionDir, k -> new LinkedHashSet<>())
                                .add(parent);
                    }
                    break;
                }
                parent = parent.getParent();
            }
        }
        List<CollectionCandidate> collections = new ArrayList<>();
        for (Map.Entry<Path, Set<Path>> entry : chapterDirsByCollection.entrySet()) {
            Path dir = entry.getKey();
            String relDir = dir.equals(sourcePath) ? "." : RoleplayWorkspaceTextUtils.slashPath(sourcePath.relativize(dir));
            List<CandidateFile> files = candidates.stream()
                    .filter(f -> f.path().startsWith(dir)).toList();
            if (files.isEmpty()) {
                continue;
            }
            collectionFrom(dir, relDir, files, entry.getValue().size()).ifPresent(collections::add);
        }
        if (collections.isEmpty()) {
            // 回退：整个目录即一个集合，章节由顶层子目录或文件构成
            collectionFrom(sourcePath, ".", candidates, 0).ifPresent(collections::add);
        }
        if (collections.isEmpty()) {
            throw new IllegalArgumentException("目录中没有可用的文本资料（支持 "
                    + String.join("/", allowed.stream().sorted().toList()) + "）");
        }
        collections.sort(Comparator.comparingLong(CollectionCandidate::charCount).reversed()
                .thenComparing(c -> c.relDir()));

        // 2. 选择集合：指定 > 中文 > 最大
        CollectionCandidate selected = null;
        if (StringUtils.hasText(requestedCollectionId)) {
            for (CollectionCandidate c : collections) {
                if (c.relDir().equals(requestedCollectionId.trim())) {
                    selected = c;
                    break;
                }
            }
            if (selected == null) {
                throw new IllegalArgumentException("未找到所选资料集合：" + requestedCollectionId);
            }
        } else {
            selected = collections.stream()
                    .filter(c -> "zh".equals(c.language()))
                    .max(Comparator.comparingLong(CollectionCandidate::charCount))
                    .orElse(collections.get(0));
        }
        // 非选中集合计入忽略组
        for (CollectionCandidate c : collections) {
            if (c == selected) {
                continue;
            }
            addIgnored(ignoredMap, "未选集合: " + c.relDir() + "（" + c.language() + "）",
                    c.relDir(), c.files().size(),
                    c.files().stream().mapToLong(CandidateFile::size).sum());
        }

        // 3. 章节单元与补充资料
        List<RawChapter> rawChapters = buildRawChapters(sourcePath, selected, candidates);
        List<CandidateFile> notes = findSupplementary(sourcePath, selected, candidates);

        // 4. 内容哈希去重（章节 + 补充资料）
        Set<String> seenHashes = new HashSet<>();
        Set<CandidateFile> removed = new HashSet<>();
        for (RawChapter chapter : rawChapters) {
            List<CandidateFile> kept = new ArrayList<>();
            for (CandidateFile file : chapter.files()) {
                String hash = hashQuiet(file.path());
                if (seenHashes.add(hash)) {
                    kept.add(file);
                } else {
                    removed.add(file);
                    addIgnored(ignoredMap, "重复内容（哈希相同）", file.rel(), 1, file.size());
                }
            }
            chapter.files().clear();
            chapter.files().addAll(kept);
        }
        List<CandidateFile> keptNotes = new ArrayList<>();
        for (CandidateFile note : notes) {
            String hash = hashQuiet(note.path());
            if (seenHashes.add(hash)) {
                keptNotes.add(note);
            } else {
                removed.add(note);
                addIgnored(ignoredMap, "重复内容（哈希相同）", note.rel(), 1, note.size());
            }
        }

        // 5. 过滤 IF/外传与空章节、自然排序
        List<RawChapter> chapters = new ArrayList<>();
        for (RawChapter chapter : rawChapters) {
            if (chapter.files().isEmpty()) {
                continue;
            }
            boolean extra = isExtra(chapter.id());
            if (extra && !includeExtras) {
                addIgnored(ignoredMap, "IF/外传（默认排除）", chapter.id(),
                        chapter.files().size(), chapter.files().stream().mapToLong(CandidateFile::size).sum());
                continue;
            }
            chapter.extra(extra);
            chapter.charCount(chapter.files().stream().mapToLong(CandidateFile::charCount).sum());
            chapters.add(chapter);
        }
        chapters.sort(Comparator.comparing(RawChapter::id, RoleplayWorkspaceTextUtils.naturalOrder()));
        if (chapters.isEmpty()) {
            throw new IllegalArgumentException("目录中没有可用的文本资料（可能全部被排除或为空）");
        }
        int order = 0;
        for (RawChapter chapter : chapters) {
            chapter.order(++order);
        }
        int selectedFileCount = chapters.stream().mapToInt(c -> c.files().size()).sum() + keptNotes.size();
        if (selectedFileCount > properties.getMaxFiles()) {
            throw new IllegalArgumentException("有效文本文件 " + selectedFileCount + " 个，超过上限 "
                    + properties.getMaxFiles() + "，请先拆分或缩小目录范围");
        }
        long totalChars = chapters.stream().mapToLong(RawChapter::charCount).sum();
        if (totalChars > properties.getMaxTotalChars()) {
            throw new IllegalArgumentException("有效文本约 " + totalChars + " 字符，超过上限 "
                    + properties.getMaxTotalChars() + "；请缩小目录范围后再导入");
        }

        // 6. 组装清单与 arc（P1 arc = 章节单元；超出 maxArcs 时相邻分组）
        List<RoleplayWorkspaceManifest.ManifestChapter> manifestChapters = new ArrayList<>();
        for (RawChapter chapter : chapters) {
            List<String> relFiles = chapter.files().stream().map(CandidateFile::rel).toList();
            manifestChapters.add(new RoleplayWorkspaceManifest.ManifestChapter(
                    chapter.id(), chapter.label(), chapter.order(), chapter.extra(),
                    chapter.charCount(), relFiles));
        }
        List<RoleplayWorkspaceManifest.ManifestArc> arcs = buildArcs(chapters);
        List<String> noteRels = keptNotes.stream().map(CandidateFile::rel).toList();
        List<String> warnings = new ArrayList<>();
        if (totalChars == 0) {
            warnings.add("选中文件均为二进制/结构化文档，字符数待解析阶段统计");
        }
        if (chapters.size() > properties.getMaxArcs()) {
            warnings.add("章节数 " + chapters.size() + " 超过 maxArcs=" + properties.getMaxArcs()
                    + "，已按相邻章节分组为 " + arcs.size() + " 个篇章（P1 确定性分组）");
        }
        long selectedBytes = chapters.stream().flatMap(c -> c.files().stream())
                .mapToLong(CandidateFile::size).sum()
                + keptNotes.stream().mapToLong(CandidateFile::size).sum();
        List<RoleplayWorkspaceScanVO.IgnoredGroup> ignored = ignoredMap.values().stream()
                .map(IgnoredAccumulator::toGroup)
                .sorted(Comparator.comparingLong(RoleplayWorkspaceScanVO.IgnoredGroup::bytes).reversed())
                .toList();
        RoleplayWorkspaceManifest manifest = new RoleplayWorkspaceManifest(
                sourcePath.toString(), selected.relDir(), selected.language(), includeExtras,
                totalFiles, totalBytes, totalChars, manifestChapters, arcs, noteRels, ignored, warnings);
        List<RoleplayWorkspaceScanVO.CollectionInfo> collectionInfos = new ArrayList<>();
        for (CollectionCandidate c : collections) {
            collectionInfos.add(new RoleplayWorkspaceScanVO.CollectionInfo(
                    c.relDir(), RoleplayWorkspaceTextUtils.slashPath(sourcePath.relativize(c.dir())),
                    c.language(), c.files().size(), c.charCount(), c.chapterCount(),
                    c == selected));
        }
        return new ScanOutcome(manifest, collectionInfos, selectedBytes,
                selected.dir().toString());
    }

    /** 构造原始章节列表：目录式优先，否则按顶层子目录/文件回退。 */
    private List<RawChapter> buildRawChapters(Path sourcePath, CollectionCandidate selected,
                                              List<CandidateFile> allCandidates) {
        List<RawChapter> chapters = new ArrayList<>();
        Set<String> chapterDirNames = new LinkedHashSet<>();
        for (CandidateFile file : selected.files()) {
            Path parent = file.path().getParent();
            while (parent != null && !parent.equals(selected.dir())
                    && parent.startsWith(selected.dir())) {
                if (CHAPTER_DIR.matcher(parent.getFileName().toString()).matches()
                        && parent.getParent().equals(selected.dir())) {
                    chapterDirNames.add(parent.getFileName().toString());
                    break;
                }
                parent = parent.getParent();
            }
        }
        if (!chapterDirNames.isEmpty()) {
            List<String> sorted = RoleplayWorkspaceTextUtils.sortedNatural(new ArrayList<>(chapterDirNames));
            for (String dirName : sorted) {
                Path chapterDir = selected.dir().resolve(dirName);
                List<CandidateFile> files = selected.files().stream()
                        .filter(f -> f.path().startsWith(chapterDir))
                        .sorted(Comparator.comparing(CandidateFile::rel, RoleplayWorkspaceTextUtils.naturalOrder()))
                        .toList();
                if (!files.isEmpty()) {
                    chapters.add(new RawChapter(dirName, dirName, files));
                }
            }
            return chapters;
        }
        // 回退 1：顶层子目录作为章节
        Map<String, List<CandidateFile>> byTopDir = new LinkedHashMap<>();
        List<CandidateFile> rootFiles = new ArrayList<>();
        for (CandidateFile file : selected.files()) {
            Path rel = sourcePath.relativize(file.path());
            if (rel.getNameCount() > 1) {
                byTopDir.computeIfAbsent(rel.getName(0).toString(), k -> new ArrayList<>()).add(file);
            } else {
                rootFiles.add(file);
            }
        }
        if (!byTopDir.isEmpty()) {
            List<String> dirs = RoleplayWorkspaceTextUtils.sortedNatural(new ArrayList<>(byTopDir.keySet()));
            for (String dir : dirs) {
                List<CandidateFile> files = byTopDir.get(dir).stream()
                        .sorted(Comparator.comparing(CandidateFile::rel, RoleplayWorkspaceTextUtils.naturalOrder()))
                        .toList();
                chapters.add(new RawChapter(dir, dir, new ArrayList<>(files)));
            }
            return chapters;
        }
        // 回退 2：每个文件一个章节
        rootFiles.sort(Comparator.comparing(CandidateFile::rel, RoleplayWorkspaceTextUtils.naturalOrder()));
        for (CandidateFile file : rootFiles) {
            String name = file.path().getFileName().toString();
            chapters.add(new RawChapter(name, name, new ArrayList<>(List.of(file))));
        }
        return chapters;
    }

    /** 同集合父目录下直接的 md/txt 说明文件（如 character.md）作为补充资料。 */
    private List<CandidateFile> findSupplementary(Path sourcePath, CollectionCandidate selected,
                                                  List<CandidateFile> allCandidates) {
        if (selected.dir().equals(sourcePath) || selected.dir().getParent() == null) {
            return List.of();
        }
        Path parent = selected.dir().getParent();
        Set<String> selectedCollectionDirs = new HashSet<>();
        // 只在同父下的顶层文本文件；不递归进其它集合
        List<CandidateFile> notes = new ArrayList<>();
        long total = 0;
        Set<String> used = new HashSet<>();
        for (CandidateFile file : allCandidates) {
            if (!file.path().getParent().equals(parent)) {
                continue;
            }
            if (notes.size() >= MAX_NOTES || total + file.size() > MAX_NOTE_BYTES) {
                break;
            }
            String ext = file.ext();
            if (!"md".equals(ext) && !"txt".equals(ext)) {
                continue;
            }
            if (used.add(file.path().toString())) {
                notes.add(file);
                total += file.size();
            }
        }
        notes.sort(Comparator.comparing(CandidateFile::rel, RoleplayWorkspaceTextUtils.naturalOrder()));
        return notes;
    }

    /** 构造集合候选并识别语言。 */
    private java.util.Optional<CollectionCandidate> collectionFrom(Path dir, String relDir,
                                                                  List<CandidateFile> files,
                                                                  int chapterCount) {
        if (files.isEmpty()) {
            return java.util.Optional.empty();
        }
        int han = 0;
        int kana = 0;
        int sampled = 0;
        for (CandidateFile file : files) {
            if (sampled >= 8 || (!"md".equals(file.ext()) && !"txt".equals(file.ext()))) {
                continue;
            }
            try {
                String text = RoleplayWorkspaceTextUtils.readText(file.path());
                int[] counts = RoleplayWorkspaceTextUtils.hanKana(text.length() > 20_000
                        ? text.substring(0, 20_000) : text);
                han += counts[0];
                kana += counts[1];
                sampled++;
            } catch (Exception ignored) {
                // 单个样本读取失败不影响集合识别
            }
        }
        String language = "other";
        if (han + kana > 0) {
            language = (kana > 0 && kana * 5 > han) ? "ja" : "zh";
        }
        long chars = files.stream().mapToLong(CandidateFile::charCount).sum();
        return java.util.Optional.of(new CollectionCandidate(
                dir.equals(dir.getRoot()) ? "." : relDir, dir, relDir, language,
                files, chapterCount, chars));
    }

    /** 超过 maxArcs 时按相邻章节均匀分组；id 满足 RoleplayArcRules。 */
    private List<RoleplayWorkspaceManifest.ManifestArc> buildArcs(List<RawChapter> chapters) {
        List<RoleplayWorkspaceManifest.ManifestArc> arcs = new ArrayList<>();
        Set<String> used = new HashSet<>();
        if (chapters.size() == 1) {
            RawChapter chapter = chapters.get(0);
            arcs.add(new RoleplayWorkspaceManifest.ManifestArc(
                    "ALL", chapter.label(), 1, List.of(chapter.id()), chapter.charCount()));
            return arcs;
        }
        int maxArcs = Math.max(1, properties.getMaxArcs());
        if (chapters.size() <= maxArcs) {
            int index = 0;
            for (RawChapter chapter : chapters) {
                String arcId = arcIdFor(chapter.id(), used, ++index);
                arcs.add(new RoleplayWorkspaceManifest.ManifestArc(
                        arcId, chapter.label(), index, List.of(chapter.id()), chapter.charCount()));
            }
            return arcs;
        }
        int n = chapters.size();
        for (int g = 0; g < maxArcs; g++) {
            int start = g * n / maxArcs;
            int end = (g + 1) * n / maxArcs;
            if (start >= end) {
                continue;
            }
            List<RawChapter> group = chapters.subList(start, end);
            RawChapter first = group.get(0);
            RawChapter last = group.get(group.size() - 1);
            String label = group.size() == 1 ? first.label() : first.label() + "–" + last.label();
            String arcId = arcIdFor(first.id(), used, arcs.size() + 1);
            long chars = group.stream().mapToLong(RawChapter::charCount).sum();
            List<String> sources = group.stream().map(RawChapter::id).toList();
            arcs.add(new RoleplayWorkspaceManifest.ManifestArc(arcId, label, arcs.size() + 1, sources, chars));
        }
        return arcs;
    }

    /** 生成合法且不重复的 arc id；不合法则用 arc_01。 */
    private String arcIdFor(String chapterId, Set<String> used, int index) {
        String candidate = chapterId == null ? "" : chapterId.trim();
        if (candidate.matches("^[A-Za-z0-9_-]{1,32}$")
                && !"ALL".equalsIgnoreCase(candidate) && used.add(candidate)) {
            return candidate;
        }
        String fallback = String.format(Locale.ROOT, "arc_%02d", index);
        used.add(fallback);
        return fallback;
    }

    /** 目录名是否属于忽略目录（任一路径段）。 */
    private String ignoredDirOf(String relPath) {
        for (String seg : relPath.split("/")) {
            if (IGNORED_DIRS.contains(seg.toLowerCase(Locale.ROOT))) {
                return seg;
            }
        }
        return null;
    }

    /** 是否 IF/外传章节。 */
    private boolean isExtra(String id) {
        String value = id == null ? "" : id;
        return value.toLowerCase(Locale.ROOT).contains("999") || EXTRA_NAME.matcher(value).find();
    }

    /** 小写扩展名。 */
    private String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 仅 md/txt 在扫描阶段统计字符数（避免扫描阶段解析二进制文档）。 */
    private long countCharsIfCheap(Path file, String ext) {
        if (!"md".equals(ext) && !"txt".equals(ext) && !"html".equals(ext) && !"htm".equals(ext)) {
            return 0;
        }
        try {
            return RoleplayWorkspaceTextUtils.readText(file).length();
        } catch (Exception exception) {
            return 0;
        }
    }

    /** 累加忽略组。 */
    private void addIgnored(Map<String, IgnoredAccumulator> map, String reason, String path,
                            int files, long bytes) {
        String key = reason + "|" + path;
        map.computeIfAbsent(key, k -> new IgnoredAccumulator(reason, path)).add(files, bytes);
    }

    private long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException exception) {
            return 0;
        }
    }

    private String hashQuiet(Path p) {
        try {
            return RoleplayWorkspaceTextUtils.sha256(p);
        } catch (IOException exception) {
            return "unreadable:" + p;
        }
    }

    private record CandidateFile(Path path, String rel, String ext, long size, long charCount) {
    }

    private static final class RawChapter {
        private final String id;
        private final String label;
        private final List<CandidateFile> files;
        private int order;
        private boolean extra;
        private long charCount;

        private RawChapter(String id, String label, List<CandidateFile> files) {
            this.id = id;
            this.label = label;
            this.files = new ArrayList<>(files);
        }

        String id() {
            return id;
        }

        String label() {
            return label;
        }

        List<CandidateFile> files() {
            return files;
        }

        int order() {
            return order;
        }

        void order(int order) {
            this.order = order;
        }

        boolean extra() {
            return extra;
        }

        void extra(boolean extra) {
            this.extra = extra;
        }

        long charCount() {
            return charCount;
        }

        void charCount(long charCount) {
            this.charCount = charCount;
        }
    }

    private static final class IgnoredAccumulator {
        private final String reason;
        private final String path;
        private int files;
        private long bytes;

        private IgnoredAccumulator(String reason, String path) {
            this.reason = reason;
            this.path = path;
        }

        void add(int count, long size) {
            this.files += count;
            this.bytes += size;
        }

        RoleplayWorkspaceScanVO.IgnoredGroup toGroup() {
            return new RoleplayWorkspaceScanVO.IgnoredGroup(reason, path, files, bytes);
        }
    }

    private record CollectionCandidate(
            String id,
            Path dir,
            String relDir,
            String language,
            List<CandidateFile> files,
            int chapterCount,
            long charCount) {
    }

    private record ScanOutcome(
            RoleplayWorkspaceManifest manifest,
            List<RoleplayWorkspaceScanVO.CollectionInfo> collections,
            long selectedBytes,
            String rootPath) {

        ManifestBuild build() {
            return new ManifestBuild(manifest, collections);
        }
    }

    private record ManifestBuild(
            RoleplayWorkspaceManifest manifest,
            List<RoleplayWorkspaceScanVO.CollectionInfo> collections) {
    }
}
