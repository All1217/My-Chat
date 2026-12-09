package com.mychat.agent.memory;

import java.util.List;

/** 一次观察的治理结果：事实、产物、废弃项与去重键。 */
public record ObservationDigest(
        List<MemoryItem> facts,
        List<MemoryItem> artifacts,
        List<MemoryItem> discarded,
        String dedupeKey,
        int originalChars) {

    /** 固化列表。 */
    public ObservationDigest {
        facts = facts == null ? List.of() : List.copyOf(facts);
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        discarded = discarded == null ? List.of() : List.copyOf(discarded);
        dedupeKey = dedupeKey == null ? "" : dedupeKey;
        originalChars = Math.max(0, originalChars);
    }
}
