package com.mychat.controller;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.runtime.AgentRuntime;
import com.mychat.agent.runtime.ScenarioProfileRegistry;
import com.mychat.agent.trace.PublicProgressQueryService;
import com.mychat.common.result.Result;
import com.mychat.entity.dto.AgentApprovalDecisionRequest;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import com.mychat.vo.AgentApprovalVO;
import com.mychat.vo.AgentRunDetailVO;
import com.mychat.vo.AgentRunSummaryVO;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Agent Run 只读查询与审批/取消/恢复入口。
 *
 * <p>仅面向本机/内网运维：项目当前没有鉴权体系，请勿把该路由暴露到公网。
 */
@RestController
@RequestMapping("/ai/agent")
public class AgentRuntimeController {

    private final AgentRunRepository repository;
    private final PublicProgressQueryService progressQuery;
    private final AgentRuntime runtime;
    private final ScenarioProfileRegistry profiles;

    /** 注入查询仓库、公开时间线、Runtime 与场景目录。 */
    public AgentRuntimeController(AgentRunRepository repository,
                                  PublicProgressQueryService progressQuery,
                                  AgentRuntime runtime,
                                  ScenarioProfileRegistry profiles) {
        this.repository = repository;
        this.progressQuery = progressQuery;
        this.runtime = runtime;
        this.profiles = profiles;
    }

    /** 场景目录：只返回 id、预算、策略 id 与 smoke 标识，不返回约束/规则正文。 */
    @GetMapping("/scenarios")
    public Result<List<ScenarioView>> scenarios() {
        Map<AgentScenarioId, String> smokeCases = new EnumMap<>(AgentScenarioId.class);
        for (AgentScenarioDeclaration declaration : profiles.declarations()) {
            smokeCases.put(declaration.profile().scenarioId(), declaration.smokeCaseId());
        }
        List<ScenarioView> views = new ArrayList<>();
        for (AgentScenarioId scenarioId : AgentScenarioId.values()) {
            AgentScenarioProfile profile = profiles.require(scenarioId);
            views.add(ScenarioView.from(profile, smokeCases.getOrDefault(scenarioId, "")));
        }
        return Result.ok(views);
    }

    /** 条件查询 Run 列表。 */
    @GetMapping("/runs")
    public List<AgentRunSummaryVO> runs(
            @RequestParam(required = false) String scenario,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String businessRef,
            @RequestParam(defaultValue = "20") int limit) {
        return repository.search(scenario, status, businessRef, null, null, limit).stream()
                .map(AgentRunSummaryVO::from)
                .toList();
    }

    /** 查询 Run 详情：摘要 + 公开时间线 + 审批。 */
    @GetMapping("/runs/{runId}")
    public AgentRunDetailVO detail(@PathVariable String runId) {
        AgentRun run = repository.require(runId);
        return new AgentRunDetailVO(
                AgentRunSummaryVO.from(run),
                progressQuery.list(runId),
                repository.listApprovals(runId).stream().map(AgentApprovalVO::from).toList());
    }

    /** 查询 Run 的审批列表。 */
    @GetMapping("/runs/{runId}/approvals")
    public List<AgentApprovalVO> approvals(@PathVariable String runId) {
        return repository.listApprovals(runId).stream().map(AgentApprovalVO::from).toList();
    }

    /** 人工批准或拒绝待处理动作。 */
    @PostMapping("/approvals/{approvalId}/decide")
    public AgentApprovalVO decide(@PathVariable String approvalId,
                                  @RequestBody AgentApprovalDecisionRequest request) {
        if (request == null || !StringUtils.hasText(request.decidedBy())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "decidedBy 不能为空");
        }
        AgentApproval approval = repository.decideApproval(
                approvalId, request.approved(), request.decidedBy(), request.note());
        return AgentApprovalVO.from(approval);
    }

    /** 请求取消 Run。 */
    @PostMapping("/runs/{runId}/cancel")
    public void cancel(@PathVariable String runId) {
        runtime.cancel(runId);
    }

    /** 从安全检查点恢复 Run。 */
    @PostMapping("/runs/{runId}/resume")
    public AgentRunResult resume(@PathVariable String runId) {
        return runtime.resume(runId);
    }

    /** 场景目录条目；只暴露可公开的声明元数据。 */
    public record ScenarioView(
            String id,
            String version,
            Set<String> allowedActions,
            Set<String> allowedTools,
            int maxSteps,
            int maxToolCalls,
            String answerPolicy,
            String qualityPolicy,
            String workflowStrategy,
            boolean hasSystemConstraint,
            boolean hasPlannerGuidance,
            String smokeCaseId) {

        /** 从 Profile 投影，布尔位表示是否声明了正文。 */
        static ScenarioView from(AgentScenarioProfile profile, String smokeCaseId) {
            return new ScenarioView(
                    profile.scenarioId().name(),
                    profile.version(),
                    profile.allowedActions(),
                    profile.allowedTools(),
                    profile.maxSteps(),
                    profile.maxToolCalls(),
                    profile.answerPolicy(),
                    profile.qualityPolicy(),
                    profile.workflowStrategy(),
                    !profile.systemConstraint().isBlank(),
                    !profile.plannerGuidance().isBlank(),
                    smokeCaseId);
        }
    }
}
