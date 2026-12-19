package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Map 聚合与目标角色选择。 */
class RoleplayWorkspaceAggregatorTest {

    private final RoleplayWorkspaceAggregator aggregator = new RoleplayWorkspaceAggregator(new ObjectMapper());

    @Test
    void shouldMergeMapPayloadsAndDeduplicateByArc() {
        RoleplayWorkspaceManifest manifest = new RoleplayWorkspaceManifest(
                "E:/tmp/corpus", "ch", "zh", false, 2, 100, 200,
                List.of(
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 100,
                                List.of("a.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter020", "第二章", 2, false, 100,
                                List.of("b.md"))),
                List.of(
                        new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                                List.of("chapter010"), 100),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter020", "第二章", 2,
                                List.of("chapter020"), 100)),
                List.of(), List.of(), List.of());
        RoleplayWorkspaceTextService.ParsedContent content = new RoleplayWorkspaceTextService.ParsedContent(
                List.of(new RoleplayWorkspaceTextService.ParsedChapter("chapter010", "第一章", 1,
                                "chapter010", false, "文本", List.of("a.md"), 100),
                        new RoleplayWorkspaceTextService.ParsedChapter("chapter020", "第二章", 2,
                                "chapter020", false, "文本", List.of("b.md"), 100)),
                "", 200, List.of());
        RoleplayWorkspaceTextService.Chunk c1 = new RoleplayWorkspaceTextService.Chunk(
                "chapter010", "chapter010", "第一章", 1, 1, 0, 0, 10, "甲");
        RoleplayWorkspaceTextService.Chunk c2 = new RoleplayWorkspaceTextService.Chunk(
                "chapter020", "chapter020", "第二章", 2, 2, 0, 0, 10, "乙");
        Map<String, RoleplayWorkspaceMapPayload> results = new LinkedHashMap<>();
        results.put(RoleplayWorkspaceAggregator.key(c1), new RoleplayWorkspaceMapPayload(
                "第一章摘要",
                List.of(new RoleplayWorkspaceMapPayload.MapCharacter("菜月昴", List.of("昴"),
                        List.of("逞强"), "刚穿越", true)),
                List.of(new RoleplayWorkspaceMapPayload.MapEvent("徽章被偷", List.of("菜月昴", "菲鲁特"),
                        "徽章被菲鲁特偷走", true)),
                List.of(new RoleplayWorkspaceMapPayload.MapWorldFact("地点", "赃物库",
                        "贫民窟的赃物库", List.of("赃物库"))),
                List.of(), List.of(), List.of()));
        results.put(RoleplayWorkspaceAggregator.key(c2), new RoleplayWorkspaceMapPayload(
                "第二章摘要",
                List.of(new RoleplayWorkspaceMapPayload.MapCharacter("菜月昴", List.of(),
                                List.of("逞强"), "认识宅邸", false),
                        new RoleplayWorkspaceMapPayload.MapCharacter("雷姆", List.of(), List.of(), "", true)),
                List.of(), List.of(), List.of(), List.of(), List.of()));

        List<RoleplayWorkspaceArcDigest> digests = aggregator.aggregate(
                manifest, content, List.of(c1, c2), results, Set.of());

        assertThat(digests).hasSize(2);
        assertThat(digests.get(0).summary()).isEqualTo("第一章摘要");
        assertThat(digests.get(0).characters()).extracting(RoleplayWorkspaceMapPayload.MapCharacter::name)
                .containsExactly("菜月昴");
        assertThat(digests.get(1).characters()).extracting(RoleplayWorkspaceMapPayload.MapCharacter::name)
                .containsExactly("菜月昴", "雷姆");
        RoleplayWorkspaceAggregator.TargetChoice auto = aggregator.chooseTarget(digests, null, null);
        assertThat(auto.chosen()).isEqualTo("菜月昴");
        assertThat(auto.candidates()).contains("雷姆");
        RoleplayWorkspaceAggregator.TargetChoice alias = aggregator.chooseTarget(digests, "雷姆", List.of());
        assertThat(alias.chosen()).isEqualTo("雷姆");
        RoleplayWorkspaceAggregator.TargetChoice missing = aggregator.chooseTarget(digests, "不存在", List.of());
        assertThat(missing.chosen()).isEqualTo("菜月昴");
        assertThat(missing.requestedUnmatched()).isTrue();
        assertThat(missing.warning()).contains("未在资料中匹配");
        assertThat(aggregator.arcsJson(digests, 100)).isNotBlank();
    }

    @Test
    void shouldMatchTargetByAliasAndNormalizedName() {
        RoleplayWorkspaceManifest manifest = new RoleplayWorkspaceManifest(
                "E:/tmp/corpus", "ch", "zh", false, 1, 100, 100,
                List.of(new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 100,
                        List.of("a.md"))),
                List.of(new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                        List.of("chapter010"), 100)),
                List.of(), List.of(), List.of());
        RoleplayWorkspaceTextService.ParsedContent content = new RoleplayWorkspaceTextService.ParsedContent(
                List.of(new RoleplayWorkspaceTextService.ParsedChapter("chapter010", "第一章", 1,
                        "chapter010", false, "文本", List.of("a.md"), 100)), "", 100, List.of());
        RoleplayWorkspaceTextService.Chunk c1 = new RoleplayWorkspaceTextService.Chunk(
                "chapter010", "chapter010", "第一章", 1, 1, 0, 0, 10, "甲");
        Map<String, RoleplayWorkspaceMapPayload> results = new LinkedHashMap<>();
        results.put(RoleplayWorkspaceAggregator.key(c1), new RoleplayWorkspaceMapPayload(
                "摘要",
                List.of(new RoleplayWorkspaceMapPayload.MapCharacter("艾米莉娅", List.of("爱蜜莉雅", "EMT"),
                        List.of(), "", true)),
                List.of(), List.of(), List.of(), List.of(), List.of()));
        List<RoleplayWorkspaceArcDigest> digests = aggregator.aggregate(
                manifest, content, List.of(c1), results, Set.of());

        RoleplayWorkspaceAggregator.TargetChoice byAlias = aggregator.chooseTarget(
                digests, "爱蜜莉雅", List.of());
        RoleplayWorkspaceAggregator.TargetChoice byNormalized = aggregator.chooseTarget(
                digests, "艾米莉娅", List.of());

        assertThat(byAlias.chosen()).isEqualTo("艾米莉娅");
        assertThat(byAlias.requestedUnmatched()).isFalse();
        assertThat(byNormalized.chosen()).isEqualTo("艾米莉娅");
        assertThat(byNormalized.requestedUnmatched()).isFalse();
    }

    @Test
    void shouldMatchCommonTransliterationVariantWithoutExplicitAlias() {
        RoleplayWorkspaceManifest manifest = new RoleplayWorkspaceManifest(
                "E:/tmp/corpus", "ch", "zh", false, 1, 100, 100,
                List.of(new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 100,
                        List.of("a.md"))),
                List.of(new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                        List.of("chapter010"), 100)),
                List.of(), List.of(), List.of());
        RoleplayWorkspaceTextService.ParsedContent content = new RoleplayWorkspaceTextService.ParsedContent(
                List.of(new RoleplayWorkspaceTextService.ParsedChapter("chapter010", "第一章", 1,
                        "chapter010", false, "文本", List.of("a.md"), 100)), "", 100, List.of());
        RoleplayWorkspaceTextService.Chunk c1 = new RoleplayWorkspaceTextService.Chunk(
                "chapter010", "chapter010", "第一章", 1, 1, 0, 0, 10, "甲");
        Map<String, RoleplayWorkspaceMapPayload> results = new LinkedHashMap<>();
        results.put(RoleplayWorkspaceAggregator.key(c1), new RoleplayWorkspaceMapPayload(
                "摘要",
                List.of(new RoleplayWorkspaceMapPayload.MapCharacter("艾米莉娅", List.of(),
                        List.of(), "", true)),
                List.of(), List.of(), List.of(), List.of(), List.of()));
        List<RoleplayWorkspaceArcDigest> digests = aggregator.aggregate(
                manifest, content, List.of(c1), results, Set.of());

        RoleplayWorkspaceAggregator.TargetChoice variant = aggregator.chooseTarget(
                digests, "爱蜜莉雅", List.of());

        assertThat(variant.chosen()).isEqualTo("艾米莉娅");
        assertThat(variant.requestedUnmatched()).isFalse();
        assertThat(variant.warning()).isNull();
    }
}
