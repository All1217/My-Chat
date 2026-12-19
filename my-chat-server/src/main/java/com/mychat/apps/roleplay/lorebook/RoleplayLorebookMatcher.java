package com.mychat.apps.roleplay.lorebook;

import com.mychat.apps.roleplay.arc.RoleplayArcRules;
import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 世界书关键词匹配：按优先级取最多 4 条、总内容 ≤3000 字，按位置分组。 */
@Component
public class RoleplayLorebookMatcher {

    /** 单轮最多注入条目数。 */
    static final int MAX_ENTRIES = 4;
    /** 单轮注入内容总字数上限。 */
    static final int MAX_TOTAL_CHARS = 3000;

    private final RoleplayLorebookService lorebookService;

    /** 注入世界书服务。 */
    public RoleplayLorebookMatcher(RoleplayLorebookService lorebookService) {
        this.lorebookService = lorebookService;
    }

    /** 兼容旧调用：等效通用篇章 ALL。 */
    public RoleplayLorebookMatchResult match(String characterId, String scanText) {
        return match(characterId, RoleplayArcRules.ALL, scanText);
    }

    /**
     * 在扫描文本（当前用户输入）中匹配启用条目；只取生效篇章 + ALL 的条目，
     * 命中即按优先级取用，超出上限跳过。
     */
    public RoleplayLorebookMatchResult match(String characterId, String effectiveArc, String scanText) {
        if (!StringUtils.hasText(characterId) || !StringUtils.hasText(scanText)) {
            return RoleplayLorebookMatchResult.empty();
        }
        List<RoleplayLorebookEntryVO> entries =
                lorebookService.listEnabled(characterId, RoleplayArcRules.normalize(effectiveArc));
        if (entries == null || entries.isEmpty()) {
            return RoleplayLorebookMatchResult.empty();
        }
        String scan = normalize(scanText);
        List<RoleplayLorebookEntryVO> before = new ArrayList<>();
        List<RoleplayLorebookEntryVO> after = new ArrayList<>();
        int count = 0;
        int totalChars = 0;
        for (RoleplayLorebookEntryVO entry : entries) {
            if (count >= MAX_ENTRIES) {
                break;
            }
            if (!matches(entry, scan)) {
                continue;
            }
            int chars = entry.content() == null ? 0 : entry.content().length();
            if (totalChars + chars > MAX_TOTAL_CHARS) {
                continue;
            }
            if (RoleplayLorebookService.POSITION_BEFORE.equals(entry.position())) {
                before.add(entry);
            } else {
                after.add(entry);
            }
            count++;
            totalChars += chars;
        }
        return new RoleplayLorebookMatchResult(List.copyOf(before), List.copyOf(after));
    }

    /** 任一关键词（归一化后）出现在扫描文本中即命中。 */
    private boolean matches(RoleplayLorebookEntryVO entry, String normalizedScan) {
        if (entry.keys() == null) {
            return false;
        }
        for (String key : entry.keys()) {
            String normalizedKey = normalize(key);
            if (!normalizedKey.isEmpty() && normalizedScan.contains(normalizedKey)) {
                return true;
            }
        }
        return false;
    }

    /** 小写 + 去空白；中英文都按子串匹配。 */
    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
