package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 压缩保真：开头（标题/文件清单）与结尾（结论）都要保留。 */
class ContextCompressorTest {

    /** 4 字符≈1 token。 */
    private static final TokenEstimator ESTIMATOR = text ->
            text == null || text.isEmpty() ? 0 : Math.max(1, text.length() / 4);

    private final ContextCompressor compressor = new ContextCompressor();

    /** 超预算时开头与结尾都保留，中间以省略标记衔接。 */
    @Test
    void shouldKeepHeadAndTailWhenOverBudget() {
        String head = "上传了以下文件：\n- material-a.txt（105 KB）\n";
        String body = "中间内容".repeat(1_000);
        String tailText = "最终结论：保留 B 方案。";
        String content = head + body + tailText;

        String compressed = compressor.tailAware(content, 250, ESTIMATOR);

        assertThat(ESTIMATOR.estimate(compressed)).isLessThanOrEqualTo(250);
        assertThat(compressed).contains("上传了以下文件").contains("material-a.txt")
                .contains(tailText).contains("已压缩").contains("…");
    }

    /** 未超预算时原样返回。 */
    @Test
    void shouldReturnContentWhenFits() {
        assertThat(compressor.tailAware("短内容", 100, ESTIMATOR)).isEqualTo("短内容");
    }

    /** 预算小到只剩标记时返回空串，由调用方丢弃。 */
    @Test
    void shouldReturnEmptyWhenMarkerDoesNotFit() {
        assertThat(compressor.tailAware("x".repeat(10_000), 1, ESTIMATOR)).isEmpty();
    }
}
