package com.mychat.controller;

import com.mychat.agent.eval.AgentEvalAssessmentService;
import com.mychat.agent.eval.AgentEvalAssessmentVO;
import com.mychat.agent.eval.AgentEvalDefinitionService;
import com.mychat.agent.eval.AgentEvalDefinitionVO;
import com.mychat.agent.eval.AgentEvalIncidentService;
import com.mychat.agent.eval.AgentEvalIncidentVO;
import com.mychat.agent.eval.AgentEvalOverviewService;
import com.mychat.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 评估闭环接口：事故台账/状态流转/转回归用例、人工复核、定义目录。 */
@RestController
@RequestMapping("/ai/agent/eval")
public class AgentEvalController {

    private final AgentEvalIncidentService incidentService;
    private final AgentEvalAssessmentService assessmentService;
    private final AgentEvalOverviewService overviewService;
    private final AgentEvalDefinitionService definitionService;

    /** 注入事故、台账、概览与定义目录服务。 */
    public AgentEvalController(AgentEvalIncidentService incidentService,
                               AgentEvalAssessmentService assessmentService,
                               AgentEvalOverviewService overviewService,
                               AgentEvalDefinitionService definitionService) {
        this.incidentService = incidentService;
        this.assessmentService = assessmentService;
        this.overviewService = overviewService;
        this.definitionService = definitionService;
    }

    /** 定义目录（含口径/版本/范围/指标刻度/rubric/状态）。 */
    @GetMapping("/definitions")
    public Result<List<AgentEvalDefinitionVO>> definitions() {
        return Result.ok(definitionService.list());
    }

    /** 事故台账。 */
    @GetMapping("/incidents")
    public Result<List<AgentEvalIncidentVO>> incidents(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String scenario,
            @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(incidentService.list(status, scenario, limit).stream()
                .map(AgentEvalIncidentVO::from).toList());
    }

    /** 历史失败回填事故（幂等）。 */
    @PostMapping("/incidents/backfill")
    public Result<Map<String, Object>> backfill(@RequestParam(defaultValue = "0") int days) {
        int processed = incidentService.backfill(days);
        return Result.ok(Map.of("processed", processed));
    }

    /** 事故状态流转（含备注与验证人）。 */
    @PostMapping("/incidents/{id}/status")
    public Result<AgentEvalIncidentVO> transition(@PathVariable String id,
                                                  @RequestBody Map<String, Object> body) {
        try {
            String status = body == null ? null : str(body.get("status"));
            String note = body == null ? null : str(body.get("note"));
            String operator = body == null ? null : str(body.get("operator"));
            return Result.ok(AgentEvalIncidentVO.from(
                    incidentService.transition(id, status, note, operator)));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return Result.fail(exception.getMessage());
        }
    }

    /** 事故转回归用例（写入 inbox 目录，状态推进到 REPRODUCED）。 */
    @PostMapping("/incidents/{id}/to-case")
    public Result<Map<String, Object>> toCase(@PathVariable String id) {
        try {
            return Result.ok(incidentService.toCase(id));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return Result.fail(exception.getMessage());
        }
    }

    /** 人工复核队列（待复核，按最久等待排序）。 */
    @GetMapping("/review/queue")
    public Result<List<AgentEvalAssessmentVO>> reviewQueue() {
        return Result.ok(overviewService.reviewQueue().stream()
                .map(AgentEvalAssessmentVO::from).toList());
    }

    /** 提交人工复核（只写 human_* 列，不覆盖机评）。 */
    @PostMapping("/assessments/{id}/review")
    public Result<AgentEvalAssessmentVO> review(@PathVariable String id,
                                                @RequestBody Map<String, Object> body) {
        try {
            String verdict = body == null ? null : str(body.get("verdict"));
            String note = body == null ? null : str(body.get("note"));
            String reviewer = body == null ? null : str(body.get("reviewer"));
            List<String> tags = new ArrayList<>();
            if (body != null && body.get("tags") instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null && !String.valueOf(item).isBlank()) {
                        tags.add(String.valueOf(item).trim());
                    }
                }
            }
            return Result.ok(AgentEvalAssessmentVO.from(
                    assessmentService.review(id, verdict, note, tags, reviewer)));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return Result.fail(exception.getMessage());
        }
    }

    /** 单条评估记录（复核队列点开详情/刷新用）。 */
    @GetMapping("/assessments/{id}")
    public Result<AgentEvalAssessmentVO> assessment(@PathVariable String id) {
        try {
            return Result.ok(AgentEvalAssessmentVO.from(assessmentService.require(id)));
        } catch (IllegalArgumentException exception) {
            return Result.fail(exception.getMessage());
        }
    }

    /** 安全转字符串。 */
    private static String str(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
