package com.mychat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.runtime.AgentRuntime;
import com.mychat.agent.runtime.ScenarioProfileRegistry;
import com.mychat.agent.scenario.ScenarioDeclarations;
import com.mychat.agent.trace.PublicProgressQueryService;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** `/ai/agent` 只读与审批/恢复端点的接口级测试（MockMvc standalone）。 */
class AgentRuntimeControllerTest {

    private final AgentRunRepository repository = mock(AgentRunRepository.class);
    private final PublicProgressQueryService queryService = mock(PublicProgressQueryService.class);
    private final AgentRuntime runtime = mock(AgentRuntime.class);
    private final ScenarioProfileRegistry profiles =
            new ScenarioProfileRegistry(ScenarioDeclarations.all());
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
            new AgentRuntimeController(repository, queryService, runtime, profiles)).build();

    /** 场景目录：11 行，字段齐全，不返回 prompt 正文。 */
    @Test
    void shouldListScenarios() throws Exception {
        mockMvc.perform(get("/ai/agent/scenarios"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(11))
                .andExpect(jsonPath("$.data[0].id").value("MAIN_CHAT"))
                .andExpect(jsonPath("$.data[0].maxSteps").value(6))
                .andExpect(jsonPath("$.data[0].smokeCaseId").value("main-normal-001"))
                .andExpect(jsonPath("$.data[0].hasSystemConstraint").value(false))
                .andExpect(jsonPath("$.data[10].id").value("PAPER_TRADE_REVIEW"));
    }

    /** Run 列表。 */
    @Test
    void shouldListRuns() throws Exception {
        when(repository.search(isNull(), isNull(), isNull(), isNull(), isNull(), eq(20)))
                .thenReturn(List.of(run("run-1")));

        mockMvc.perform(get("/ai/agent/runs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("run-1"))
                .andExpect(jsonPath("$[0].status").value("SUCCEEDED"));
    }

    /** Run 详情（含时间线与审批）。 */
    @Test
    void shouldReturnRunDetail() throws Exception {
        when(repository.require("run-1")).thenReturn(run("run-1"));
        when(queryService.list("run-1")).thenReturn(List.of());
        when(repository.listApprovals("run-1")).thenReturn(List.of(approval("approval-1")));

        mockMvc.perform(get("/ai/agent/runs/run-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.id").value("run-1"))
                .andExpect(jsonPath("$.approvals[0].id").value("approval-1"));
    }

    /** 审批列表。 */
    @Test
    void shouldListApprovals() throws Exception {
        when(repository.listApprovals("run-1")).thenReturn(List.of(approval("approval-1")));

        mockMvc.perform(get("/ai/agent/runs/run-1/approvals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("approval-1"));
    }

    /** 审批决策。 */
    @Test
    void shouldDecideApproval() throws Exception {
        AgentApproval approval = approval("approval-1");
        when(repository.decideApproval("approval-1", true, "tester", "ok"))
                .thenReturn(approval);

        mockMvc.perform(post("/ai/agent/approvals/approval-1/decide")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("approved", true, "decidedBy", "tester", "note", "ok"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("approval-1"));
    }

    /** 审批决策必须提供决定人。 */
    @Test
    void shouldRejectBlankDecidedBy() throws Exception {
        mockMvc.perform(post("/ai/agent/approvals/approval-1/decide")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":true,\"decidedBy\":\"\",\"note\":\"ok\"}"))
                .andExpect(status().isBadRequest());
    }

    /** 取消 Run。 */
    @Test
    void shouldCancelRun() throws Exception {
        doNothing().when(runtime).cancel("run-1");

        mockMvc.perform(post("/ai/agent/runs/run-1/cancel"))
                .andExpect(status().isOk());

        verify(runtime).cancel("run-1");
    }

    /** 恢复 Run。 */
    @Test
    void shouldResumeRun() throws Exception {
        when(runtime.resume("run-1")).thenReturn(new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "ok", List.of(), null, Map.of()));

        mockMvc.perform(post("/ai/agent/runs/run-1/resume"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    /** 构造 Run 实体。 */
    private AgentRun run(String id) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setScenario("MAIN_CHAT");
        run.setStatus("SUCCEEDED");
        run.setCurrentStep(1);
        run.setTotalTokens(10L);
        run.setCreatedAt(LocalDateTime.now());
        run.setUpdatedAt(LocalDateTime.now());
        return run;
    }

    /** 构造审批实体。 */
    private AgentApproval approval(String id) {
        AgentApproval approval = new AgentApproval();
        approval.setId(id);
        approval.setRunId("run-1");
        approval.setStepId("run-1-step-1");
        approval.setActionId("paper_research");
        approval.setStatus("PENDING");
        return approval;
    }
}
