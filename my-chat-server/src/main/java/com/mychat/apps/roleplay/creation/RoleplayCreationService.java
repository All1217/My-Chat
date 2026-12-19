package com.mychat.apps.roleplay.creation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayCreationDraft;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayCreationDraftVO;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.mapper.RoleplayCreationDraftMapper;
import com.mychat.config.IngestProperties;
import com.mychat.document.DocumentProcessingService;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.job.AsyncJobService;
import com.mychat.vo.AsyncJobVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** 角色创作工作台：上传资料 → 异步抽取角色卡/世界书 → 人工编辑后保存为角色。 */
@Slf4j
@Service
public class RoleplayCreationService {

    public static final String JOB_TYPE = "roleplay_creation_extract";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";
    private static final int MAX_FILES = 5;
    private static final long MAX_TOTAL_BYTES = 30L * 1024L * 1024L;
    private static final int MAX_SOURCE_CHARS = 24_000;
    private static final int MAX_ERROR_CHARS = 1_000;
    private static final int MAX_LORE_ENTRIES = 50;
    private static final int MAX_KEYS = 20;
    private static final int MAX_KEY_CHARS = 40;
    private static final int MAX_CONTENT_CHARS = 2_000;
    private static final String CREATION_DIR = "roleplay-creation";

    private static final String CREATION_SYSTEM = """
            你是角色扮演角色卡编辑。根据给定资料抽取一张角色卡和若干世界书条目，只输出一个 JSON 对象，
            不要 Markdown 代码块，不要解释。
            只使用资料里出现的事实，不编造姓名、关系、地点或秘密；资料不足的字段留空字符串。
            角色卡的 name、description、firstMessage 必填；firstMessage 用动作描写与台词定下语气。
            lorebookEntries 只抽取明确、可独立成条的世界设定（最多 20 条），keys 必须是资料中出现过的触发词；
            content 1–2000 字；priority 0–1000（越大越先）；position 只能 BEFORE_ROLE 或 AFTER_ROLE。
            """;

    private static final String CREATION_SCHEMA = """
            只输出一个 JSON 对象：
            {"card":{"name":"","tagline":"","description":"","personality":"","scenario":"",
            "firstMessage":"","exampleDialogue":"","systemPrompt":"","tags":[""]},
            "lorebookEntries":[{"keys":["关键词"],"content":"","priority":100,
            "position":"BEFORE_ROLE|AFTER_ROLE","enabled":true}]}
            card.name/description/firstMessage 不能为空；lorebookEntries 可为空数组。
            """;

    private final RoleplayCreationDraftMapper draftMapper;
    private final IngestProperties ingestProperties;
    private final DocumentProcessingService documentProcessingService;
    private final StructuredOutputRepairService repairService;
    private final ChatClient chatClient;
    private final RoleplayCharacterService characterService;
    private final RoleplayLorebookService lorebookService;
    private final AsyncJobService asyncJobService;
    private final ObjectMapper objectMapper;
    private final boolean inline;

    /** 注入草稿 Mapper、上传配置、文档处理、抽取模型、角色/世界书服务与异步任务。 */
    public RoleplayCreationService(
            RoleplayCreationDraftMapper draftMapper,
            IngestProperties ingestProperties,
            DocumentProcessingService documentProcessingService,
            StructuredOutputRepairService repairService,
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            RoleplayCharacterService characterService,
            RoleplayLorebookService lorebookService,
            @Lazy AsyncJobService asyncJobService,
            ObjectMapper objectMapper,
            @Value("${roleplay.creation.inline:false}") boolean inline) {
        this.draftMapper = draftMapper;
        this.ingestProperties = ingestProperties;
        this.documentProcessingService = documentProcessingService;
        this.repairService = repairService;
        this.chatClient = chatClient;
        this.characterService = characterService;
        this.lorebookService = lorebookService;
        this.asyncJobService = asyncJobService;
        this.objectMapper = objectMapper;
        this.inline = inline;
    }

    /** 提交抽取：校验并落盘资料 → 建 PENDING 草稿 → 异步执行或 inline 直接跑。 */
    public RoleplayCreationDraftVO submit(List<MultipartFile> files) {
        List<UploadFile> uploads = validateFiles(files);
        String draftId = newId();
        Path dir = draftDir(draftId);
        List<String> names = new ArrayList<>();
        try {
            // 1. 资料落到独立草稿目录，文件名去路径并去重
            Files.createDirectories(dir);
            Set<String> used = new HashSet<>();
            for (UploadFile upload : uploads) {
                String name = uniqueName(upload.filename(), used);
                Files.write(dir.resolve(name), upload.bytes());
                names.add(name);
            }
        } catch (IOException exception) {
            cleanup(dir);
            throw new IllegalStateException("资料保存失败，请重试");
        }

        // 2. 建 PENDING 草稿；落库失败回收目录，避免残留文件
        RoleplayCreationDraft draft = new RoleplayCreationDraft();
        draft.setId(draftId);
        draft.setStatus(STATUS_PENDING);
        draft.setSourceFiles(writeJson(names));
        try {
            draftMapper.insert(draft);
        } catch (RuntimeException exception) {
            cleanup(dir);
            throw exception;
        }

        // 3. inline 模式直接跑；否则提交异步任务，提交失败回退同步（避免草稿永远 PENDING）
        if (inline) {
            run(draftId);
        } else {
            try {
                AsyncJobVO job = asyncJobService.submit(JOB_TYPE, "角色创作抽取", draftId, "{}");
                if (job != null) {
                    draft.setJobId(job.getId());
                    draftMapper.updateById(draft);
                }
            } catch (Exception exception) {
                log.warn("提交创作抽取任务失败，回退同步 draftId={}: {}", draftId, exception.getMessage());
                run(draftId);
            }
        }
        return get(draftId);
    }

    /** 查询草稿；不存在抛 400。 */
    public RoleplayCreationDraftVO get(String draftId) {
        return toVO(requireDraft(draftId));
    }

    /** 执行抽取：解析资料 → 截断 24,000 字 → 模型抽取/修复 → 校验 → 写 SUCCEEDED/FAILED；清理临时目录。 */
    public void run(String draftId) {
        RoleplayCreationDraft draft = requireDraft(draftId);
        if (STATUS_SUCCEEDED.equals(draft.getStatus())) {
            return;
        }
        draft.setStatus(STATUS_RUNNING);
        draft.setErrorMessage(null);
        draftMapper.updateById(draft);
        Path dir = draftDir(draftId);
        try {
            // 1. 读取草稿目录内资料并解析，拼接后截断
            List<String> filenames = readStringList(draft.getSourceFiles());
            if (filenames.isEmpty()) {
                throw new IllegalArgumentException("草稿缺少资料文件，请重新上传");
            }
            ProcessingProfile profile = documentProcessingService.resolveProfile(
                    "structured", "structure", 800, 0, false, "off", null);
            String sourceText = extractSourceText(dir, filenames, draftId, profile);
            if (!StringUtils.hasText(sourceText)) {
                throw new IllegalArgumentException("资料未解析出可用文本，请检查文件内容或换用文本类资料");
            }

            // 2. 调模型抽取 + Schema 修复 + 字段校验/归一化
            String raw = chatClient.prompt()
                    .system(CREATION_SYSTEM)
                    .user(userPrompt(sourceText))
                    .call()
                    .content();
            RoleplayCreationPayload payload = repairService.parseOrRepair(
                    raw, RoleplayCreationPayload.class, CREATION_SCHEMA);
            RoleplayCreationPayload sanitized = sanitize(payload);

            // 3. 写 SUCCEEDED 与 draft_json
            draft.setDraftJson(writeJson(sanitized));
            draft.setStatus(STATUS_SUCCEEDED);
            draft.setErrorMessage(null);
            draft.setFinishedAt(LocalDateTime.now());
            draftMapper.updateById(draft);
        } catch (Exception exception) {
            // 失败落 FAILED + 可读错误（截断 1000 字），由前端轮询展示
            String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            message = truncate(message, MAX_ERROR_CHARS);
            log.warn("角色创作抽取失败 draftId={}: {}", draftId, message);
            draft.setStatus(STATUS_FAILED);
            draft.setErrorMessage(message);
            draft.setFinishedAt(LocalDateTime.now());
            draftMapper.updateById(draft);
        } finally {
            cleanup(dir);
        }
    }

    /** 保存草稿为角色：角色卡 + 世界书条目同事务落库；草稿必须 SUCCEEDED。 */
    @Transactional
    public RoleplayCardVO save(String draftId, RoleplayCreationSaveRequest request) {
        RoleplayCreationDraft draft = requireDraft(draftId);
        if (!STATUS_SUCCEEDED.equals(draft.getStatus())) {
            throw new IllegalStateException("草稿尚未抽取成功，无法保存");
        }
        if (request == null || request.card() == null) {
            throw new IllegalArgumentException("角色卡不能为空");
        }
        RoleplayCardVO card = characterService.create(request.card());
        if (request.lorebookEntries() != null) {
            for (RoleplayLorebookEntryRequest entry : request.lorebookEntries()) {
                if (entry != null) {
                    lorebookService.create(card.id(), entry);
                }
            }
        }
        return card;
    }

    /** 校验上传文件：1–5 个、扩展名白名单、单文件与总大小限制；通过后读入内存。 */
    private List<UploadFile> validateFiles(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("请上传 1–5 份资料");
        }
        if (files.size() > MAX_FILES) {
            throw new IllegalArgumentException("一次最多上传 " + MAX_FILES + " 份资料");
        }
        Set<String> allowed = ingestProperties.allowedExtSet();
        long total = 0;
        List<UploadFile> uploads = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                throw new IllegalArgumentException("资料文件不能为空");
            }
            String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            String filename = uniqueName(sanitizeFilename(original, uploads.size() + 1), used);
            String extension = extensionOf(filename);
            if (!allowed.contains(extension)) {
                throw new IllegalArgumentException("不支持的文件类型：" + extension
                        + "；支持 " + String.join("/", allowed.stream().sorted().toList()));
            }
            if (file.getSize() > ingestProperties.maxFileSizeBytes()) {
                throw new IllegalArgumentException("单个文件不能超过 "
                        + ingestProperties.getMaxFileSizeMb() + "MB");
            }
            total += file.getSize();
            if (total > MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException("资料总大小不能超过 30MB");
            }
            try {
                uploads.add(new UploadFile(filename, file.getBytes()));
            } catch (IOException exception) {
                throw new IllegalStateException("读取上传文件失败：" + filename);
            }
        }
        return uploads;
    }

    /** 逐个文件解析并拼接文本；总长截断到 24,000 字，优先 contextText，缺失时回退 blocks。 */
    private String extractSourceText(Path dir, List<String> filenames, String draftId,
                                     ProcessingProfile profile) throws IOException {
        StringBuilder text = new StringBuilder();
        int index = 0;
        for (String filename : filenames) {
            Path file = dir.resolve(filename).normalize();
            if (!file.startsWith(dir) || !Files.exists(file)) {
                throw new IllegalArgumentException("资料文件已失效，请重新上传");
            }
            byte[] bytes = Files.readAllBytes(file);
            ProcessedDocument document = documentProcessingService.process(new DocumentProcessingRequest(
                    "creation-" + draftId + "-" + index, null, new DocumentSource(filename, bytes), profile, false));
            index++;
            if (document == null) {
                continue;
            }
            String part = StringUtils.hasText(document.getContextText())
                    ? document.getContextText() : blocksText(document);
            if (!StringUtils.hasText(part)) {
                continue;
            }
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append(part.trim());
            if (text.length() >= MAX_SOURCE_CHARS) {
                break;
            }
        }
        return truncate(text.toString().trim(), MAX_SOURCE_CHARS);
    }

    /** 拼接 blocks 文本（contextText 为空时兜底）。 */
    private String blocksText(ProcessedDocument document) {
        if (document.getBlocks() == null || document.getBlocks().isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (var block : document.getBlocks()) {
            if (block != null && StringUtils.hasText(block.getText())) {
                text.append(block.getText()).append('\n');
            }
        }
        return text.toString();
    }

    /** 抽取提示：只给资料与输出要求，截断后的资料已在 24,000 字内。 */
    private String userPrompt(String sourceText) {
        return "请从以下资料中抽取角色卡与世界书条目。\n\n【资料】\n"
                + sourceText + "\n\n【输出 schema】\n" + CREATION_SCHEMA;
    }

    /** 校验并归一化抽取结果：必填字段、tags、世界书条目上限/长度/优先级/位置。 */
    private RoleplayCreationPayload sanitize(RoleplayCreationPayload payload) {
        if (payload == null || payload.card() == null) {
            throw new IllegalArgumentException("模型未返回角色卡，请重试或换一份资料");
        }
        RoleplayCardRequest raw = payload.card();
        if (!StringUtils.hasText(raw.name()) || !StringUtils.hasText(raw.description())
                || !StringUtils.hasText(raw.firstMessage())) {
            throw new IllegalArgumentException("模型返回的角色卡缺少名称、人设或开场白，请重试或补充资料");
        }
        List<String> tags = raw.tags() == null ? List.of() : raw.tags().stream()
                .filter(StringUtils::hasText).map(String::trim).distinct().toList();
        RoleplayCardRequest card = new RoleplayCardRequest(
                raw.name().trim(), text(raw.tagline()), raw.description().trim(),
                text(raw.personality()), text(raw.scenario()), raw.firstMessage().trim(),
                text(raw.exampleDialogue()), text(raw.systemPrompt()), tags,
                raw.avatarUrl(), raw.extensions() == null ? Map.of() : raw.extensions());

        // 世界书条目：过滤空关键词/空内容，限制条数与字段长度；非法条目直接丢弃而非整单失败
        List<RoleplayCreationPayload.LorebookItem> items = new ArrayList<>();
        if (payload.lorebookEntries() != null) {
            for (RoleplayCreationPayload.LorebookItem item : payload.lorebookEntries()) {
                if (items.size() >= MAX_LORE_ENTRIES || item == null) {
                    break;
                }
                List<String> keys = sanitizeKeys(item.keys());
                String content = item.content() == null ? "" : item.content().trim();
                if (keys.isEmpty() || content.isEmpty()) {
                    continue;
                }
                content = truncate(content, MAX_CONTENT_CHARS);
                int priority = item.priority() == null ? 100 : Math.max(0, Math.min(1000, item.priority()));
                String position = RoleplayLorebookService.POSITION_BEFORE.equals(item.position())
                        ? RoleplayLorebookService.POSITION_BEFORE : RoleplayLorebookService.POSITION_AFTER;
                boolean enabled = item.enabled() == null || item.enabled();
                items.add(new RoleplayCreationPayload.LorebookItem(
                        keys, content, priority, position, enabled));
            }
        }
        return new RoleplayCreationPayload(card, items);
    }

    /** 关键词归一化：去空、去重、超长丢弃、最多 20 个。 */
    private List<String> sanitizeKeys(List<String> rawKeys) {
        if (rawKeys == null) {
            return List.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String raw : rawKeys) {
            if (keys.size() >= MAX_KEYS) {
                break;
            }
            String key = raw == null ? "" : raw.trim();
            if (!key.isEmpty() && key.length() <= MAX_KEY_CHARS) {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }

    /** 取草稿；不存在抛 400。 */
    private RoleplayCreationDraft requireDraft(String draftId) {
        if (!StringUtils.hasText(draftId)) {
            throw new IllegalArgumentException("草稿 ID 不能为空");
        }
        RoleplayCreationDraft draft = draftMapper.selectById(draftId);
        if (draft == null) {
            throw new IllegalArgumentException("创作草稿不存在");
        }
        return draft;
    }

    /** 草稿临时目录：root/roleplay-creation/{draftId}，并确保不越出 root。 */
    private Path draftDir(String draftId) {
        Path root = Paths.get(ingestProperties.getRoot()).toAbsolutePath().normalize();
        Path dir = root.resolve(CREATION_DIR).resolve(draftId).normalize();
        if (!dir.startsWith(root)) {
            throw new IllegalArgumentException("非法草稿路径");
        }
        return dir;
    }

    /** 递归清理草稿临时目录；失败只告警，不影响草稿状态。 */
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
                        // 单个文件清理失败不阻塞其它文件
                    }
                });
            }
        } catch (IOException exception) {
            log.warn("清理创作临时目录失败 dir={}: {}", dir, exception.getMessage());
        }
    }

    /** 去路径分隔符与控制字符；保留扩展名，超长截断；空名用序号兜底。 */
    private String sanitizeFilename(String original, int index) {
        String name = original == null ? "" : original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").trim();
        while (name.startsWith(".")) {
            name = name.substring(1);
        }
        if (name.isEmpty()) {
            name = "file-" + index + ".txt";
        }
        if (name.length() > 100) {
            String extension = extensionOf(name);
            String suffix = extension.isEmpty() ? "" : "." + extension;
            name = name.substring(0, Math.max(1, 100 - suffix.length())) + suffix;
        }
        return name;
    }

    /** 同目录重名追加 -2/-3；不改变扩展名。 */
    private String uniqueName(String filename, Set<String> used) {
        if (used.add(filename)) {
            return filename;
        }
        String extension = extensionOf(filename);
        String suffix = extension.isEmpty() ? "" : "." + extension;
        String base = suffix.isEmpty() ? filename : filename.substring(0, filename.length() - suffix.length());
        for (int i = 2; i < 1000; i++) {
            String candidate = base + "-" + i + suffix;
            if (used.add(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("文件名冲突过多");
    }

    /** 小写扩展名；无扩展名返回空串。 */
    private String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1
                ? "" : filename.substring(dot + 1).toLowerCase();
    }

    /** 行转 VO：解析 sourceFiles 与 draft_json；解析失败降级为空，不阻塞轮询。 */
    private RoleplayCreationDraftVO toVO(RoleplayCreationDraft draft) {
        RoleplayCreationPayload payload = null;
        if (StringUtils.hasText(draft.getDraftJson())) {
            try {
                payload = objectMapper.readValue(draft.getDraftJson(), RoleplayCreationPayload.class);
            } catch (Exception exception) {
                log.warn("解析创作草稿 JSON 失败 draftId={}: {}", draft.getId(), exception.getMessage());
            }
        }
        return new RoleplayCreationDraftVO(
                draft.getId(), draft.getStatus(), draft.getJobId(),
                readStringList(draft.getSourceFiles()), payload, draft.getErrorMessage(),
                draft.getCreatedAt(), draft.getFinishedAt(), draft.getUpdatedAt());
    }

    /** 解析字符串数组 JSON；失败返回空列表。 */
    private List<String> readStringList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** JSON 序列化。 */
    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("创作草稿 JSON 序列化失败", exception);
        }
    }

    /** 安全文本：null 转空串并 trim。 */
    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    /** 安全截断。 */
    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 32 位无连字符 UUID。 */
    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 校验通过并读入内存的上传文件。 */
    private record UploadFile(String filename, byte[] bytes) {
    }
}
