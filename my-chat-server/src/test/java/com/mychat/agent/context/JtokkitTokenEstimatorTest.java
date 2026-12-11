package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** jtokkit token 估算器的空值安全与退化路径。 */
class JtokkitTokenEstimatorTest {

    private final TokenEstimator estimator = new JtokkitTokenEstimator();

    /** 空串与 null 不消耗 token。 */
    @Test
    void emptyTextCostsNothing() {
        assertEquals(0, estimator.estimate(""));
        assertEquals(0, estimator.estimate(null));
    }

    /** 正常文本返回正数 token 数，且长文本不少于短文本。 */
    @Test
    void normalTextCostsPositiveTokens() {
        int shortText = estimator.estimate("你好，上下文预算。");
        int longText = estimator.estimate("你好，上下文预算。这里是一段更长的运行时上下文文本，用来验证 token 数随长度增长。");

        assertTrue(shortText > 0);
        assertTrue(longText > shortText);
    }

    /** 底层编码不可用时退化为字符近似，仍然非负且非零。 */
    @Test
    void fallsBackWhenEncodingUnavailable() {
        TokenEstimator fallback = new JtokkitTokenEstimator(null);
        assertEquals(0, fallback.estimate(""));
        assertTrue(fallback.estimate("hello world") > 0);
    }
}
