package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** LoopGuard 两条规则的纯函数测试。 */
class LoopGuardTest {

    private final LoopGuard guard = new LoopGuard();

    /** 相同动作 + 相同指令命中重复动作。 */
    @Test
    void shouldDetectRepeatedActionAndInstruction() {
        AgentDecision decision = AgentDecision.action("read", "same", Map.of());

        LoopGuard.Detection detection = guard.detect(
                decision, List.of(AgentDecision.action("read", "same", Map.of())), List.of());

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.REPEAT_ACTION);
        assertThat(detection.message()).contains("重复动作");
    }

    /** 连续两步观察完全相同命中无新增信息。 */
    @Test
    void shouldDetectNoNewObservation() {
        AgentStepResult first = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "same", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "read", AgentStepResult.Status.SUCCEEDED, "same", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("write", "next", Map.of()), List.of(), List.of(first, second));

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.NO_NEW_OBSERVATION);
        assertThat(detection.message()).contains("新增信息");
    }

    /** 连续三次同动作成功命中硬空转，避免滑到步预算耗尽。 */
    @Test
    void shouldDetectThreeSuccessfulSameActions() {
        AgentStepResult first = new AgentStepResult(
                1, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "a", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "b", null, Map.of());
        AgentStepResult third = new AgentStepResult(
                3, "paper_warehouse_analyze", AgentStepResult.Status.SUCCEEDED, "c", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("paper_warehouse_analyze", "again", Map.of()),
                List.of(), List.of(first, second, third));

        assertThat(detection.hit()).isTrue();
        assertThat(detection.rule()).isEqualTo(LoopGuard.Rule.REPEAT_ACTION);
    }

    /** 正常推进时不应误判。 */
    @Test
    void shouldNotTriggerOnProgress() {
        AgentStepResult first = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "a", null, Map.of());
        AgentStepResult second = new AgentStepResult(
                2, "read", AgentStepResult.Status.SUCCEEDED, "b", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("read", "next", Map.of()),
                List.of(AgentDecision.action("read", "first", Map.of())),
                List.of(first, second));

        assertThat(detection.hit()).isFalse();
        assertThat(detection.rule()).isNull();
    }

    /** recall 是只读回读，重复读到同一段内容属预期，不能当成空转拦下。 */
    @Test
    void shouldNotTriggerWhenRepeatedRecallReturnsSameContent() {
        AgentStepResult search = new AgentStepResult(
                1, "search", AgentStepResult.Status.SUCCEEDED, "长搜索结果", null, Map.of());
        AgentStepResult recall1 = new AgentStepResult(
                2, "recall", AgentStepResult.Status.SUCCEEDED, "长搜索结果", null, Map.of());
        AgentStepResult recall2 = new AgentStepResult(
                3, "recall", AgentStepResult.Status.SUCCEEDED, "长搜索结果", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("recall", "回读 art:s1#search", Map.of()),
                List.of(),
                List.of(search, recall1, recall2));

        assertThat(detection.hit()).isFalse();
        assertThat(detection.rule()).isNull();
    }

    /** 连续三次 recall 也不算硬空转（可能是在分页读取）。 */
    @Test
    void shouldNotTriggerOnThreeConsecutiveRecalls() {
        AgentStepResult r1 = new AgentStepResult(
                1, "recall", AgentStepResult.Status.SUCCEEDED, "第一页", null, Map.of());
        AgentStepResult r2 = new AgentStepResult(
                2, "recall", AgentStepResult.Status.SUCCEEDED, "第二页", null, Map.of());
        AgentStepResult r3 = new AgentStepResult(
                3, "recall", AgentStepResult.Status.SUCCEEDED, "第三页", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("finish", "", Map.of()),
                List.of(),
                List.of(r1, r2, r3));

        assertThat(detection.hit()).isFalse();
    }

    /** read_artifact 分页回读同一段内容也不应被判空转。 */
    @Test
    void shouldNotTriggerOnRepeatedReadArtifactPages() {
        AgentStepResult page1 = new AgentStepResult(
                1, "read_artifact", AgentStepResult.Status.SUCCEEDED, "同一段证据", null, Map.of());
        AgentStepResult page2 = new AgentStepResult(
                2, "read_artifact", AgentStepResult.Status.SUCCEEDED, "同一段证据", null, Map.of());

        LoopGuard.Detection detection = guard.detect(
                AgentDecision.action("read_artifact", "再读一次", Map.of()),
                List.of(),
                List.of(page1, page2));

        assertThat(detection.hit()).isFalse();
    }

    /** recall 空句柄误触后再次 recall（同动作同指令）不应直接判死。 */
    @Test
    void shouldNotTriggerOnRepeatedRecallDecision() {
        AgentDecision decision = AgentDecision.action("recall", "回读一下", Map.of());

        LoopGuard.Detection detection = guard.detect(
                decision, List.of(decision), List.of());

        assertThat(detection.hit()).isFalse();
    }

    /** search_evidence 无命中后重复同一关键词也不应直接判死。 */
    @Test
    void shouldNotTriggerOnRepeatedSearchEvidenceDecision() {
        AgentDecision decision = AgentDecision.action("search_evidence", "搜 zzz", Map.of("query", "zzz"));

        LoopGuard.Detection detection = guard.detect(
                decision, List.of(decision), List.of());

        assertThat(detection.hit()).isFalse();
    }
}