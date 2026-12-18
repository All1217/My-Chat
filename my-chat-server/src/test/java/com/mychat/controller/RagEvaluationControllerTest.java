package com.mychat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.service.knowledge.api.RagEvalCaseView;
import com.mychat.service.knowledge.api.RagEvalRunSummaryView;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import com.mychat.service.knowledge.api.SaveRagEvalCaseCommand;
import com.mychat.service.knowledge.api.StartRagEvalRunCommand;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RAG 评估接口适配器：路由、Result 包装与参数异常映射。
 */
class RagEvaluationControllerTest {

    private final RagEvaluationFacade facade = mock(RagEvaluationFacade.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new RagEvaluationController(facade)).build();

    /** 列表接口走公开契约并返回 Result 包装。 */
    @Test
    void shouldListCases() throws Exception {
        RagEvalCaseView view = new RagEvalCaseView();
        view.setId("case-1");
        view.setQuery("封装");
        when(facade.listCases("kb-1")).thenReturn(List.of(view));

        mockMvc.perform(get("/ai/knowledge-base/eval/cases").param("kbId", "kb-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value("case-1"));
    }

    /** 参数异常映射为 Result code=400，HTTP 仍 200（与现有 Controller 一致）。 */
    @Test
    void shouldMapIllegalArgumentToResult400() throws Exception {
        when(facade.createCase(any()))
                .thenThrow(new IllegalArgumentException("query 不能为空"));

        mockMvc.perform(post("/ai/knowledge-base/eval/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SaveRagEvalCaseCommand())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("query 不能为空"));
    }

    /** 启动运行接口转发到门面。 */
    @Test
    void shouldStartRun() throws Exception {
        RagEvalRunSummaryView view = new RagEvalRunSummaryView();
        view.setId("run-1");
        view.setStatus("PENDING");
        when(facade.startRun(any())).thenReturn(view);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");

        mockMvc.perform(post("/ai/knowledge-base/eval/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value("run-1"));
    }

    /** /runs/compare 静态路径不被 /runs/{runId} 抢占。 */
    @Test
    void shouldRouteCompareEndpoint() throws Exception {
        when(facade.compareRuns("base", "target")).thenReturn(null);

        mockMvc.perform(get("/ai/knowledge-base/eval/runs/compare")
                        .param("baseRunId", "base")
                        .param("targetRunId", "target"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(facade).compareRuns(eq("base"), eq("target"));
    }
}
