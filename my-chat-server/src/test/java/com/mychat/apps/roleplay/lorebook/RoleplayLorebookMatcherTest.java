package com.mychat.apps.roleplay.lorebook;

import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 世界书关键词匹配：优先级、位置、4 条/3000 字上限与不命中。 */
class RoleplayLorebookMatcherTest {

    private RoleplayLorebookService service;
    private RoleplayLorebookMatcher matcher;

    @BeforeEach
    void setUp() {
        service = mock(RoleplayLorebookService.class);
        matcher = new RoleplayLorebookMatcher(service);
    }

    /** 任一关键词命中，按优先级降序并按位置分组。 */
    @Test
    void shouldMatchByKeysAndSplitByPosition() {
        RoleplayLorebookEntryVO afterHigh = entry("e1", List.of("月刃"), "高优先-after", 300, "AFTER_ROLE");
        RoleplayLorebookEntryVO before = entry("e2", List.of("黑潮"), "角色前", 200, "BEFORE_ROLE");
        RoleplayLorebookEntryVO afterLow = entry("e3", List.of("银月"), "低优先-after", 100, "AFTER_ROLE");
        when(service.listEnabled("c1", "ALL")).thenReturn(List.of(afterHigh, before, afterLow));

        RoleplayLorebookMatchResult result = matcher.match("c1", "ALL", "月刃和黑潮还有银月");

        assertThat(result.before()).extracting(RoleplayLorebookEntryVO::id).containsExactly("e2");
        assertThat(result.after()).extracting(RoleplayLorebookEntryVO::id)
                .containsExactly("e1", "e3");
    }

    /** 最多 4 条。 */
    @Test
    void shouldCapAtFourEntries() {
        List<RoleplayLorebookEntryVO> entries = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            entries.add(entry("e" + i, List.of("月刃"), "内容" + i, 300 - i, "AFTER_ROLE"));
        }
        when(service.listEnabled("c1", "ALL")).thenReturn(entries);

        RoleplayLorebookMatchResult result = matcher.match("c1", "ALL", "月刃");

        assertThat(result.all()).hasSize(4);
        assertThat(result.all()).extracting(RoleplayLorebookEntryVO::id)
                .containsExactly("e0", "e1", "e2", "e3");
    }

    /** 总内容 ≤3000 字，超出上限的条目跳过。 */
    @Test
    void shouldRespectTotalCharsBudget() {
        RoleplayLorebookEntryVO big1 = entry("e1", List.of("月刃"), "a".repeat(2000), 300, "AFTER_ROLE");
        RoleplayLorebookEntryVO big2 = entry("e2", List.of("月刃"), "b".repeat(2000), 200, "AFTER_ROLE");
        when(service.listEnabled("c1", "ALL")).thenReturn(List.of(big1, big2));

        RoleplayLorebookMatchResult result = matcher.match("c1", "ALL", "月刃");

        assertThat(result.all()).extracting(RoleplayLorebookEntryVO::id).containsExactly("e1");
    }

    /** 未命中/空文本返回空。 */
    @Test
    void shouldReturnEmptyWhenNoMatch() {
        when(service.listEnabled("c1", "ALL")).thenReturn(List.of(
                entry("e1", List.of("月刃"), "内容", 100, "AFTER_ROLE")));

        assertThat(matcher.match("c1", "ALL", "今天天气不错").isEmpty()).isTrue();
        assertThat(matcher.match("c1", "ALL", "").isEmpty()).isTrue();
    }

    /** 大小写/空白归一后匹配。 */
    @Test
    void shouldMatchCaseInsensitively() {
        when(service.listEnabled("c1", "ALL")).thenReturn(List.of(
                entry("e1", List.of("Moon Blade"), "内容", 100, "AFTER_ROLE")));

        assertThat(matcher.match("c1", "ALL", "moon   blade").all()).hasSize(1);
    }

    /** 生效篇章原样传给启用条目查询；ALL 只返回通用条目。 */
    @Test
    void shouldPassEffectiveArcToListEnabled() {
        RoleplayLorebookEntryVO arc1 = new RoleplayLorebookEntryVO(
                "e1", "c1", List.of("徽章"), "第一章设定", 200, "AFTER_ROLE", true, "chapter010", null, null);
        when(service.listEnabled("c1", "chapter010")).thenReturn(List.of(arc1));

        RoleplayLorebookMatchResult result = matcher.match("c1", "chapter010", "徽章在哪？");

        assertThat(result.all()).extracting(RoleplayLorebookEntryVO::id).containsExactly("e1");
        org.mockito.Mockito.verify(service).listEnabled("c1", "chapter010");
    }

    /** 条目构造。 */
    private RoleplayLorebookEntryVO entry(String id, List<String> keys, String content,
                                          int priority, String position) {
        return new RoleplayLorebookEntryVO(id, "c1", keys, content, priority, position, true, null, null);
    }
}
