package com.mychat.agent.context;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 上下文压缩与去重工具。
 *
 * <p>压缩策略是「保尾部」：结论、报错、最终产出通常落在文本尾部，优先保留尾部并
 * 在最前面加一行压缩标记，保证压缩后 token 数不超过给定预算。</p>
 */
@Component
public class ContextCompressor {

    /** 压缩标记；N 为原文字符数。 */
    private static final String MARKER_FORMAT = "…（已压缩，原 %d 字；保留开头与结尾）";

    /** 压缩时额外保留的开头字符数：保住标题、文件清单、结论摘要等开头信息。 */
    private static final int HEAD_CHARS = 200;

    /**
     * 在 token 预算内保留文本尾部；未超预算时原样返回。
     *
     * @param content     原文，null 视为空串
     * @param budgetTokens 允许的最大 token 数，小于等于 0 时返回空串
     * @param estimator   token 估算器，不能为 null
     * @return 不超过预算的尾部文本（可能只包含压缩标记），或空串
     */
    public String tailAware(String content, int budgetTokens, TokenEstimator estimator) {
        if (estimator == null) {
            throw new IllegalArgumentException("estimator 不能为空");
        }
        String text = content == null ? "" : content;
        if (text.isEmpty()) {
            return "";
        }
        int budget = Math.max(0, budgetTokens);
        if (budget == 0) {
            return "";
        }
        if (estimator.estimate(text) <= budget) {
            return text;
        }
        String marker = MARKER_FORMAT.formatted(text.length());
        if (estimator.estimate(marker) > budget) {
            // 连标记都放不下，交给调用方丢弃
            return "";
        }
        // 先保住开头（标题/文件清单），再保住结尾（结论/报错），中间标记省略
        String prefix = marker + "\n";
        if (text.length() > HEAD_CHARS * 2) {
            String head = text.substring(0, HEAD_CHARS);
            String withHead = marker + "\n" + head + "\n…\n";
            if (estimator.estimate(withHead) <= budget) {
                prefix = withHead;
            }
        }
        // 二分搜索可容纳的最大尾部字符数
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            String candidate = prefix + tail(text, mid);
            if (estimator.estimate(candidate) <= budget) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return prefix + tail(text, low);
    }

    /** 内容去重键：SHA-256 十六进制前 16 位；null 按空串处理。 */
    public String dedupeKey(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("生成 dedupeKey 失败", exception);
        }
    }

    /** 取末尾 keepChars 个字符；不把代理对切成两半。 */
    private static String tail(String text, int keepChars) {
        int keep = Math.max(0, Math.min(keepChars, text.length()));
        int start = text.length() - keep;
        if (start > 0
                && start < text.length()
                && Character.isLowSurrogate(text.charAt(start))
                && Character.isHighSurrogate(text.charAt(start - 1))) {
            start++;
        }
        return text.substring(start);
    }
}
