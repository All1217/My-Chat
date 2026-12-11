package com.mychat.agent.context;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 旧 {@link ContextBlock} 到 {@link ContextItem} 的适配层。
 *
 * <p>kind 按槽位前缀推断：system.* 视为硬约束，memory.* 视为对话历史，其余视为证据。
 * slots 沿用 block.slot() 作为 source/ref，保持可溯源。</p>
 */
@Component
public class LegacyContextAdapter {

    /** 单块转换：tokens 由调用方提供或估算。 */
    public ContextItem fromBlock(ContextBlock block, int tokens, int index) {
        if (block == null) {
            throw new IllegalArgumentException("block 不能为空");
        }
        String content = block.content() == null ? "" : block.content();
        return ContextItem.of(
                block.slot() + "#" + index,
                kindFor(block.slot()),
                block.role(),
                block.slot(),
                block.priority(),
                Math.max(0, tokens),
                content,
                block.slot(),
                trustFor(block.source()),
                index);
    }

    /** 批量转换：跳空块，token 数交给估算器。 */
    public List<ContextItem> fromBlocks(List<ContextBlock> blocks, TokenEstimator estimator) {
        if (estimator == null) {
            throw new IllegalArgumentException("estimator 不能为空");
        }
        List<ContextItem> items = new ArrayList<>();
        if (blocks == null) {
            return items;
        }
        int index = 0;
        for (ContextBlock block : blocks) {
            if (block == null || block.content() == null || block.content().isBlank()) {
                continue;
            }
            int tokens = estimator.estimate(block.content());
            items.add(fromBlock(block, tokens, index++));
        }
        return List.copyOf(items);
    }

    /** 槽位前缀到语义 kind：system.* → CONSTRAINT，memory.* → DIALOGUE，其余 → EVIDENCE。 */
    public static ContextItem.Kind kindFor(String slot) {
        if (slot == null) {
            return ContextItem.Kind.EVIDENCE;
        }
        if (slot.startsWith("system.")) {
            return ContextItem.Kind.CONSTRAINT;
        }
        if (slot.startsWith("memory.")) {
            return ContextItem.Kind.DIALOGUE;
        }
        return ContextItem.Kind.EVIDENCE;
    }

    /** 旧来源类别到可信度：只读/上传是直接来源，派生与工具观测是派生来源。 */
    private static ContextItem.Trust trustFor(ContextBlock.Source source) {
        if (source == ContextBlock.Source.DERIVED || source == ContextBlock.Source.TOOL_OBSERVATION) {
            return ContextItem.Trust.DERIVED;
        }
        return ContextItem.Trust.DIRECT;
    }
}
