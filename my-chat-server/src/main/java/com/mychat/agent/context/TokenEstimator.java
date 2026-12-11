package com.mychat.agent.context;

/** token 估算器：实现必须线程安全，空输入返回 0，任何异常都必须退化为非负估算。 */
@FunctionalInterface
public interface TokenEstimator {

    /** 估算文本占用的 token 数；null/空串返回 0。 */
    int estimate(String text);
}
