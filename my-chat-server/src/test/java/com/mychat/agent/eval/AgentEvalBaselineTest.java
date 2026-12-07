package com.mychat.agent.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 评测 baseline 闸门：改 Prompt / Profile / 预算后，稳定字段必须逐条不变。
 *
 * <p>重新生成基线：{@code -Dagent.eval.updateBaseline=true}，人工看 diff 后再提交。
 */
class AgentEvalBaselineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path BASELINE = Path.of(
            "src", "test", "resources", "agent-eval", "baseline.json");

    /** 对比全部用例的稳定字段；record 模式只写文件不做断言。 */
    @Test
    void shouldMatchBaseline() throws Exception {
        List<BaselineRow> actual = new ArrayList<>();
        for (EvalCase evalCase : EvalCaseLoader.loadDefault()) {
            actual.add(BaselineRow.from(new EvalHarness().run(evalCase)));
        }
        if (Boolean.getBoolean("agent.eval.updateBaseline")) {
            Files.writeString(BASELINE,
                    MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(actual),
                    StandardCharsets.UTF_8);
            return;
        }
        assertThat(BASELINE)
                .as("baseline 不存在，先运行 -Dagent.eval.updateBaseline=true")
                .exists();
        List<BaselineRow> expected = MAPPER.readValue(
                BASELINE.toFile(), new TypeReference<List<BaselineRow>>() {
                });
        assertThat(actual).containsExactlyElementsOf(expected);
    }

    /** baseline 只比较稳定字段，不比较 elapsedMs。 */
    public record BaselineRow(String id, String status, String failureCode,
                              int steps, int toolCalls, int tokens, boolean degraded) {

        /** 从一次评测结果投影。 */
        static BaselineRow from(EvalResult eval) {
            return new BaselineRow(
                    eval.evalCase().id(),
                    eval.result().status().name(),
                    text(eval.result().metrics().get("failureCode")),
                    eval.result().steps().size(),
                    number(eval.result().metrics().get("toolCalls")),
                    number(eval.result().metrics().get("tokenUsage")),
                    Boolean.TRUE.equals(eval.result().metrics().get("degraded")));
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
}
