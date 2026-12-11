package com.mychat.agent.context;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingRegistry;
import com.knuddels.jtokkit.api.EncodingType;
import org.springframework.stereotype.Component;

/**
 * 基于 jtokkit CL100K_BASE 的 token 估算器。
 *
 * <p>使用懒加载注册表，只加载用到的编码；遇到特殊 token 等底层异常时退化为字符近似，
 * 保证估算永远返回非负值而不是打断主流程。</p>
 */
@Component
public class JtokkitTokenEstimator implements TokenEstimator {

    /** 退化估算：平均每个 token 约 4 个字符。 */
    private static final int CHARS_PER_TOKEN = 4;

    private final Encoding encoding;

    public JtokkitTokenEstimator() {
        this(loadEncoding());
    }

    /** 测试可注入 null 以覆盖退化路径。 */
    JtokkitTokenEstimator(Encoding encoding) {
        this.encoding = encoding;
    }

    /** 精确计数；底层不可用时退化为字符近似。 */
    @Override
    public int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        if (encoding != null) {
            try {
                return Math.max(0, encoding.countTokensOrdinary(text));
            } catch (RuntimeException ignored) {
                // 极端字符序列可能导致计数失败，下面退化为字符近似
            }
        }
        return Math.max(1, (text.length() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN);
    }

    /** 懒加载 CL100K_BASE；加载失败返回 null，由调用方走退化路径。 */
    private static Encoding loadEncoding() {
        try {
            EncodingRegistry registry = Encodings.newLazyEncodingRegistry();
            return registry.getEncoding(EncodingType.CL100K_BASE);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
