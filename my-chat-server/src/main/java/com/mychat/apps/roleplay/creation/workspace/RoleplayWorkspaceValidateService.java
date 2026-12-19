package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.character.RoleplayCardValidator;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.safety.GuardVerdict;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 确定性校验/清洗：角色卡、世界书、arc、来源引用与自检报告组装。 */
@Service
public class RoleplayWorkspaceValidateService {

    private static final int MAX_KEYS = 20;
    private static final int MAX_KEY_CHARS = 40;
    private static final int MAX_CONTENT_CHARS = 2000;
    private static final int MAX_REF = 10;

    private final RoleplayCardValidator cardValidator;
    private final RoleplayCardGuard cardGuard;
    private final RoleplayGuardRules guardRules;
    private final RoleplayWorkspaceProperties properties;

    /** 注入现有角色卡校验/Guard、世界书 Guard 与配置。 */
    public RoleplayWorkspaceValidateService(RoleplayCardValidator cardValidator,
                                            RoleplayCardGuard cardGuard,
                                            RoleplayGuardRules guardRules,
                                            RoleplayWorkspaceProperties properties) {
        this.cardValidator = cardValidator;
        this.cardGuard = cardGuard;
        this.guardRules = guardRules;
        this.properties = properties;
    }

    /** 硬校验 + 世界书清洗 + 自检报告组装；角色卡非法直接抛异常。 */
    public RoleplayWorkspacePayload validate(
            RoleplayWorkspacePayload raw,
            RoleplayWorkspaceTextService.ParsedContent content,
            RoleplayWorkspaceManifest manifest,
            RoleplayWorkspaceTextService.SamplingResult sampling,
            List<String> failedChapters,
            List<String> baseWarnings) {
        if (raw == null || raw.card() == null) {
            throw new IllegalArgumentException("模型未返回角色卡");
        }
        cardValidator.validate(raw.card());
        cardGuard.check(raw.card());

        List<String> warnings = new ArrayList<>();
        if (baseWarnings != null) {
            warnings.addAll(baseWarnings);
        }
        if (content.warnings() != null) {
            warnings.addAll(content.warnings());
        }
        if (sampling.warnings() != null) {
            warnings.addAll(sampling.warnings());
        }
        Set<String> allowedArcs = new LinkedHashSet<>();
        allowedArcs.add(RoleplayArcRules.ALL);
        if (manifest.arcs() != null) {
            for (var arc : manifest.arcs()) {
                allowedArcs.add(arc.id());
            }
        }
        Set<String> validRefPrefixes = new LinkedHashSet<>(allowedArcs);
        if (manifest.chapters() != null) {
            for (var chapter : manifest.chapters()) {
                validRefPrefixes.add(chapter.id());
            }
        }
        StringBuilder fullText = new StringBuilder();
        for (var chapter : content.chapters()) {
            fullText.append(chapter.text()).append('\n');
        }
        if (StringUtils.hasText(content.notesText())) {
            fullText.append(content.notesText());
        }
        String lowerText = fullText.toString().toLowerCase(Locale.ROOT);

        // 1. 世界书：清洗字段、丢弃非法 arc / 无来源关键词 / Guard 命中项，超上限截断
        int maxEntries = Math.max(1, properties.getMaxLorebookEntries());
        List<RoleplayWorkspacePayload.LorebookEntry> entries = new ArrayList<>();
        for (var rawEntry : raw.lorebookEntries() == null
                ? List.<RoleplayWorkspacePayload.LorebookEntry>of() : raw.lorebookEntries()) {
            if (rawEntry == null) {
                continue;
            }
            List<String> keys = cleanKeys(rawEntry.keys());
            String contentText = trim(rawEntry.content(), MAX_CONTENT_CHARS);
            if (keys.isEmpty() || !StringUtils.hasText(contentText)) {
                continue;
            }
            String arc = RoleplayArcRules.normalize(rawEntry.arc());
            try {
                arc = RoleplayArcRules.validate(arc);
            } catch (Exception exception) {
                warnings.add("丢弃世界书条目：篇章标识非法（" + rawEntry.arc() + "）");
                continue;
            }
            if (!allowedArcs.contains(arc)) {
                warnings.add("丢弃世界书条目：篇章不属于本次生成 arc（" + arc + "）");
                continue;
            }
            GuardVerdict verdict = guardRules.checkKnowledge(String.join(" ", keys) + "\n" + contentText);
            if (!verdict.allowed()) {
                warnings.add("丢弃世界书条目：命中内容安全规则（" + verdict.message() + "）");
                continue;
            }
            if (!grounded(keys, lowerText)) {
                warnings.add("丢弃世界书条目：关键词未在当前资料中出现（" + String.join("/", keys) + "）");
                continue;
            }
            List<String> refs = cleanRefs(rawEntry.sourceRefs(), validRefPrefixes);
            int priority = rawEntry.priority() == null ? 100 : Math.max(0, Math.min(1000, rawEntry.priority()));
            String position = "BEFORE_ROLE".equals(rawEntry.position()) ? "BEFORE_ROLE" : "AFTER_ROLE";
            boolean enabled = rawEntry.enabled() == null || rawEntry.enabled();
            if (entries.size() >= maxEntries) {
                warnings.add("世界书条目超过上限 " + maxEntries + "，已截断后续条目");
                break;
            }
            entries.add(new RoleplayWorkspacePayload.LorebookEntry(
                    keys, contentText, priority, position, enabled, arc, refs));
        }

        // 2. arc 视图补全并校验初始 arc
        List<RoleplayWorkspacePayload.ArcView> arcs = raw.arcs() == null || raw.arcs().isEmpty()
                ? fallbackArcs(manifest) : raw.arcs();
        String initialArc = StringUtils.hasText(raw.initialArc()) ? raw.initialArc().trim() : arcs.get(0).id();
        if (!allowedArcs.contains(initialArc)) {
            initialArc = arcs.get(0).id();
        }

        // 3. 自检报告/覆盖率
        List<String> uniqueWarnings = new ArrayList<>(new LinkedHashSet<>(warnings));
        List<RoleplayWorkspacePayload.ReviewIssue> issues = raw.selfCheck() == null
                || raw.selfCheck().issues() == null ? List.of() : raw.selfCheck().issues();
        boolean blocked = raw.selfCheck() != null && raw.selfCheck().blocked();
        double percent = sampling.totalChars() == 0 ? 0
                : Math.round(sampling.sampledChars() * 10000.0 / sampling.totalChars()) / 100.0;
        RoleplayWorkspacePayload.SelfCheck selfCheck = new RoleplayWorkspacePayload.SelfCheck(
                sampling.effectiveDepth(), sampling.totalChars(), sampling.sampledChars(), percent,
                failedChapters == null ? List.of() : failedChapters, uniqueWarnings, issues, blocked);
        RoleplayWorkspacePayload.Coverage coverage = new RoleplayWorkspacePayload.Coverage(
                sampling.effectiveDepth(), sampling.requestedDepth(), sampling.totalChars(),
                sampling.sampledChars(), raw.coverage() == null ? 0 : raw.coverage().mapCalls(),
                sampling.totalChunks(), sampling.chunks().size(),
                failedChapters == null ? 0 : failedChapters.size(), percent);
        return new RoleplayWorkspacePayload(
                raw.card(), entries, arcs, initialArc, raw.targetCharacter(),
                raw.targetCandidates() == null ? List.of() : raw.targetCandidates(),
                selfCheck, coverage);
    }

    /** 合并 Reviewer 问题；仅角色卡 BLOCK 标记 blocked（前端不自动开聊），世界书/arc 的 BLOCK 自动降级为 WARN。 */
    public RoleplayWorkspacePayload applyReview(RoleplayWorkspacePayload draft,
                                                List<RoleplayWorkspacePayload.ReviewIssue> issues) {
        List<RoleplayWorkspacePayload.ReviewIssue> clean = new ArrayList<>();
        if (issues != null) {
            for (var issue : issues) {
                if (issue == null || !StringUtils.hasText(issue.message()) || clean.size() >= 40) {
                    continue;
                }
                String severity = "BLOCK".equalsIgnoreCase(issue.severity()) ? "BLOCK" : "WARN";
                String target = trim(issue.target(), 80);
                // 仅角色卡本身的硬性问题阻断自动开聊；世界书/arc 问题降级为 WARN，由用户预览决定是否修改
                if ("BLOCK".equals(severity) && !isCardTarget(target)) {
                    severity = "WARN";
                }
                clean.add(new RoleplayWorkspacePayload.ReviewIssue(
                        severity, target, trim(issue.message(), 500),
                        issue.evidenceRefs() == null ? List.of()
                                : issue.evidenceRefs().stream().filter(StringUtils::hasText).limit(10).toList(),
                        trim(issue.suggestion(), 400)));
            }
        }
        boolean blocked = clean.stream().anyMatch(i -> "BLOCK".equals(i.severity()) && isCardTarget(i.target()));
        RoleplayWorkspacePayload.SelfCheck old = draft.selfCheck();
        RoleplayWorkspacePayload.SelfCheck selfCheck = old == null
                ? new RoleplayWorkspacePayload.SelfCheck("", 0, 0, 0, List.of(), List.of(), clean, blocked)
                : new RoleplayWorkspacePayload.SelfCheck(old.mode(), old.totalChars(), old.sampledChars(),
                old.coveragePercent(), old.failedChapters(), old.warnings(), clean, blocked);
        return new RoleplayWorkspacePayload(draft.card(), draft.lorebookEntries(), draft.arcs(),
                draft.initialArc(), draft.targetCharacter(), draft.targetCandidates(), selfCheck,
                draft.coverage());
    }

    /** 审核问题是否针对角色卡本身。 */
    private boolean isCardTarget(String target) {
        if (target == null) {
            return false;
        }
        String normalized = target.trim().toLowerCase(java.util.Locale.ROOT);
        return normalized.startsWith("card") || normalized.contains("角色卡");
    }

    /** 仅保留合法且无重复的关键词。 */
    private List<String> cleanKeys(List<String> rawKeys) {
        if (rawKeys == null) {
            return List.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (String raw : rawKeys) {
            if (keys.size() >= MAX_KEYS) {
                break;
            }
            if (!StringUtils.hasText(raw)) {
                continue;
            }
            String key = raw.trim();
            if (key.length() <= MAX_KEY_CHARS && keys.add(key)) {
                continue;
            }
        }
        return List.copyOf(keys);
    }

    /** 至少一个关键词在全文出现（大小写不敏感）。 */
    private boolean grounded(List<String> keys, String lowerText) {
        if (lowerText.isEmpty()) {
            return true;
        }
        for (String key : keys) {
            String needle = key.toLowerCase(Locale.ROOT);
            if (!needle.isEmpty() && lowerText.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /** 过滤来源引用：前缀必须为已知 arc 或章节。 */
    private List<String> cleanRefs(List<String> refs, Set<String> validPrefixes) {
        if (refs == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String ref : refs) {
            if (!StringUtils.hasText(ref) || out.size() >= MAX_REF) {
                continue;
            }
            String value = ref.trim();
            String prefix = value.contains("#") ? value.substring(0, value.indexOf('#')) : value;
            if (validPrefixes.contains(prefix) || validPrefixes.contains(value)) {
                out.add(value);
            }
        }
        return out;
    }

    private List<RoleplayWorkspacePayload.ArcView> fallbackArcs(RoleplayWorkspaceManifest manifest) {
        List<RoleplayWorkspacePayload.ArcView> arcs = new ArrayList<>();
        if (manifest.arcs() == null) {
            return arcs;
        }
        for (var arc : manifest.arcs()) {
            arcs.add(new RoleplayWorkspacePayload.ArcView(arc.id(), arc.label(), arc.order(),
                    arc.sourceChapters(), "", "", List.of(), (int) Math.min(Integer.MAX_VALUE, arc.charCount())));
        }
        return arcs;
    }

    private String trim(String value, int max) {
        return RoleplayWorkspaceTextUtils.truncate(value == null ? "" : value.trim(), max);
    }
}
