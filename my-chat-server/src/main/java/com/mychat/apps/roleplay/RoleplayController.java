package com.mychat.apps.roleplay;

import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.creation.RoleplayCreationSaveRequest;
import com.mychat.apps.roleplay.creation.RoleplayCreationService;
import com.mychat.apps.roleplay.entity.dto.RoleplayArcRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionStartRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplaySessionTitleRequest;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayCharacterArcVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayCreationDraftVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayEvaluationVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayGrowthArchiveVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionArcVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionDetailVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionKnowledgeVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionVO;
import com.mychat.apps.roleplay.evaluation.RoleplayEvaluationService;
import com.mychat.apps.roleplay.evaluation.RoleplayGrowthArchiveService;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.knowledge.RoleplayKnowledgeBindingService;
import com.mychat.apps.roleplay.lorebook.RoleplayLorebookService;
import com.mychat.apps.roleplay.safety.RoleplayGuardException;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayTurnService;
import com.mychat.common.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** 角色扮演 API：角色卡、模板、会话、NDJSON 对话、结束评估与复盘。 */
@RestController
@RequestMapping("/ai/apps/roleplay")
public class RoleplayController {

    private final RoleplayCharacterService characterService;
    private final RoleplaySessionService sessionService;
    private final RoleplayTurnService turnService;
    private final RoleplayEvaluationService evaluationService;
    private final RoleplayEventService eventService;
    private final RoleplayKnowledgeBindingService knowledgeBindingService;
    private final RoleplayLorebookService lorebookService;
    private final RoleplayCreationService creationService;
    private final RoleplayGrowthArchiveService growthArchiveService;

    /** 注入角色、会话、对话、评估、事件、知识库绑定、世界书与创作服务。 */
    public RoleplayController(RoleplayCharacterService characterService,
                              RoleplaySessionService sessionService,
                              RoleplayTurnService turnService,
                              RoleplayEvaluationService evaluationService,
                              RoleplayEventService eventService,
                              RoleplayKnowledgeBindingService knowledgeBindingService,
                              RoleplayLorebookService lorebookService,
                              RoleplayCreationService creationService,
                              RoleplayGrowthArchiveService growthArchiveService) {
        this.characterService = characterService;
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.evaluationService = evaluationService;
        this.eventService = eventService;
        this.knowledgeBindingService = knowledgeBindingService;
        this.lorebookService = lorebookService;
        this.creationService = creationService;
        this.growthArchiveService = growthArchiveService;
    }

    /** 角色库。 */
    @GetMapping("/characters")
    public Result<List<RoleplayCardVO>> characters(@RequestParam(required = false) String keyword) {
        return Result.ok(characterService.list(keyword));
    }

    /** 角色详情。 */
    @GetMapping("/characters/{id}")
    public Result<RoleplayCardVO> character(@PathVariable String id) {
        return Result.ok(characterService.detail(id));
    }

    /** 新建角色。 */
    @PostMapping("/characters")
    public Result<RoleplayCardVO> create(@RequestBody RoleplayCardRequest request) {
        return Result.ok(characterService.create(request));
    }

    /** 编辑角色。 */
    @PutMapping("/characters/{id}")
    public Result<RoleplayCardVO> update(@PathVariable String id,
                                         @RequestBody RoleplayCardRequest request) {
        return Result.ok(characterService.update(id, request));
    }

    /** 归档角色。 */
    @DeleteMapping("/characters/{id}")
    public Result<Void> archive(@PathVariable String id) {
        characterService.archive(id);
        return Result.ok();
    }

    /** 内置模板。 */
    @GetMapping("/templates")
    public Result<List<RoleplayCardVO>> templates() {
        return Result.ok(characterService.templates());
    }

    /** 复制模板为我的角色。 */
    @PostMapping("/templates/{key}/copy")
    public Result<RoleplayCardVO> copyTemplate(@PathVariable String key) {
        return Result.ok(characterService.copyTemplate(key));
    }

    /** 角色当前篇章；ALL 表示通用。 */
    @GetMapping("/characters/{id}/arc")
    public Result<RoleplayCharacterArcVO> characterArc(@PathVariable String id) {
        return Result.ok(new RoleplayCharacterArcVO(characterService.currentArc(id)));
    }

    /** 设置角色当前篇章（只影响之后新建的会话）；内置模板只读。 */
    @PutMapping("/characters/{id}/arc")
    public Result<RoleplayCharacterArcVO> updateCharacterArc(
            @PathVariable String id, @RequestBody RoleplayArcRequest request) {
        String arc = characterService.updateCurrentArc(id, request == null ? null : request.arc());
        return Result.ok(new RoleplayCharacterArcVO(arc));
    }

    /** 角色复盘成长档案：按模式分组，各自最近 2 条未清除建议。 */
    @GetMapping("/characters/{id}/growth-archive")
    public Result<RoleplayGrowthArchiveVO> growthArchive(@PathVariable String id) {
        characterService.require(id);
        return Result.ok(growthArchiveService.list(id));
    }

    /** 清除角色复盘成长档案；传 conversationMode 只清该模式，不传清除全部。 */
    @DeleteMapping("/characters/{id}/growth-archive")
    public Result<Integer> clearGrowthArchive(
            @PathVariable String id,
            @RequestParam(required = false) String conversationMode) {
        characterService.require(id);
        return Result.ok(growthArchiveService.clear(id, conversationMode));
    }

    /** 为角色开新会话。 */
    @PostMapping("/characters/{id}/sessions")
    public Result<RoleplaySessionDetailVO> start(
            @PathVariable String id,
            @RequestBody(required = false) RoleplaySessionStartRequest request) {
        return Result.ok(sessionService.start(id, request));
    }

    /** 角色下的历史会话。 */
    @GetMapping("/characters/{id}/sessions")
    public Result<List<RoleplaySessionVO>> sessions(@PathVariable String id) {
        return Result.ok(sessionService.listByCharacter(id));
    }

    /** 会话篇章：storyArc 为生效篇章，characterArc 为角色当前篇章（仅提示）。 */
    @GetMapping("/sessions/{id}/arc")
    public Result<RoleplaySessionArcVO> sessionArc(@PathVariable String id) {
        var session = sessionService.require(id);
        return Result.ok(new RoleplaySessionArcVO(
                sessionService.storyArc(id), characterService.currentArc(session.getCharacterId())));
    }

    /** 覆盖会话篇章（仅 ACTIVE；只影响后续轮次，不回溯历史）；已结束返回 409。 */
    @PutMapping("/sessions/{id}/arc")
    public Result<RoleplaySessionArcVO> updateSessionArc(
            @PathVariable String id, @RequestBody RoleplayArcRequest request) {
        String arc = sessionService.updateStoryArc(id, request == null ? null : request.arc());
        var session = sessionService.require(id);
        return Result.ok(new RoleplaySessionArcVO(
                arc, characterService.currentArc(session.getCharacterId())));
    }

    /** 角色绑定的知识库（含禁用行）。 */
    @GetMapping("/characters/{id}/knowledge-bases")
    public Result<List<RoleplayKnowledgeBindingVO>> characterKnowledge(@PathVariable String id) {
        return Result.ok(knowledgeBindingService.listCharacter(id));
    }

    /** 替换角色绑定的知识库；items 为空表示清空。 */
    @PutMapping("/characters/{id}/knowledge-bases")
    public Result<List<RoleplayKnowledgeBindingVO>> replaceCharacterKnowledge(
            @PathVariable String id,
            @RequestBody(required = false) RoleplayKnowledgeBindingRequest request) {
        return Result.ok(knowledgeBindingService.replaceCharacter(id, request));
    }

    /** 会话维度知识库：角色绑定、会话覆盖与最终生效列表。 */
    @GetMapping("/sessions/{id}/knowledge-bases")
    public Result<RoleplaySessionKnowledgeVO> sessionKnowledge(@PathVariable String id) {
        return Result.ok(knowledgeBindingService.sessionKnowledge(id));
    }

    /** 替换会话级覆盖绑定；items 为空表示清空并回退角色绑定。 */
    @PutMapping("/sessions/{id}/knowledge-bases")
    public Result<RoleplaySessionKnowledgeVO> replaceSessionKnowledge(
            @PathVariable String id,
            @RequestBody(required = false) RoleplayKnowledgeBindingRequest request) {
        knowledgeBindingService.replaceSession(id, request);
        return Result.ok(knowledgeBindingService.sessionKnowledge(id));
    }

    /** 角色世界书条目列表（含禁用行，按优先级降序）。 */
    @GetMapping("/characters/{id}/lorebook")
    public Result<List<RoleplayLorebookEntryVO>> lorebook(@PathVariable String id) {
        return Result.ok(lorebookService.list(id));
    }

    /** 新增世界书条目。 */
    @PostMapping("/characters/{id}/lorebook")
    public Result<RoleplayLorebookEntryVO> createLorebook(
            @PathVariable String id,
            @RequestBody RoleplayLorebookEntryRequest request) {
        return Result.ok(lorebookService.create(id, request));
    }

    /** 编辑世界书条目。 */
    @PutMapping("/lorebook/{entryId}")
    public Result<RoleplayLorebookEntryVO> updateLorebook(
            @PathVariable String entryId,
            @RequestBody RoleplayLorebookEntryRequest request) {
        return Result.ok(lorebookService.update(entryId, request));
    }

    /** 删除世界书条目。 */
    @DeleteMapping("/lorebook/{entryId}")
    public Result<Void> deleteLorebook(@PathVariable String entryId) {
        lorebookService.delete(entryId);
        return Result.ok();
    }

    /** 上传 1–5 份资料，异步抽取角色卡与世界书草稿。 */
    @PostMapping(value = "/creation/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<RoleplayCreationDraftVO> extractCreation(
            @RequestParam("files") List<MultipartFile> files) {
        return Result.ok(creationService.submit(files));
    }

    /** 查询创作草稿（前端每 2 秒轮询）。 */
    @GetMapping("/creation/{draftId}")
    public Result<RoleplayCreationDraftVO> creationDraft(@PathVariable String draftId) {
        return Result.ok(creationService.get(draftId));
    }

    /** 保存草稿为角色，并落库世界书条目。 */
    @PostMapping("/creation/{draftId}/save")
    public Result<RoleplayCardVO> saveCreation(
            @PathVariable String draftId,
            @RequestBody RoleplayCreationSaveRequest request) {
        return Result.ok(creationService.save(draftId, request));
    }

    /** 会话详情（含最新评估）。 */
    @GetMapping("/sessions/{id}")
    public Result<RoleplaySessionDetailVO> session(@PathVariable String id) {
        RoleplaySessionDetailVO base = sessionService.detail(id);
        return Result.ok(new RoleplaySessionDetailVO(
                base.session(), base.card(), evaluationService.latest(id)));
    }

    /** 修改会话标题（仅改展示标题，不影响会话数据/评估）。 */
    @PutMapping("/sessions/{id}/title")
    public Result<RoleplaySessionVO> updateSessionTitle(
            @PathVariable String id,
            @RequestBody(required = false) RoleplaySessionTitleRequest request) {
        return Result.ok(sessionService.updateTitle(id, request == null ? null : request.title()));
    }

    /** 角色对话 NDJSON。 */
    @PostMapping("/sessions/{id}/chat")
    public Flux<String> chat(@PathVariable String id,
                             @RequestParam("prompt") String prompt,
                             @RequestParam(value = "supplement", required = false) String supplement,
                             @RequestParam(value = "supplementFirst", defaultValue = "true")
                             boolean supplementFirst,
                             HttpServletResponse response) {
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/x-ndjson;charset=UTF-8");
        return turnService.stream(id, prompt, supplement, supplementFirst);
    }

    /** 会话消息。 */
    @GetMapping("/sessions/{id}/messages")
    public Result<List<RoleplayMessageVO>> messages(@PathVariable String id) {
        return Result.ok(sessionService.messages(id));
    }

    /** 结束会话并提交评估。 */
    @PostMapping("/sessions/{id}/end")
    public Result<RoleplayEvaluationVO> end(@PathVariable String id) {
        sessionService.end(id);
        RoleplayEvaluationVO evaluation = evaluationService.latest(id);
        if (evaluation == null || "FAILED".equals(evaluation.status())) {
            evaluation = evaluationService.submit(id);
        }
        return Result.ok(evaluation);
    }

    /** 最新评估；无记录返回 null。 */
    @GetMapping("/sessions/{id}/evaluation")
    public Result<RoleplayEvaluationVO> evaluation(@PathVariable String id) {
        return Result.ok(evaluationService.latest(id));
    }

    /** 重新评估。 */
    @PostMapping("/sessions/{id}/evaluation/rerun")
    public Result<RoleplayEvaluationVO> rerun(@PathVariable String id) {
        return Result.ok(evaluationService.submit(id));
    }

    /** 事件账本摘要（调试/复盘）。 */
    @GetMapping("/sessions/{id}/events")
    public Result<List<Map<String, Object>>> events(@PathVariable String id) {
        return Result.ok(eventService.summary(id));
    }

    /** guardrail 命中转 422。 */
    @ExceptionHandler(RoleplayGuardException.class)
    public ResponseEntity<Result<Void>> guard(RoleplayGuardException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(Result.fail(422, exception.getMessage()));
    }

    /** 参数错误转 400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<Void>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Result.fail(400, exception.getMessage()));
    }

    /** 状态错误转 409。 */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<Void>> conflict(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.fail(409, exception.getMessage()));
    }
}
