package com.mychat.apps.roleplay;

import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayEvaluationVO;
import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionDetailVO;
import com.mychat.apps.roleplay.entity.vo.RoleplaySessionVO;
import com.mychat.apps.roleplay.evaluation.RoleplayEvaluationService;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.safety.RoleplayGuardException;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.apps.roleplay.session.RoleplayTurnService;
import com.mychat.common.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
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

    /** 注入角色、会话、对话、评估与事件服务。 */
    public RoleplayController(RoleplayCharacterService characterService,
                              RoleplaySessionService sessionService,
                              RoleplayTurnService turnService,
                              RoleplayEvaluationService evaluationService,
                              RoleplayEventService eventService) {
        this.characterService = characterService;
        this.sessionService = sessionService;
        this.turnService = turnService;
        this.evaluationService = evaluationService;
        this.eventService = eventService;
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

    /** 为角色开新会话。 */
    @PostMapping("/characters/{id}/sessions")
    public Result<RoleplaySessionDetailVO> start(@PathVariable String id) {
        return Result.ok(sessionService.start(id));
    }

    /** 角色下的历史会话。 */
    @GetMapping("/characters/{id}/sessions")
    public Result<List<RoleplaySessionVO>> sessions(@PathVariable String id) {
        return Result.ok(sessionService.listByCharacter(id));
    }

    /** 会话详情（含最新评估）。 */
    @GetMapping("/sessions/{id}")
    public Result<RoleplaySessionDetailVO> session(@PathVariable String id) {
        RoleplaySessionDetailVO base = sessionService.detail(id);
        return Result.ok(new RoleplaySessionDetailVO(
                base.session(), base.card(), evaluationService.latest(id)));
    }

    /** 角色对话 NDJSON。 */
    @PostMapping("/sessions/{id}/chat")
    public Flux<String> chat(@PathVariable String id,
                             @RequestParam("prompt") String prompt,
                             HttpServletResponse response) {
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/x-ndjson;charset=UTF-8");
        return turnService.stream(id, prompt);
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
