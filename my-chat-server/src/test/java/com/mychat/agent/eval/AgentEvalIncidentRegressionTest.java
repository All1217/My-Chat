package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 事故回归用例：读取 inbox 目录下由事故台账导出的 EvalCase 并离线重放。
 * <p>inbox 为空时跳过（首次部署或未导出用例时不产生噪音）；用例失败即红，阻止同根因复发。
 */
class AgentEvalIncidentRegressionTest {

    private static final Path DEFAULT_INBOX = Path.of("target", "agent-eval", "inbox");

    /** 逐条重放 runnable 的事故用例；断言期望终态、失败码与守卫规则。 */
    @TestFactory
    Stream<DynamicTest> shouldReproduceExportedIncidentCases() throws Exception {
        Path inbox = inboxDir();
        List<Path> files = Files.isDirectory(inbox)
                ? Files.list(inbox).filter(path -> path.toString().endsWith(".json")).sorted().toList()
                : List.of();
        Assumptions.assumeTrue(!files.isEmpty(),
                "事故用例 inbox 为空（" + inbox.toAbsolutePath() + "），跳过回归");
        ObjectMapper mapper = new ObjectMapper();
        return files.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> {
            EvalCase evalCase = mapper.readValue(file.toFile(), EvalCase.class);
            if (!Boolean.TRUE.equals(evalCase.runnable())) {
                return;
            }
            EvalResult result = new EvalHarness().run(evalCase);
            EvalCase.Expect expect = evalCase.expect();
            if (expect.status() != null) {
                assertThat(result.result().status().name())
                        .as("事故用例 %s 的终态", evalCase.id()).isEqualTo(expect.status());
            }
            if (expect.failureCode() != null) {
                assertThat(String.valueOf(result.result().metrics().get("failureCode")))
                        .as("事故用例 %s 的失败码", evalCase.id()).isEqualTo(expect.failureCode());
            }
            if (expect.terminationReason() != null) {
                assertThat(String.valueOf(result.result().metrics().get("terminationReason")))
                        .as("事故用例 %s 的终止原因", evalCase.id())
                        .isEqualTo(expect.terminationReason());
            }
            if (expect.guardRule() != null) {
                assertThat(result.guardRules())
                        .as("事故用例 %s 的守卫规则", evalCase.id()).contains(expect.guardRule());
            }
        }));
    }

    /** inbox 目录可用系统属性覆盖（测试/离线回归默认取服务端 target 目录）。 */
    private static Path inboxDir() {
        String configured = System.getProperty("agent.eval.inbox");
        return configured == null || configured.isBlank()
                ? DEFAULT_INBOX : Path.of(configured);
    }
}
