package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.document.DocumentProcessingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 文本服务：解析、切块、确定性采样与派生 arc 文档。 */
class RoleplayWorkspaceTextServiceTest {

    @TempDir
    Path tempDir;

    private RoleplayWorkspaceTextService service;
    private RoleplayWorkspaceProperties properties;

    @BeforeEach
    void setUp() {
        DocumentProcessingService documentProcessingService = Mockito.mock(DocumentProcessingService.class);
        properties = new RoleplayWorkspaceProperties();
        properties.setChunkChars(1000);
        properties.setQuickSampleChars(2600);
        properties.setInitialArcMaxChars(1400);
        properties.setStandardSampleChars(5000);
        service = new RoleplayWorkspaceTextService(documentProcessingService, properties);
    }

    private void write(Path path, String text) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    private RoleplayWorkspaceManifest manifest() throws Exception {
        Path root = tempDir.resolve("src");
        write(root.resolve("ch/chapter010/00.md"), "甲".repeat(900));
        write(root.resolve("ch/chapter020/00.md"), "乙".repeat(1200));
        write(root.resolve("ch/chapter030/00.md"), "丙".repeat(1200));
        write(root.resolve("character.md"), "角色补充资料");
        return new RoleplayWorkspaceManifest(
                root.toString(), "ch", "zh", false, 4, 4000, 3300,
                List.of(
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter010", "第一章", 1, false, 900,
                                List.of("ch/chapter010/00.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter020", "第二章", 2, false, 1200,
                                List.of("ch/chapter020/00.md")),
                        new RoleplayWorkspaceManifest.ManifestChapter("chapter030", "第三章", 3, false, 1200,
                                List.of("ch/chapter030/00.md"))),
                List.of(
                        new RoleplayWorkspaceManifest.ManifestArc("chapter010", "第一章", 1,
                                List.of("chapter010"), 900),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter020", "第二章", 2,
                                List.of("chapter020"), 1200),
                        new RoleplayWorkspaceManifest.ManifestArc("chapter030", "第三章", 3,
                                List.of("chapter030"), 1200)),
                List.of("character.md"), List.of(), List.of());
    }

    @Test
    void shouldParseChaptersAndNotes() throws Exception {
        RoleplayWorkspaceManifest manifest = manifest();

        RoleplayWorkspaceTextService.ParsedContent content = service.parse(manifest);

        assertThat(content.chapters()).hasSize(3);
        assertThat(content.chapters().get(0).arcId()).isEqualTo("chapter010");
        assertThat(content.chapters().get(0).text()).contains("## ch/chapter010/00.md");
        assertThat(content.notesText()).contains("角色补充资料");
        assertThat(content.totalChars()).isGreaterThan(3000);
        assertThat(service.arcText(manifest, content, "chapter020")).contains("乙");
        assertThat(service.arcText(manifest, content, "chapter020")).doesNotContain("甲");
    }

    @Test
    void shouldSampleInitialArcFirstAndCoverOtherArcs() throws Exception {
        RoleplayWorkspaceManifest manifest = manifest();
        RoleplayWorkspaceTextService.ParsedContent content = service.parse(manifest);

        RoleplayWorkspaceTextService.SamplingResult sampling = service.sample(manifest, content, "quick");

        assertThat(sampling.effectiveDepth()).isEqualTo("quick");
        assertThat(sampling.chunks()).extracting(RoleplayWorkspaceTextService.Chunk::arcId)
                .contains("chapter010", "chapter020", "chapter030");
        assertThat(sampling.chunks()).anyMatch(c -> c.chapterId().equals("chapter010"));
        assertThat(sampling.sampledChars()).isLessThan(content.totalChars());
        assertThat(sampling.warnings()).anyMatch(w -> w.contains("高效采样"));
        // 初始 arc 优先：第一章应被完整选中
        assertThat(sampling.chunks().stream().filter(c -> c.chapterId().equals("chapter010"))
                .mapToLong(c -> c.text().length()).sum()).isGreaterThanOrEqualTo(900);
    }

    @Test
    void shouldUseAllChunksWhenTotalWithinBudget() throws Exception {
        RoleplayWorkspaceManifest manifest = manifest();
        RoleplayWorkspaceTextService.ParsedContent content = service.parse(manifest);
        RoleplayWorkspaceTextService.SamplingResult sampling = service.sample(manifest, content, "standard");

        assertThat(sampling.effectiveDepth()).isEqualTo("standard");
        assertThat(sampling.chunks()).hasSize(sampling.totalChunks());
        assertThat(sampling.sampledChars()).isEqualTo(content.totalChars());
    }
}
