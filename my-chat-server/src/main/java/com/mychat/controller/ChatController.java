package com.mychat.controller;

import com.mychat.common.result.Result;
import com.mychat.config.WorkspaceContext;
import com.mychat.service.agent.ChatOrchestrateStreamService;
import com.mychat.service.agent.ChatUploadEnrichment;
import com.mychat.service.agent.context.ChatContextUsage;
import com.mychat.service.agent.context.ChatContextUsageService;
import com.mychat.service.chat.ChatCompactionService;
import com.mychat.service.chat.ChatSessionsService;
import com.mychat.utils.WorkspaceUtil;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 主聊天 HTTP 入口：校验 ndjson、绑工作区、解析 kbId、处理附件后交给管道。
 * <p>
 * 怎么读：本类 → {@link ChatUploadEnrichment}（附件）→ {@link ChatOrchestrateStreamService}（门面）
 * → {@link com.mychat.service.agent.pipeline.ChatTurnPipeline}（Stage 管道）
 * → {@link com.mychat.agent.runtime.AgentRuntime}（Profile 驱动的通用循环）。
 * 附件仅 txt/md/pdf，图片双拒。
 */
@Slf4j
@RestController
@RequestMapping("/ai/normalChat")
public class ChatController {

    private final ChatOrchestrateStreamService chatOrchestrateStreamService;
    private final ChatUploadEnrichment chatUploadEnrichment;
    private final ChatSessionsService chatSessionsService;
    private final WorkspaceUtil workspaceUtil;
    private final ChatContextUsageService contextUsageService;
    private final ChatCompactionService compactionService;

    public ChatController(
            ChatOrchestrateStreamService chatOrchestrateStreamService,
            ChatUploadEnrichment chatUploadEnrichment,
            ChatSessionsService chatSessionsService,
            WorkspaceUtil workspaceUtil,
            ChatContextUsageService contextUsageService,
            ChatCompactionService compactionService) {
        this.chatOrchestrateStreamService = chatOrchestrateStreamService;
        this.chatUploadEnrichment = chatUploadEnrichment;
        this.chatSessionsService = chatSessionsService;
        this.workspaceUtil = workspaceUtil;
        this.contextUsageService = contextUsageService;
        this.compactionService = compactionService;
    }

    /**
     * 主聊天 NDJSON 流式入口。
     *
     * @param prompt       用户本轮原问
     * @param chatId       会话 ID（Memory / 工作区 / 回合落库）
     * @param files        可选附件，仅 txt/md/pdf；正文只进本轮 Agent
     * @param format       必须为 {@code ndjson}
     * @param kbId         可选知识库；缺省用会话绑定
     * @param qualityLoop  写盘后是否跑质量环；缺省 true，显式 false 关闭
     * @param criteria     质量环评价标准；缺省用服务端默认文案
     */
    @RequestMapping(value = "/chat")
    public Flux<String> chat(
            @RequestParam("prompt") String prompt,
            @RequestParam("chatId") String chatId,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "format", required = false) String format,
            @RequestParam(value = "kbId", required = false) String kbId,
            @RequestParam(value = "qualityLoop", required = false) Boolean qualityLoop,
            @RequestParam(value = "criteria", required = false) String criteria,
            HttpServletResponse response) {

        if (!"ndjson".equalsIgnoreCase(format)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "主聊天仅支持 format=ndjson（Orchestrator）；单次 Routing 请用 POST /ai/agent/route");
        }
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/x-ndjson;charset=UTF-8");

        bindWorkspace(chatId);
        String effectiveKbId = resolveKbId(chatId, kbId);
        // 默认开启质量环；仅显式 qualityLoop=false 关闭
        boolean ql = !Boolean.FALSE.equals(qualityLoop);

        // 图片暂不支持：前后端双拒，避免静默丢图
        if (chatUploadEnrichment.containsImageFile(files)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "暂不支持图片上传，请使用 txt/md/pdf 文本附件");
        }
        // 注入文件全文内容。同时让刷新后的文件上传历史只显示文件名列表而非全文
        String agentInput = chatUploadEnrichment.enrichPromptWithUploadedDocuments(prompt, files);
        // 存档正文，供后续追问继续引用（第二轮起不再“找不到文章”）
        chatUploadEnrichment.persistAttachments(chatId, files);
        // 将上传文件内容录入数据库（仅文件名列表加原问题）
        String memoryUserText = chatUploadEnrichment.buildMemoryUserText(prompt, files);

        return chatOrchestrateStreamService
                .streamOrchestrate(agentInput, memoryUserText, prompt, chatId, effectiveKbId, ql,
                        org.springframework.util.StringUtils.hasText(criteria)
                                ? criteria
                                : (ql ? com.mychat.agent.quality.MainChatQualityPolicy.DEFAULT_RUBRIC
                                : null))
                .doFinally(signalType -> WorkspaceContext.clear());
    }

    /** 读取会话最近一轮上下文用量快照；无记录返回 null。 */
    @GetMapping("/usage")
    public Result<ChatContextUsage> usage(@RequestParam("chatId") String chatId) {
        return Result.ok(contextUsageService.latest(chatId));
    }

    /** 手动压缩会话上下文（默认保留最近 20 个事件）。 */
    @PostMapping("/{chatId}/compress")
    public Result<ChatCompactionService.CompactionResponse> compress(
            @PathVariable String chatId,
            @RequestBody(required = false) CompressRequest request) {
        int keep = request == null || request.keepRecentEvents() == null
                ? 20 : Math.max(2, request.keepRecentEvents());
        try {
            return Result.ok(compactionService.compress(chatId, keep));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    /** 撤销最近一次压缩（compactionId 可省略）。 */
    @PostMapping("/{chatId}/compress/undo")
    public Result<Boolean> undo(@PathVariable String chatId,
                                @RequestBody(required = false) UndoRequest request) {
        String compactionId = request == null ? null : request.compactionId();
        return Result.ok(compactionService.undo(chatId, compactionId));
    }

    /** 压缩请求。 */
    public record CompressRequest(Integer keepRecentEvents) {
    }

    /** 撤销请求。 */
    public record UndoRequest(String compactionId) {
    }

    private String resolveKbId(String chatId, String requestKbId) {        if (StringUtils.hasText(requestKbId)) {
            return requestKbId.trim();
        }
        String sessionKb = chatSessionsService.getKbId(chatId);
        return StringUtils.hasText(sessionKb) ? sessionKb.trim() : null;
    }

    private void bindWorkspace(String chatId) {
        String workDir = chatSessionsService.getWorkDir(chatId);
        if (workDir != null) {
            WorkspaceContext.set(workDir);
            log.info("会话 {} 工作目录已设置为: {}", chatId, workDir);
        } else {
            String defaultRoot = workspaceUtil.getWorkspaceRoot().toString();
            WorkspaceContext.set(defaultRoot);
            log.info("会话 {} 使用默认工作目录: {}", chatId, defaultRoot);
        }
    }
}
