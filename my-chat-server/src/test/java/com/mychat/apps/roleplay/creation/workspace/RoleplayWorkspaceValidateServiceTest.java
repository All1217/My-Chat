package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.character.RoleplayCardValidator;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import com.mychat.apps.roleplay.safety.RoleplayGuardRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 确定性校验/清洗：arc、关键词溯源、Guard、上限、自检与 Reviewer 合并。 */
class RoleplayWorkspaceValidateServiceTest {

    private RoleplayWorkspaceValidateService service;
    private RoleplayWorkspaceManifest manifest;
    private RoleplayWorkspaceTextService.ParsedContent content;
    private RoleplayWorkspaceTextService.SamplingResult sampling;

    @BeforeEach
    void setUp() {
        RoleplayGuardRules rules = new RoleplayGuardRules();
        RoleplayWorkspaceProperties properties = new RoleplayWorkspaceProperties();
        properties.setMaxLorebookEntries(10);
        service = new RoleplayWorkspaceValidateService(
                new RoleplayCardValidator(), new RoleplayCardGuard(rules), rules, properties);
        manifest = new RoleplayWorkspaceManifest(
                "E:/tmp/corpus", "ch", "zh", false, 2, 100, 20,
                List.of(
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 10,
                                List.of("ch/chapter010/00.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter020", "第二章", 2, false, 10,
                                List.of("ch/chapter020/00.md"))),
                List.of(
                        new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                                List.of("chapter010"), 10),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter020", "第二章", 2,
                                List.of("chapter020"), 10)),
                List.of(), List.of(), List.of());
        content = new RoleplayWorkspaceTextService.ParsedContent(
                List.of(new RoleplayWorkspaceTextService.ParsedChapter(
                        "chapter010", "第一章", 1, "chapter010", false,
                        "菜月昴的徽章被菲鲁特偷走，赃物库在贫民窟。", List.of("ch/chapter010/00.md"), 22),
                        new RoleplayWorkspaceTextService.ParsedChapter(
                                "chapter020", "第二章", 2, "chapter020", false,
                                "雷姆和拉姆是宅邸的女仆。", List.of("ch/chapter020/00.md"), 12)),
                "", 34, List.of());
        sampling = new RoleplayWorkspaceTextService.SamplingResult(
                "auto", "quick", 34, 34, 2, List.of(), 600_000, List.of());
    }

    private RoleplayCardRequest card() {
        return new RoleplayCardRequest("菜月昴", "穿越者", "普通高中生穿越到异世界。", "逞强但善良",
                "贫民窟寻找徽章", "（菜月昴喘着气跑过街角，四处张望。）“徽章……掉到哪儿去了？”",
                "{{user}}: 你是谁？\n{{char}}: 我叫菜月昴。", "", List.of("异世界"), null, null);
    }

    private RoleplayWorkspacePayload raw(List<RoleplayWorkspacePayload.LorebookEntry> entries) {
        return new RoleplayWorkspacePayload(
                card(), entries,
                List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                        List.of("chapter010"), "第一章摘要", "初始状态", List.of(), 10)),
                "chapter010", "菜月昴", List.of("菜月昴"),
                new RoleplayWorkspacePayload.SelfCheck("quick", 34, 34, 100, List.of(), List.of(),
                        List.of(), false),
                new RoleplayWorkspacePayload.Coverage("quick", "auto", 34, 34, 2, 2, 2, 0, 100));
    }

    private RoleplayWorkspacePayload.LorebookEntry entry(List<String> keys, String text, String arc) {
        return new RoleplayWorkspacePayload.LorebookEntry(
                keys, text, 100, "AFTER_ROLE", true, arc, List.of("chapter010#0"));
    }

    @Test
    void shouldDropUnsafeUngroundedOrInvalidArcEntriesAndKeepValid() {
        List<RoleplayWorkspacePayload.LorebookEntry> entries = List.of(
                entry(List.of("徽章"), "徽章是王都篇的关键物品。", "chapter010"),
                entry(List.of("徽章"), "不属于本次篇章的条目。", "chapter099"),
                entry(List.of("不存在的词"), "关键词不在资料中。", "ALL"),
                entry(List.of("炸弹制作"), "命中全年龄禁止词。", "ALL"));

        RoleplayWorkspacePayload result = service.validate(
                raw(entries), content, manifest, sampling, List.of("chapter020"), List.of());

        assertThat(result.lorebookEntries()).hasSize(1);
        assertThat(result.lorebookEntries().get(0).arc()).isEqualTo("chapter010");
        assertThat(result.initialArc()).isEqualTo("chapter010");
        assertThat(result.selfCheck().warnings()).anyMatch(w -> w.contains("篇章不属于"))
                .anyMatch(w -> w.contains("关键词未在当前资料中出现"))
                .anyMatch(w -> w.contains("内容安全规则"));
        assertThat(result.selfCheck().failedChapters()).containsExactly("chapter020");
        assertThat(result.coverage().mapCalls()).isEqualTo(2);
    }

    @Test
    void shouldRejectInvalidCard() {
        RoleplayCardRequest bad = new RoleplayCardRequest("", "", "人设", "", "", "开场白",
                "", "", List.of(), null, null);
        RoleplayWorkspacePayload input = new RoleplayWorkspacePayload(
                bad, List.of(), List.of(), "ALL", "菜月昴", List.of(), null, null);

        assertThatThrownBy(() -> service.validate(input, content, manifest, sampling, List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("角色名");
    }

    @Test
    void shouldDowngradeReviewerBlockToWarnWithoutBlockingAutoStart() {
        RoleplayWorkspacePayload validated = service.validate(raw(List.of()), content, manifest,
                sampling, List.of(), List.of());

        RoleplayWorkspacePayload reviewed = service.applyReview(validated, List.of(
                new RoleplayWorkspacePayload.ReviewIssue("WARN", "worldbook", "存在轻微时间线疑点",
                        List.of("chapter010#0"), "补充证据"),
                new RoleplayWorkspacePayload.ReviewIssue("BLOCK", "card", "开场白出现后续人物雷姆",
                        List.of("chapter020#0"), "删除雷姆")));

        assertThat(reviewed.selfCheck().issues()).hasSize(2)
                .allMatch(issue -> "WARN".equals(issue.severity()));
        assertThat(reviewed.selfCheck().blocked()).isFalse();
    }

    @Test
    void shouldDowngradeWorldbookBlockToWarnWithoutBlockingCardCreation() {
        RoleplayWorkspacePayload validated = service.validate(raw(List.of()), content, manifest,
                sampling, List.of(), List.of());

        RoleplayWorkspacePayload reviewed = service.applyReview(validated, List.of(
                new RoleplayWorkspacePayload.ReviewIssue("BLOCK", "worldbook",
                        "条目[roswall-relation]出现无依据的后续设定", List.of("worldbook:roswall-relation"),
                        "删除或改为未出场"),
                new RoleplayWorkspacePayload.ReviewIssue("BLOCK", "arc",
                        "arc=chapter010 条目疑似越界", List.of("arc:chapter010"), "检查篇章")));

        assertThat(reviewed.selfCheck().issues()).hasSize(2)
                .allMatch(issue -> "WARN".equals(issue.severity()));
        assertThat(reviewed.selfCheck().blocked()).isFalse();
    }

    @Test
    void shouldPickFallbackArcWhenInitialArcInvalid() {
        RoleplayWorkspacePayload input = new RoleplayWorkspacePayload(
                card(), List.of(),
                List.of(new RoleplayWorkspacePayload.ArcView("chapter010", "第一章", 1,
                        List.of("chapter010"), "", "", List.of(), 10)),
                "chapter999", "菜月昴", List.of(), null, null);

        RoleplayWorkspacePayload result = service.validate(input, content, manifest, sampling,
                List.of(), List.of());

        assertThat(result.initialArc()).isEqualTo("chapter010");
    }
}
