package com.mychat.controller;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.runtime.AgentRuntime;
import com.mychat.agent.trace.PublicProgressQueryService;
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

import java.util.List;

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

    /** 注入查询仓库、公开时间线与 Runtime。 */
    public AgentRuntimeController(AgentRunRepository repository,
                                  PublicProgressQueryService progressQuery,
                                  AgentRuntime runtime) {
        this.repository = repository;
        this.progressQuery = progressQuery;
        this.runtime = runtime;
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
}
