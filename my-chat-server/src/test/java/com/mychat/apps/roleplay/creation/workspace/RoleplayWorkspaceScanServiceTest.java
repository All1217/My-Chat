package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.config.IngestProperties;
import com.mychat.utils.WorkspaceUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** W1 最小工作区：语言集合、章节/IF、忽略与重复、自然排序与路径安全。 */
class RoleplayWorkspaceScanServiceTest {

    @TempDir
    Path tempDir;

    private RoleplayWorkspaceScanService service;

    @BeforeEach
    void setUp() {
        RoleplayWorkspaceProperties properties = new RoleplayWorkspaceProperties();
        properties.setMaxArcs(16);
        service = new RoleplayWorkspaceScanService(properties, new IngestProperties(), new WorkspaceUtil());
    }

    /** 构造一个小型中文/日文混合资料目录。 */
    private Path prepareCorpus() throws Exception {
        Path root = tempDir.resolve("corpus");
        write(root.resolve("mdbook/src/markdown/ch/chapter010/00.md"),
                "菜月昴在贫民窟遇到了菲鲁特，徽章被偷了。");
        write(root.resolve("mdbook/src/markdown/ch/chapter010/01.md"),
                "菜月昴在贫民窟遇到了菲鲁特，徽章被偷了。"); // 重复内容
        write(root.resolve("mdbook/src/markdown/ch/chapter010/02.md"),
                "罗姆爷在赃物库等着他们。");
        write(root.resolve("mdbook/src/markdown/ch/chapter020/00.md"),
                "罗兹瓦尔宅邸的双胞胎女仆是雷姆和拉姆。");
        write(root.resolve("mdbook/src/markdown/ch/chapter999/00.md"),
                "这是 IF 外传的剧情，不应进入主线。");
        write(root.resolve("mdbook/src/markdown/jp/chapter010/00.md"),
                "これは日本語の物語です。彼は走った。そして、彼女は笑った。");
        write(root.resolve("mdbook/src/markdown/character.md"), "角色介绍：菜月昴、菲鲁特。");
        write(root.resolve("mdbook/book/chapter010/00.html"), "<html>构建产物</html>");
        write(root.resolve("py/downloads/chapter010/00.md"), "下载缓存正文");
        write(root.resolve("mdbook/src/markdown/ch/res/cover.png"), "not-an-image");
        write(root.resolve("epub/novel.epub"), "epub bytes");
        return root;
    }

    private void write(Path path, String text) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    @Test
    void shouldSelectChineseCollectionAndIgnoreNoise() throws Exception {
        Path root = prepareCorpus();

        RoleplayWorkspaceScanVO scan = service.scan(root.toString(), null, false);

        assertThat(scan.selectedCollectionId()).isEqualTo("mdbook/src/markdown/ch");
        assertThat(scan.collections()).anyMatch(c -> c.id().equals("mdbook/src/markdown/jp")
                && "ja".equals(c.language()));
        assertThat(scan.chapters()).extracting(RoleplayWorkspaceScanVO.ChapterInfo::id)
                .containsExactly("chapter010", "chapter020");
        assertThat(scan.chapters()).allMatch(c -> !c.extra());
        assertThat(scan.chapters().get(0).fileCount()).isEqualTo(2); // 重复文件被去重
        assertThat(scan.stats().selectedChars()).isGreaterThan(0);
        assertThat(scan.stats().ignoredFiles()).isGreaterThanOrEqualTo(6);
        assertThat(scan.ignored()).extracting(RoleplayWorkspaceScanVO.IgnoredGroup::reason)
                .anyMatch(r -> r.contains("book"))
                .anyMatch(r -> r.contains("downloads"))
                .anyMatch(r -> r.contains("IF/外传"))
                .anyMatch(r -> r.contains("未选集合"))
                .anyMatch(r -> r.contains("不支持的类型"));
        assertThat(scan.ignored()).extracting(RoleplayWorkspaceScanVO.IgnoredGroup::reason)
                .anyMatch(r -> r.contains("重复内容"));

        RoleplayWorkspaceManifest manifest = service.buildManifest(root.toString(), null, false);
        assertThat(manifest.chapters()).hasSize(2);
        assertThat(manifest.arcs()).extracting(RoleplayWorkspaceManifest.ManifestArc::id)
                .containsExactly("chapter010", "chapter020");
        assertThat(manifest.supplementaryFiles()).anyMatch(f -> f.endsWith("character.md"));
    }

    @Test
    void shouldIncludeExtrasOnlyWhenRequested() throws Exception {
        Path root = prepareCorpus();

        RoleplayWorkspaceScanVO withExtras = service.scan(root.toString(), null, true);

        assertThat(withExtras.chapters()).extracting(RoleplayWorkspaceScanVO.ChapterInfo::id)
                .containsExactly("chapter010", "chapter020", "chapter999");
        assertThat(withExtras.chapters().get(2).extra()).isTrue();
    }

    @Test
    void shouldRespectExplicitCollectionSelection() throws Exception {
        Path root = prepareCorpus();

        RoleplayWorkspaceScanVO scan = service.scan(
                root.toString(), "mdbook/src/markdown/jp", false);

        assertThat(scan.selectedCollectionId()).isEqualTo("mdbook/src/markdown/jp");
        assertThat(scan.collections()).anyMatch(c -> c.id().equals("mdbook/src/markdown/jp"));
        assertThat(scan.chapters()).extracting(RoleplayWorkspaceScanVO.ChapterInfo::id)
                .containsExactly("chapter010");
    }

    @Test
    void shouldRejectMissingOrEmptyDirectory() throws Exception {
        assertThatThrownBy(() -> service.scan(tempDir.resolve("missing").toString(), null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("目录不存在");

        Path empty = tempDir.resolve("empty");
        Files.createDirectories(empty);
        assertThatThrownBy(() -> service.scan(empty.toString(), null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("没有可用的文本资料");
    }
}
