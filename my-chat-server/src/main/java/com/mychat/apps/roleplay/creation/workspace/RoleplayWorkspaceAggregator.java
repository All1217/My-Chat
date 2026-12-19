package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 确定性聚合：把 Map 块结果归并为篇章 Digest，统计角色候选并选择目标角色。 */
@Component
public class RoleplayWorkspaceAggregator {

    /** 常见中文外来名译字归一：爱蜜莉雅/艾米莉娅、蕾姆/雷姆等不同译名映射到同一键。 */
    private static final Map<Character, Character> TRANSLIT_EQUIVALENTS = Map.ofEntries(
            Map.entry('爱', '爱'), Map.entry('艾', '爱'), Map.entry('埃', '爱'), Map.entry('蔼', '爱'),
            Map.entry('蜜', '蜜'), Map.entry('米', '蜜'), Map.entry('密', '蜜'), Map.entry('弥', '蜜'),
            Map.entry('迷', '蜜'),
            Map.entry('莉', '莉'), Map.entry('丽', '莉'), Map.entry('利', '莉'), Map.entry('黎', '莉'),
            Map.entry('璃', '莉'),
            Map.entry('雅', '雅'), Map.entry('娅', '雅'), Map.entry('亚', '雅'),
            Map.entry('蕾', '雷'), Map.entry('雷', '雷'), Map.entry('勒', '雷'),
            Map.entry('姆', '姆'), Map.entry('母', '姆'),
            Map.entry('露', '露'), Map.entry('鲁', '露'), Map.entry('卢', '露'), Map.entry('路', '露'),
            Map.entry('丝', '丝'), Map.entry('斯', '丝'), Map.entry('思', '丝'), Map.entry('司', '丝'),
            Map.entry('尔', '尔'), Map.entry('儿', '尔'),
            Map.entry('特', '特'), Map.entry('忒', '特'),
            Map.entry('娜', '娜'), Map.entry('纳', '娜'), Map.entry('那', '娜'),
            Map.entry('莎', '莎'), Map.entry('沙', '莎'),
            Map.entry('缇', '缇'), Map.entry('提', '缇'),
            Map.entry('妮', '妮'), Map.entry('尼', '妮'),
            Map.entry('琳', '琳'), Map.entry('林', '琳'),
            Map.entry('德', '德'), Map.entry('得', '德'),
            Map.entry('拉', '拉'), Map.entry('啦', '拉'), Map.entry('菈', '拉'),
            Map.entry('卡', '卡'), Map.entry('咖', '卡'),
            Map.entry('克', '克'), Map.entry('柯', '克'));

    private final ObjectMapper objectMapper;

    /** 注入 JSON 序列化。 */
    public RoleplayWorkspaceAggregator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 聚合 Map 结果；key 为 chunkKey（arc|chapter|index）。 */
    public List<RoleplayWorkspaceArcDigest> aggregate(
            RoleplayWorkspaceManifest manifest,
            RoleplayWorkspaceTextService.ParsedContent content,
            List<RoleplayWorkspaceTextService.Chunk> selectedChunks,
            Map<String, RoleplayWorkspaceMapPayload> mapResults,
            Set<String> failedChunkKeys) {
        Map<String, List<RoleplayWorkspaceTextService.Chunk>> chunksByArc = new LinkedHashMap<>();
        for (RoleplayWorkspaceTextService.Chunk chunk : selectedChunks) {
            chunksByArc.computeIfAbsent(chunk.arcId(), k -> new ArrayList<>()).add(chunk);
        }
        Map<String, RoleplayWorkspaceTextService.ParsedChapter> chapterMap = new LinkedHashMap<>();
        for (var chapter : content.chapters()) {
            chapterMap.put(chapter.id(), chapter);
        }
        List<RoleplayWorkspaceArcDigest> digests = new ArrayList<>();
        List<RoleplayWorkspaceManifest.ManifestArc> arcs = manifest.arcs() == null
                ? List.of() : manifest.arcs();
        for (RoleplayWorkspaceManifest.ManifestArc arc : arcs) {
            List<RoleplayWorkspaceTextService.Chunk> chunks = chunksByArc.getOrDefault(arc.id(), List.of());
            List<RoleplayWorkspaceMapPayload> payloads = new ArrayList<>();
            List<String> covered = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            List<String> refs = new ArrayList<>();
            for (RoleplayWorkspaceTextService.Chunk chunk : chunks) {
                String key = key(chunk);
                RoleplayWorkspaceMapPayload payload = mapResults.get(key);
                if (payload != null) {
                    payloads.add(payload);
                    covered.add(chunk.chapterId() + "#" + chunk.chunkIndex());
                    refs.add(chunk.chapterId() + "#" + chunk.chunkIndex());
                } else if (failedChunkKeys.contains(key)) {
                    failed.add(chunk.chapterId() + "#" + chunk.chunkIndex());
                }
            }
            digests.add(mergeArc(arc, payloads, covered, failed, refs,
                    arc.sourceChapters().stream().mapToLong(id -> {
                        var chapter = chapterMap.get(id);
                        return chapter == null ? 0 : chapter.charCount();
                    }).sum()));
        }
        return digests;
    }

    /** 选择一个条目的摘要/角色/事件/设定/关系/阶段信号/证据并去重限量。 */
    private RoleplayWorkspaceArcDigest mergeArc(
            RoleplayWorkspaceManifest.ManifestArc arc,
            List<RoleplayWorkspaceMapPayload> payloads,
            List<String> covered, List<String> failed, List<String> sourceRefs,
            long charCount) {
        StringBuilder summary = new StringBuilder();
        Map<String, RoleplayWorkspaceMapPayload.MapCharacter> chars = new LinkedHashMap<>();
        Map<String, RoleplayWorkspaceMapPayload.MapEvent> events = new LinkedHashMap<>();
        Map<String, RoleplayWorkspaceMapPayload.MapWorldFact> facts = new LinkedHashMap<>();
        Map<String, RoleplayWorkspaceMapPayload.MapRelation> relations = new LinkedHashMap<>();
        Map<String, RoleplayWorkspaceMapPayload.MapStageSignal> signals = new LinkedHashMap<>();
        Map<String, RoleplayWorkspaceMapPayload.MapEvidence> evidence = new LinkedHashMap<>();
        for (RoleplayWorkspaceMapPayload payload : payloads) {
            if (payload == null) {
                continue;
            }
            if (StringUtils.hasText(payload.summary())) {
                if (summary.length() > 0) {
                    summary.append(' ');
                }
                summary.append(payload.summary().trim());
            }
            for (var c : safe(payload.characters())) {
                if (c == null || !StringUtils.hasText(c.name())) {
                    continue;
                }
                String key = c.name().trim().toLowerCase(Locale.ROOT);
                RoleplayWorkspaceMapPayload.MapCharacter old = chars.get(key);
                if (old == null) {
                    chars.put(key, new RoleplayWorkspaceMapPayload.MapCharacter(
                            c.name().trim(), safeList(c.aliases()), safeList(c.traits()),
                            text(c.state()), c.firstAppearance()));
                } else {
                    LinkedHashSet<String> aliases = new LinkedHashSet<>(old.aliases());
                    aliases.addAll(safeList(c.aliases()));
                    LinkedHashSet<String> traits = new LinkedHashSet<>(old.traits());
                    traits.addAll(safeList(c.traits()));
                    chars.put(key, new RoleplayWorkspaceMapPayload.MapCharacter(
                            old.name(), List.copyOf(aliases).stream().limit(8).toList(),
                            List.copyOf(traits).stream().limit(8).toList(),
                            StringUtils.hasText(old.state()) ? old.state() : text(c.state()),
                            Boolean.TRUE.equals(old.firstAppearance()) || Boolean.TRUE.equals(c.firstAppearance())));
                }
            }
            for (var e : safe(payload.events())) {
                if (e == null || !StringUtils.hasText(e.name())) {
                    continue;
                }
                events.putIfAbsent(norm(e.name() + "|" + e.summary()),
                        new RoleplayWorkspaceMapPayload.MapEvent(e.name().trim(),
                                safeList(e.participants()), text(e.summary()), e.isTurningPoint()));
            }
            for (var f : safe(payload.worldFacts())) {
                if (f == null || !StringUtils.hasText(f.name()) && !StringUtils.hasText(f.content())) {
                    continue;
                }
                facts.putIfAbsent(norm(f.topic() + "|" + f.name() + "|" + f.content()),
                        new RoleplayWorkspaceMapPayload.MapWorldFact(text(f.topic()), text(f.name()),
                                text(f.content()), safeList(f.keys())));
            }
            for (var r : safe(payload.relations())) {
                if (r == null || !StringUtils.hasText(r.from()) || !StringUtils.hasText(r.to())) {
                    continue;
                }
                relations.putIfAbsent(norm(r.from() + "|" + r.to() + "|" + r.type() + "|" + r.status()),
                        new RoleplayWorkspaceMapPayload.MapRelation(text(r.from()), text(r.to()),
                                text(r.type()), text(r.status())));
            }
            for (var s : safe(payload.stageSignals())) {
                if (s == null || !StringUtils.hasText(s.label())) {
                    continue;
                }
                signals.putIfAbsent(norm(s.label() + "|" + s.reason()),
                        new RoleplayWorkspaceMapPayload.MapStageSignal(text(s.label()), text(s.reason())));
            }
            for (var e : safe(payload.evidence())) {
                if (e == null || !StringUtils.hasText(e.quote())) {
                    continue;
                }
                evidence.putIfAbsent(norm(e.quote()),
                        new RoleplayWorkspaceMapPayload.MapEvidence(text(e.quote()), text(e.supports())));
            }
        }
        return new RoleplayWorkspaceArcDigest(
                arc.id(), arc.label(), arc.order(), arc.sourceChapters(),
                RoleplayWorkspaceTextUtils.truncate(summary.toString().trim(), 900),
                limit(chars.values(), 16),
                limit(events.values(), 14),
                limit(facts.values(), 14),
                limit(relations.values(), 10),
                limit(signals.values(), 6),
                limit(evidence.values(), 8),
                covered.stream().limit(20).toList(),
                failed.stream().limit(20).toList(),
                sourceRefs.stream().limit(20).toList(),
                (int) Math.min(Integer.MAX_VALUE, charCount));
    }

    /** 目标角色候选项与选择结果。 */
    public TargetChoice chooseTarget(List<RoleplayWorkspaceArcDigest> digests,
                                     String requested, List<String> requestedAliases) {
        Map<String, Integer> score = new LinkedHashMap<>();
        Map<String, Set<String>> aliasMap = new LinkedHashMap<>();
        List<String> ordered = new ArrayList<>();
        for (RoleplayWorkspaceArcDigest digest : digests) {
            for (var c : digest.characters()) {
                String name = c.name().trim();
                if (!StringUtils.hasText(name)) {
                    continue;
                }
                int weight = 10 + (digest.order() == 1 ? 5 : 0) + (Boolean.TRUE.equals(c.firstAppearance()) ? 5 : 0);
                score.merge(name, weight, Integer::sum);
                if (!ordered.contains(name)) {
                    ordered.add(name);
                }
                Set<String> aliases = aliasMap.computeIfAbsent(name, k -> new LinkedHashSet<>());
                if (c.aliases() != null) {
                    for (String alias : c.aliases()) {
                        if (StringUtils.hasText(alias)) {
                            aliases.add(alias.trim());
                        }
                    }
                }
            }
        }
        ordered.sort(Comparator.comparingInt((String n) -> score.getOrDefault(n, 0)).reversed());
        String chosen = ordered.isEmpty() ? null : ordered.get(0);
        String warning = null;
        boolean requestedUnmatched = false;
        if (StringUtils.hasText(requested)) {
            String match = findCharacter(ordered, aliasMap, requested, requestedAliases);
            if (match != null) {
                chosen = match;
            } else {
                requestedUnmatched = true;
                warning = "未在资料中匹配到指定角色「" + requested.trim() + "」，已自动选择「"
                        + (chosen == null ? "未识别" : chosen) + "」";
            }
        }
        return new TargetChoice(chosen, ordered.stream().limit(12).toList(), warning, requestedUnmatched);
    }

    /** 按名字/别名/用户补充别名匹配角色；支持空白/间隔号等标点归一化与包含匹配。 */
    private String findCharacter(List<String> names, Map<String, Set<String>> aliasMap,
                                 String requested, List<String> userAliases) {
        String target = normName(requested);
        Set<String> aliasSet = new LinkedHashSet<>();
        aliasSet.add(target);
        if (userAliases != null) {
            userAliases.stream().filter(StringUtils::hasText).map(this::normName).forEach(aliasSet::add);
        }
        Set<String> translitTargets = new LinkedHashSet<>();
        for (String alias : aliasSet) {
            if (alias.length() >= 2) {
                translitTargets.add(translitKey(alias));
            }
        }
        for (String name : names) {
            Set<String> candidates = new LinkedHashSet<>();
            candidates.add(normName(name));
            for (String alias : aliasMap.getOrDefault(name, Set.of())) {
                candidates.add(normName(alias));
            }
            if (candidates.stream().anyMatch(aliasSet::contains)) {
                return name;
            }
            // 包含匹配：处理“爱蜜莉雅 / 艾米莉娅·…”这类带后缀或简称差异（避免过短名字误匹配）
            for (String candidate : candidates) {
                if (candidate.length() < 2 || target.length() < 2) {
                    continue;
                }
                for (String alias : aliasSet) {
                    if (alias.length() >= 2 && (candidate.contains(alias) || alias.contains(candidate))) {
                        return name;
                    }
                }
            }
            // 译名归一匹配：模型只识别“艾米莉娅”、用户输入“爱蜜莉雅”时按常见异译字回退匹配
            if (!translitTargets.isEmpty()) {
                for (String candidate : candidates) {
                    if (candidate.length() >= 2 && translitTargets.contains(translitKey(candidate))) {
                        return name;
                    }
                }
            }
        }
        return null;
    }

    /** 生成初始 arc 的输入 JSON（限制长度）。 */
    public String digestJson(RoleplayWorkspaceArcDigest digest, int maxChars) {
        try {
            String json = objectMapper.writeValueAsString(digest);
            if (json.length() <= maxChars) {
                return json;
            }
            return RoleplayWorkspaceTextUtils.truncate(json, Math.max(1000, maxChars)) + "…";
        } catch (Exception exception) {
            throw new IllegalStateException("序列化篇章 Digest 失败", exception);
        }
    }

    /** 全量 arc 输入 JSON；超预算时逐级裁剪，保证仍是合法 JSON。 */
    public String arcsJson(List<RoleplayWorkspaceArcDigest> digests, int maxChars) {
        try {
            String full = objectMapper.writeValueAsString(digests);
            if (full.length() <= maxChars) {
                return full;
            }
            List<RoleplayWorkspaceArcDigest> compact = new ArrayList<>();
            for (RoleplayWorkspaceArcDigest d : digests) {
                compact.add(new RoleplayWorkspaceArcDigest(
                        d.id(), d.label(), d.order(), d.sourceChapters(),
                        RoleplayWorkspaceTextUtils.truncate(d.summary(), 260),
                        limit(d.characters(), 8), limit(d.events(), 6), limit(d.worldFacts(), 6),
                        limit(d.relations(), 4), List.of(), List.of(),
                        d.coveredChunks(), d.failedChunks(), d.sourceRefs(), d.charCount()));
            }
            String reduced = objectMapper.writeValueAsString(compact);
            if (reduced.length() <= maxChars) {
                return reduced;
            }
            List<RoleplayWorkspaceArcDigest> minimal = compact.stream()
                    .map(d -> new RoleplayWorkspaceArcDigest(d.id(), d.label(), d.order(),
                            d.sourceChapters(), RoleplayWorkspaceTextUtils.truncate(d.summary(), 120),
                            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                            d.coveredChunks(), d.failedChunks(), List.of(), d.charCount()))
                    .toList();
            String minimalJson = objectMapper.writeValueAsString(minimal);
            if (minimalJson.length() <= maxChars) {
                return minimalJson;
            }
            // 极端情况下按 arc 摘要截断到字符预算，保留合法 JSON 数组
            List<Map<String, Object>> tiny = new ArrayList<>();
            for (RoleplayWorkspaceArcDigest d : minimal) {
                tiny.add(Map.of("id", d.id(), "label", d.label(),
                        "summary", RoleplayWorkspaceTextUtils.truncate(d.summary(), 60)));
            }
            return objectMapper.writeValueAsString(tiny);
        } catch (Exception exception) {
            throw new IllegalStateException("序列化篇章列表失败", exception);
        }
    }

    /** chunk 唯一键。 */
    public static String key(RoleplayWorkspaceTextService.Chunk chunk) {
        return chunk.arcId() + "|" + chunk.chapterId() + "|" + chunk.chunkIndex();
    }

    private <T> List<T> limit(java.util.Collection<T> values, int max) {
        return values.stream().limit(max).toList();
    }

    private <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }

    private List<String> safeList(List<String> list) {
        if (list == null) {
            return List.of();
        }
        return list.stream().filter(StringUtils::hasText).map(String::trim).limit(10).toList();
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private String norm(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    /** 角色名归一化：去空白、间隔号与常见中英文标点，保留文字/数字。 */
    private String normName(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[\\s・·•．.\\-—_/\\\\,，。:：;；'\"“”‘’()（）\\[\\]【】]", "")
                .toLowerCase(Locale.ROOT);
    }

    /** 译名归一键：常见异译字映射到同一字，其余字符保持原样。 */
    private String translitKey(String value) {
        String normalized = normName(value);
        StringBuilder key = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            key.append(TRANSLIT_EQUIVALENTS.getOrDefault(ch, ch));
        }
        return key.toString();
    }

    /** 目标角色选择结果。 */
    public record TargetChoice(String chosen, List<String> candidates, String warning,
                               boolean requestedUnmatched) {
    }
}
