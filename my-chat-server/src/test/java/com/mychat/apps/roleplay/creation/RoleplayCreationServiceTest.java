package com.mychat.apps.roleplay.creation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayCreationDraft;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayCreationDraftVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.mapper.RoleplayCreationDraftMapper;
import com.mychat.config.IngestProperties;
import com.mychat.document.DocumentProcessingService;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 创作工作台：上传校验、异步抽取、截断、失败清理、保存角色+世界书。 */
class RoleplayCreationServiceTest {

    @TempDir
    Path tempDir;

    private RoleplayCreationDraftMapper draftMapper;
    private IngestProperties ingestProperties;
    private DocumentProcessingService documentProcessingService;
    private StructuredOutputRepairService repairService;
    private ChatClient chatClient;
    private RoleplayCharacterService characterService;
    private RoleplayLorebookService lorebookService;
    private AsyncJobService asyncJobService;
    private ObjectMapper objectMapper;
    private RoleplayCreationService service;

    @BeforeEach
    void setUp() {
        draftMapper = mock(RoleplayCreationDraftMapper.class);
        ingestProperties = new IngestProperties();
        ingestProperties.setRoot(tempDir.toString());
        ingestProperties.setMaxFileSizeMb(1);
        documentProcessingService = mock(DocumentProcessingService.class);
        repairService = mock(StructuredOutputRepairService.class);
        chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        characterService = mock(RoleplayCharacterService.class);
        lorebookService = mock(RoleplayLorebookService.class);
        asyncJobService = mock(AsyncJobService.class);
        objectMapper = new ObjectMapper();
        service = new RoleplayCreationService(
                draftMapper, ingestProperties, documentProcessingService, repairService,
                chatClient, characterService, lorebookService, asyncJobService, objectMapper, false);
    }

    /** 提交：文件落独立草稿目录、草稿 PENDING、提交异步任务。 */
    @Test
    void shouldSubmitAndStoreFiles() {
        MockMultipartFile file = new MockMultipartFile(
                "files", "设定.md", "text/markdown", "林小满的角色资料".getBytes(StandardCharsets.UTF_8));
        when(draftMapper.insert(any(RoleplayCreationDraft.class))).thenAnswer(invocation -> {
            RoleplayCreationDraft row = invocation.getArgument(0);
            when(draftMapper.selectById(row.getId())).thenReturn(row);
            return 1;
        });
        when(asyncJobService.submit(anyString(), anyString(), anyString(), anyString())).thenReturn(null);

        RoleplayCreationDraftVO draft = service.submit(List.of(file));

        assertThat(draft.status()).isEqualTo("PENDING");
        assertThat(draft.sourceFiles()).containsExactly("设定.md");
        Path stored = tempDir.resolve("roleplay-creation").resolve(draft.id()).resolve("设定.md");
        assertThat(stored).exists();
        verify(asyncJobService).submit(eq(RoleplayCreationService.JOB_TYPE), anyString(),
                eq(draft.id()), anyString());
    }

    /** 非法文件/数量/大小/总大小拒绝，且不落草稿。 */
    @Test
    void shouldRejectInvalidUploads() {
        assertThatThrownBy(() -> service.submit(List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1–5");
        assertThatThrownBy(() -> service.submit(List.of(
                file("a.md", 10), file("b.md", 10), file("c.md", 10),
                file("d.md", 10), file("e.md", 10), file("f.md", 10))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("最多上传 5");
        assertThatThrownBy(() -> service.submit(List.of(file("a.exe", 10))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("不支持的文件类型");
        assertThatThrownBy(() -> service.submit(List.of(file("a.md", 1024 * 1024 + 1))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("单个文件不能超过 1MB");

        // 总大小 30MB：调大单文件上限，4×8MB 触发总大小上限
        ingestProperties.setMaxFileSizeMb(10);
        assertThatThrownBy(() -> service.submit(List.of(
                file("a.md", 8 * 1024 * 1024), file("b.md", 8 * 1024 * 1024),
                file("c.md", 8 * 1024 * 1024), file("d.md", 8 * 1024 * 1024))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("总大小不能超过 30MB");
        verify(draftMapper, never()).insert(any(RoleplayCreationDraft.class));
    }

    /** 抽取成功：模型输出归一化、draft_json 落库、临时目录清理。 */
    @Test
    void shouldExtractDraftAndCleanup() throws Exception {
        RoleplayCreationDraft draft = draft("d1", "PENDING", "[\"资料.md\"]");
        Path dir = tempDir.resolve("roleplay-creation").resolve("d1");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("资料.md"), "林小满的角色资料");
        when(draftMapper.selectById("d1")).thenReturn(draft);
        when(documentProcessingService.resolveProfile(anyString(), anyString(), eq(800), eq(0),
                eq(false), eq("off"), any())).thenReturn(ProcessingProfile.chatProfile());
        when(documentProcessingService.process(any(DocumentProcessingRequest.class)))
                .thenReturn(processed("林小满，高二学生，月刃是沈照的旧剑。"));
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayCreationPayload.class), anyString()))
                .thenReturn(payload());
        when(draftMapper.updateById(any(RoleplayCreationDraft.class))).thenReturn(1);

        service.run("d1");

        assertThat(draft.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(draft.getDraftJson())
                .contains("\"name\":\"林小满\"")
                .contains("\"keys\":[\"月刃\"]")
                .doesNotContain("无效条目");
        assertThat(draft.getFinishedAt()).isNotNull();
        assertThat(Files.exists(dir)).isFalse();
    }

    /** 资料总长截断到 24,000 字后才进模型提示。 */
    @Test
    void shouldTruncateSourceTextTo24000() throws Exception {
        RoleplayCreationDraft draft = draft("d2", "PENDING", "[\"长资料.md\"]");
        Path dir = tempDir.resolve("roleplay-creation").resolve("d2");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("长资料.md"), "x");
        when(draftMapper.selectById("d2")).thenReturn(draft);
        when(documentProcessingService.resolveProfile(anyString(), anyString(), eq(800), eq(0),
                eq(false), eq("off"), any())).thenReturn(ProcessingProfile.chatProfile());
        when(documentProcessingService.process(any(DocumentProcessingRequest.class)))
                .thenReturn(processed("x".repeat(30_000)));
        ArgumentCaptor<String> userCaptor = ArgumentCaptor.forClass(String.class);
        when(chatClient.prompt().system(anyString()).user(userCaptor.capture()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayCreationPayload.class), anyString()))
                .thenReturn(payload());

        service.run("d2");

        assertThat(draft.getStatus()).isEqualTo("SUCCEEDED");
        String prompt = userCaptor.getValue();
        assertThat(prompt).contains("x".repeat(24_000));
        assertThat(prompt).doesNotContain("x".repeat(24_001));
    }

    /** 模型失败：草稿 FAILED + 错误信息 + 临时目录清理，不抛异常。 */
    @Test
    void shouldFailDraftAndCleanupOnModelError() throws Exception {
        RoleplayCreationDraft draft = draft("d3", "PENDING", "[\"资料.md\"]");
        Path dir = tempDir.resolve("roleplay-creation").resolve("d3");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("资料.md"), "资料");
        when(draftMapper.selectById("d3")).thenReturn(draft);
        when(documentProcessingService.resolveProfile(anyString(), anyString(), eq(800), eq(0),
                eq(false), eq("off"), any())).thenReturn(ProcessingProfile.chatProfile());
        when(documentProcessingService.process(any(DocumentProcessingRequest.class)))
                .thenReturn(processed("可用文本"));
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenThrow(new RuntimeException("model down"));
        when(draftMapper.updateById(any(RoleplayCreationDraft.class))).thenReturn(1);

        service.run("d3");

        assertThat(draft.getStatus()).isEqualTo("FAILED");
        assertThat(draft.getErrorMessage()).contains("model down");
        assertThat(draft.getFinishedAt()).isNotNull();
        assertThat(Files.exists(dir)).isFalse();
    }

    /** 缺少必填字段的模型输出落 FAILED，不生成草稿。 */
    @Test
    void shouldFailWhenCardMissingRequiredFields() throws Exception {
        RoleplayCreationDraft draft = draft("d4", "PENDING", "[\"资料.md\"]");
        Path dir = tempDir.resolve("roleplay-creation").resolve("d4");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("资料.md"), "资料");
        when(draftMapper.selectById("d4")).thenReturn(draft);
        when(documentProcessingService.resolveProfile(anyString(), anyString(), eq(800), eq(0),
                eq(false), eq("off"), any())).thenReturn(ProcessingProfile.chatProfile());
        when(documentProcessingService.process(any(DocumentProcessingRequest.class)))
                .thenReturn(processed("可用文本"));
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{}");
        when(repairService.parseOrRepair(anyString(), eq(RoleplayCreationPayload.class), anyString()))
                .thenReturn(new RoleplayCreationPayload(
                        new RoleplayCardRequest("", "", "人设", "", "", "开场白", "", "", List.of(), null, Map.of()),
                        List.of()));

        service.run("d4");

        assertThat(draft.getStatus()).isEqualTo("FAILED");
        assertThat(draft.getErrorMessage()).contains("缺少名称");
    }

    /** 保存草稿：创建角色 + 逐条创建世界书；草稿未成功拒绝。 */
    @Test
    void shouldSaveDraftAsCharacterAndLorebook() {
        when(draftMapper.selectById("d5")).thenReturn(draft("d5", "SUCCEEDED", "[\"资料.md\"]"));
        when(characterService.create(any(RoleplayCardRequest.class))).thenReturn(cardVO("c1"));
        when(lorebookService.create(eq("c1"), any(RoleplayLorebookEntryRequest.class)))
                .thenReturn(lorebookVO("l1"));
        RoleplayCreationSaveRequest request = new RoleplayCreationSaveRequest(
                new RoleplayCardRequest("林小满", "同桌", "高二学生", "", "", "你来了。", "", "", List.of("校园"), null, Map.of()),
                List.of(new RoleplayLorebookEntryRequest(List.of("月刃"), "月刃是沈照的旧剑。", 100, "AFTER_ROLE", true),
                        new RoleplayLorebookEntryRequest(List.of("黑潮"), "旧港区活动。", 80, "BEFORE_ROLE", true)));

        RoleplayCardVO result = service.save("d5", request);

        assertThat(result.id()).isEqualTo("c1");
        verify(characterService).create(any(RoleplayCardRequest.class));
        verify(lorebookService, times(2)).create(eq("c1"), any(RoleplayLorebookEntryRequest.class));

        when(draftMapper.selectById("d6")).thenReturn(draft("d6", "PENDING", "[\"资料.md\"]"));
        assertThatThrownBy(() -> service.save("d6", request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("尚未抽取成功");
    }

    /** 抽取载荷：合法卡 + 一条有效条目 + 一条无效条目（应被过滤）。 */
    private RoleplayCreationPayload payload() {
        return new RoleplayCreationPayload(
                new RoleplayCardRequest("林小满", "同桌", "高二学生。", "安静", "教室", "你来了。",
                        "林小满：你来了。", "保持角色。", List.of("校园"), null, Map.of()),
                List.of(new RoleplayCreationPayload.LorebookItem(
                                List.of("月刃"), "月刃是沈照的旧剑。", 100, "AFTER_ROLE", true),
                        new RoleplayCreationPayload.LorebookItem(
                                List.of(" "), "无效条目", 100, "AFTER_ROLE", true)));
    }

    /** 草稿行。 */
    private RoleplayCreationDraft draft(String id, String status, String sourceFiles) {
        RoleplayCreationDraft draft = new RoleplayCreationDraft();
        draft.setId(id);
        draft.setStatus(status);
        draft.setSourceFiles(sourceFiles);
        return draft;
    }

    /** 解析结果。 */
    private ProcessedDocument processed(String text) {
        ProcessedDocument document = new ProcessedDocument();
        document.setContextText(text);
        return document;
    }

    /** 模拟上传文件。 */
    private MockMultipartFile file(String name, int size) {
        return new MockMultipartFile("files", name, "application/octet-stream", new byte[size]);
    }

    /** 角色卡 VO。 */
    private RoleplayCardVO cardVO(String id) {
        return new RoleplayCardVO(id, "林小满", "同桌", "简介", "高二学生", "", "教室", "你来了。",
                "", "", List.of("校园"), null, "USER", null, "ACTIVE", 1, null, null);
    }

    /** 世界书 VO。 */
    private RoleplayLorebookEntryVO lorebookVO(String id) {
        return new RoleplayLorebookEntryVO(id, "c1", List.of("月刃"), "月刃是沈照的旧剑。",
                100, "AFTER_ROLE", true, null, null);
    }
}
