package com.mychat.apps.roleplay.session;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户回合气泡文案组装：主输入=话语，可选补充=动作/背景；一行一个气泡。
 * <p>以带类型标记的纯文本存入 Session Memory，供 AI 理解与前端解析；标记本身不是用户台词。</p>
 */
public final class RoleplayUserTurnComposer {

    public static final String TAG_SPEECH = "【话语】";
    public static final String TAG_SUPPLEMENT = "【动作/背景】";

    private RoleplayUserTurnComposer() {
    }

    /** 组装用户消息文本；两处都为空时拒绝。 */
    public static String compose(String speech, String supplement, boolean supplementFirst) {
        List<String> speechBubbles = splitLines(speech);
        List<String> supplementBubbles = splitLines(supplement);
        if (speechBubbles.isEmpty() && supplementBubbles.isEmpty()) {
            throw new IllegalArgumentException("请输入话语或动作/背景");
        }
        List<String> lines = new ArrayList<>();
        if (supplementFirst) {
            appendTagged(lines, TAG_SUPPLEMENT, supplementBubbles);
            appendTagged(lines, TAG_SPEECH, speechBubbles);
        } else {
            appendTagged(lines, TAG_SPEECH, speechBubbles);
            appendTagged(lines, TAG_SUPPLEMENT, supplementBubbles);
        }
        return String.join("\n", lines);
    }

    /** 按行拆气泡：去掉空行，保留行内文字。 */
    static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<>();
        if (!StringUtils.hasText(text)) {
            return lines;
        }
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                lines.add(trimmed);
            }
        }
        return lines;
    }

    /** 给气泡行加类型前缀。 */
    private static void appendTagged(List<String> lines, String tag, List<String> bubbles) {
        for (String bubble : bubbles) {
            lines.add(tag + bubble);
        }
    }
}
