package com.mychat.agent.context;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按 token tier 分配上下文预算。
 *
 * <p>分配顺序：priority 降序、同优先级保持声明序；高优先级先拿配额。
 * 单条超出剩余配额时保留尾部（见 {@link ContextCompressor#tailAware}），
 * 压缩后仍放不下则丢弃。返回的 {@code retained} 按原声明序排列，便于稳定渲染。</p>
 */
@Component
public class ContextAllocator {

    private final ContextCompressor compressor;

    public ContextAllocator(ContextCompressor compressor) {
        this.compressor = compressor;
    }

    /** kind 到预算 tier 的映射。 */
    public static String tierFor(ContextItem.Kind kind) {
        if (kind == null) {
            return TokenBudget.TIER_NICE;
        }
        return switch (kind) {
            case GOAL, CONSTRAINT -> TokenBudget.TIER_PINNED;
            case EVIDENCE, CLAIM, TODO, ERROR -> TokenBudget.TIER_MUST;
            case DIALOGUE -> TokenBudget.TIER_NICE;
        };
    }

    /** 在给定预算内挑选、压缩并计量上下文条目。 */
    public Allocation allocate(List<ContextItem> items, TokenBudget budget, TokenEstimator estimator) {
        if (budget == null || estimator == null) {
            throw new IllegalArgumentException("budget 与 estimator 不能为空");
        }
        List<ContextItem> source = new ArrayList<>();
        if (items != null) {
            for (ContextItem item : items) {
                // 空内容不参与分配，也不计入 dropped（它没有可渲染的信息）
                if (item == null || item.content().isBlank()) {
                    continue;
                }
                source.add(item);
            }
        }

        int inputBudget = budget.inputBudget();
        Map<String, Integer> caps = new LinkedHashMap<>();
        Map<String, Integer> remaining = new LinkedHashMap<>();
        Map<String, Integer> used = new LinkedHashMap<>();
        Map<String, Integer> droppedByTier = new LinkedHashMap<>();
        for (String tier : List.of(TokenBudget.TIER_PINNED, TokenBudget.TIER_MUST, TokenBudget.TIER_NICE)) {
            int cap = budget.tierTokens(tier);
            caps.put(tier, cap);
            remaining.put(tier, cap);
            used.put(tier, 0);
            droppedByTier.put(tier, 0);
        }
        if (source.isEmpty()) {
            return new Allocation(List.of(), 0, 0, 0,
                    buildReport(caps, used, droppedByTier, 0, 0, 0, 0, inputBudget));
        }

        List<IndexedItem> ordered = new ArrayList<>(source.size());
        for (int index = 0; index < source.size(); index++) {
            ordered.add(new IndexedItem(index, source.get(index)));
        }
        ordered.sort(Comparator.comparingInt((IndexedItem entry) -> entry.item().priority())
                .reversed()
                .thenComparingInt(IndexedItem::index));

        ContextItem[] retained = new ContextItem[source.size()];
        Map<String, Integer> seenKeys = new HashMap<>();
        int totalRemaining = inputBudget;
        int usedTokens = 0;
        int dropped = 0;
        int compressed = 0;

        for (IndexedItem entry : ordered) {
            ContextItem item = entry.item();
            String tier = tierFor(item.kind());
            // 内容级去重：同文只保留优先级最高的一份，避免同一证据占两次预算
            String dedupeKey = compressor.dedupeKey(item.content());
            if (seenKeys.containsKey(dedupeKey)) {
                dropped++;
                droppedByTier.merge(tier, 1, Integer::sum);
                continue;
            }
            seenKeys.put(dedupeKey, entry.index());
            int available = Math.min(remaining.get(tier), totalRemaining);
            int itemTokens = item.tokens() > 0 ? item.tokens() : estimator.estimate(item.content());
            if (available <= 0) {
                dropped++;
                droppedByTier.merge(tier, 1, Integer::sum);
                continue;
            }
            if (itemTokens <= available) {
                retained[entry.index()] = item;
                used.merge(tier, itemTokens, Integer::sum);
                remaining.merge(tier, -itemTokens, Integer::sum);
                usedTokens += itemTokens;
                totalRemaining -= itemTokens;
                continue;
            }

            // 超配额：保留尾部，压缩后仍须放得下
            String compressedContent = compressor.tailAware(item.content(), available, estimator);
            int compressedTokens = estimator.estimate(compressedContent);
            if (compressedContent.isEmpty() || compressedTokens <= 0 || compressedTokens > available) {
                dropped++;
                droppedByTier.merge(tier, 1, Integer::sum);
                continue;
            }
            if (!compressedContent.equals(item.content())) {
                compressed++;
            }
            retained[entry.index()] = item.withContent(compressedContent, compressedTokens);
            used.merge(tier, compressedTokens, Integer::sum);
            remaining.merge(tier, -compressedTokens, Integer::sum);
            usedTokens += compressedTokens;
            totalRemaining -= compressedTokens;
        }

        List<ContextItem> output = new ArrayList<>();
        for (ContextItem item : retained) {
            if (item != null) {
                output.add(item);
            }
        }
        return new Allocation(List.copyOf(output), usedTokens, dropped, compressed,
                buildReport(caps, used, droppedByTier, output.size(), dropped, compressed,
                        usedTokens, inputBudget));
    }

    /** 一行文本报告：各 tier 占用/丢弃 + 全量计数。 */
    private static String buildReport(
            Map<String, Integer> caps,
            Map<String, Integer> used,
            Map<String, Integer> droppedByTier,
            int retained,
            int dropped,
            int compressed,
            int usedTokens,
            int inputBudget) {
        StringBuilder report = new StringBuilder("tiers: ");
        for (String tier : caps.keySet()) {
            report.append(tier)
                    .append('=')
                    .append(used.getOrDefault(tier, 0))
                    .append('/')
                    .append(caps.getOrDefault(tier, 0))
                    .append("(dropped=")
                    .append(droppedByTier.getOrDefault(tier, 0))
                    .append(") ");
        }
        return report.append("retained=").append(retained)
                .append(" dropped=").append(dropped)
                .append(" compressed=").append(compressed)
                .append(" used=").append(usedTokens).append('/').append(inputBudget)
                .toString();
    }

    /** 带声明序号的条目，保证同优先级稳定排序。 */
    private record IndexedItem(int index, ContextItem item) {
    }

    /** 一次分配的不可变结果：保留项、计量与一行诊断报告。 */
    public record Allocation(
            List<ContextItem> retained,
            int usedTokens,
            int dropped,
            int compressed,
            String report) {

        /** 固化列表与报告。 */
        public Allocation {
            retained = retained == null ? List.of() : List.copyOf(retained);
            report = report == null ? "" : report;
        }
    }
}
