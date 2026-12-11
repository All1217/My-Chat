package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ContextRenderer 的标头、引用与空输入。 */
class ContextRendererTest {

    private final ContextRenderer renderer = new ContextRenderer();

    /** 每项输出 kind/source 标头，ref 非空时追加引用行。 */
    @Test
    void rendersHeadersAndReferences() {
        ContextItem withRef = ContextItem.of(
                "goal-1", ContextItem.Kind.GOAL, ContextBlock.Role.USER, "run.goal",
                100, 5, "完成报告", "goal#1", ContextItem.Trust.DIRECT, 1);
        ContextItem withoutRef = ContextItem.of(
                "err-1", ContextItem.Kind.ERROR, 50, "工具超时");

        String text = renderer.render(List.of(withRef, withoutRef));

        assertTrue(text.contains("【GOAL / run.goal】"));
        assertTrue(text.contains("完成报告"));
        assertTrue(text.contains("（引用：goal#1）"));
        assertTrue(text.contains("【ERROR / unknown】"));
        assertTrue(text.contains("工具超时"));
        assertTrue(text.endsWith("\n\n"));
        assertFalse(text.contains("（引用：unknown）"));
    }

    /** null/空列表渲染为空串。 */
    @Test
    void emptyInputRendersEmptyString() {
        assertEquals("", renderer.render(List.of()));
        assertEquals("", renderer.render(null));
    }
}
