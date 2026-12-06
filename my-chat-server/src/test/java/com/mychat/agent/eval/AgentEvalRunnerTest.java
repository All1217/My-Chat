package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Agent 冒烟评测：离线跑固定用例并产出报告。 */
class AgentEvalRunnerTest {

    private static final EvalReport REPORT = new EvalReport();

    /** 逐条执行固定用例，失败即红。 */
    @TestFactory
    Stream<DynamicTest> shouldPassAllSmokeCases() throws Exception {
        List<EvalCase> cases = EvalCaseLoader.loadDefault();
        assertThat(cases).as("用例数量").hasSize(10);
        return cases.stream().map(evalCase -> DynamicTest.dynamicTest(
                evalCase.id(),
                () -> {
                    EvalResult result = new EvalHarness().run(evalCase);
                    assertMatches(evalCase, result.result());
                    REPORT.add(result);
                }));
    }

    /** 生成人读与机读报告。 */
    @AfterAll
    static void shouldWriteReport() throws Exception {
        EvalReportWriter.write(REPORT, Path.of("target", "agent-eval"));
        assertThat(REPORT.rows()).as("报告行数").hasSize(10);
    }

    /** 断言一次运行满足用例期望。 */
    private static void assertMatches(EvalCase evalCase, AgentRunResult result) {
        EvalCase.Expect expect = evalCase.expect();
        assertThat(result.status().name())
                .as("用例 %s 的终态", evalCase.id())
                .isEqualTo(expect.status());
        assertThat(text(result.metrics().get("terminationReason")))
                .as("用例 %s 的终止原因", evalCase.id())
                .isEqualTo(expect.terminationReason());
        if (expect.maxSteps() != null) {
            assertThat(result.steps().size())
                    .as("用例 %s 的步数", evalCase.id())
                    .isLessThanOrEqualTo(expect.maxSteps());
        }
        if (expect.forbiddenActions() != null && !expect.forbiddenActions().isEmpty()) {
            Set<String> executed = result.steps().stream()
                    .map(AgentStepResult::actionId)
                    .collect(Collectors.toSet());
            assertThat(executed)
                    .as("用例 %s 不应执行禁止动作", evalCase.id())
                    .doesNotContainAnyElementsOf(expect.forbiddenActions());
        }
        if (expect.minTokens() != null) {
            assertThat(number(result.metrics().get("tokenUsage")))
                    .as("用例 %s 的 token 下限", evalCase.id())
                    .isGreaterThanOrEqualTo(expect.minTokens());
        }
        if (expect.toolCalls() != null) {
            assertThat(number(result.metrics().get("toolCalls")))
                    .as("用例 %s 的工具调用数", evalCase.id())
                    .isEqualTo(expect.toolCalls());
        }
        if (expect.steps() != null) {
            assertThat(result.steps().size())
                    .as("用例 %s 的精确步数", evalCase.id())
                    .isEqualTo(expect.steps());
        }
    }

    /** 安全转文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 安全转整数。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
