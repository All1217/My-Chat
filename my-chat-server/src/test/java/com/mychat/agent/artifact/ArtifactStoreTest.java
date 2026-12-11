package com.mychat.agent.artifact;

import com.mychat.entity.po.AgentArtifact;
import com.mychat.mapper.AgentArtifactMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 证据全文存储：保存、字符分页读取、越界/未命中、关键词检索与 fail-open。 */
class ArtifactStoreTest {

    private final AgentArtifactMapper mapper = mock(AgentArtifactMapper.class);
    private final ArtifactStore store = new ArtifactStore(mapper);

    /** 保存返回 32 位无横线 id，tokens 用 length/3 估算，metadata 一并落库。 */
    @Test
    void shouldSaveContentAndReturn32CharId() {
        when(mapper.insert(any(AgentArtifact.class))).thenReturn(1);

        String id = store.save("run-1", 2, "search", "abcdef",
                Map.of("actionId", "search", "status", "SUCCEEDED"));

        assertThat(id).hasSize(32).doesNotContain("-");
        ArgumentCaptor<AgentArtifact> captor = ArgumentCaptor.forClass(AgentArtifact.class);
        verify(mapper).insert(captor.capture());
        AgentArtifact saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(id);
        assertThat(saved.getRunId()).isEqualTo("run-1");
        assertThat(saved.getStepIndex()).isEqualTo(2);
        assertThat(saved.getKind()).isEqualTo("search");
        assertThat(saved.getContent()).isEqualTo("abcdef");
        assertThat(saved.getTokens()).isEqualTo(2);
        assertThat(saved.getMetadata()).containsEntry("actionId", "search");
    }

    /** 空内容/空 runId 不存，也不碰 Mapper。 */
    @Test
    void shouldSkipBlankContent() {
        assertThat(store.save("run-1", 1, "general", "", Map.of())).isNull();
        assertThat(store.save("run-1", 1, "general", "   ", null)).isNull();
        assertThat(store.save("", 1, "general", "正文", null)).isNull();

        verify(mapper, never()).insert(any(AgentArtifact.class));
    }

    /** 落库异常只 WARN，返回 null，不打断 Run。 */
    @Test
    void shouldFailOpenWhenInsertThrows() {
        when(mapper.insert(any(AgentArtifact.class)))
                .thenThrow(new RuntimeException("db down"));

        assertThat(store.save("run-1", 1, "general", "正文", Map.of())).isNull();
    }

    /** 内容未超 limit 时返回全文，header 写明总字数与「已返回全文」。 */
    @Test
    void shouldReadFullContentWhenWithinLimit() {
        when(mapper.selectById("a1")).thenReturn(artifact("a1", "证据正文"));

        ArtifactStore.Slice slice = store.read("a1", 0, 8_000);

        assertThat(slice.found()).isTrue();
        assertThat(slice.content()).isEqualTo("证据正文");
        assertThat(slice.total()).isEqualTo(4);
        assertThat(slice.hasMore()).isFalse();
        assertThat(slice.header()).isEqualTo("【证据 a1｜共 4 字｜已返回全文】");
    }

    /** 超长内容按字符分页：第一页给后续 offset，末页标记已返回末段。 */
    @Test
    void shouldPageLongContent() {
        String body = "x".repeat(12_000);
        when(mapper.selectById("a2")).thenReturn(artifact("a2", body));

        ArtifactStore.Slice first = store.read("a2", 0, 8_000);

        assertThat(first.found()).isTrue();
        assertThat(first.offset()).isZero();
        assertThat(first.end()).isEqualTo(8_000);
        assertThat(first.total()).isEqualTo(12_000);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.content()).hasSize(8_000);
        assertThat(first.header())
                .isEqualTo("【证据 a2｜字符 0-8000 / 共 12000｜后续 offset=8000】");

        ArtifactStore.Slice second = store.read("a2", 8_000, 8_000);

        assertThat(second.found()).isTrue();
        assertThat(second.end()).isEqualTo(12_000);
        assertThat(second.hasMore()).isFalse();
        assertThat(second.content()).hasSize(4_000);
        assertThat(second.header())
                .isEqualTo("【证据 a2｜字符 8000-12000 / 共 12000｜本次已返回末段】");
    }

    /** offset 越界时 found=false，header 回合法区间。 */
    @Test
    void shouldReportLegalOffsetRangeWhenOffsetOverflow() {
        when(mapper.selectById("a3")).thenReturn(artifact("a3", "x".repeat(2_000)));

        ArtifactStore.Slice slice = store.read("a3", 2_000, 8_000);

        assertThat(slice.found()).isFalse();
        assertThat(slice.content()).isEmpty();
        assertThat(slice.header())
                .contains("offset=2000 越界")
                .contains("共 2000 字")
                .contains("合法 offset 范围 0-2000");
    }

    /** 证据不存在时 found=false，header 明确未找到。 */
    @Test
    void shouldReportNotFound() {
        when(mapper.selectById("missing")).thenReturn(null);

        ArtifactStore.Slice slice = store.read("missing", 0, 100);

        assertThat(slice.found()).isFalse();
        assertThat(slice.header()).contains("missing").contains("未找到该证据");
    }

    /** 读取异常 fail-open 为未找到。 */
    @Test
    void shouldFailOpenWhenSelectThrows() {
        when(mapper.selectById("boom")).thenThrow(new RuntimeException("db down"));

        ArtifactStore.Slice slice = store.read("boom", 0, 100);

        assertThat(slice.found()).isFalse();
        assertThat(slice.header()).contains("未找到该证据");
    }

    /** 检索命中返回 id/snippet/tokens，snippet 截断到 120 字并补省略号。 */
    @Test
    void shouldSearchAndClipSnippet() {
        AgentArtifact row = artifact("h1", "关键词命中的正文" + "x".repeat(200));
        row.setTokens(70);
        when(mapper.selectList(any())).thenReturn(List.of(row));

        List<ArtifactStore.Hit> hits = store.search("run-1", "关键词", 5);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).id()).isEqualTo("h1");
        assertThat(hits.get(0).tokens()).isEqualTo(70);
        assertThat(hits.get(0).snippet()).hasSize(121).endsWith("…");
    }

    /** 无命中返回空列表。 */
    @Test
    void shouldReturnEmptyHitsWhenNothingMatched() {
        when(mapper.selectList(any())).thenReturn(List.of());

        assertThat(store.search("run-1", "不存在", 5)).isEmpty();
    }

    /** 空关键词或非正 limit 直接返回空列表，不查库。 */
    @Test
    void shouldSkipSearchOnBlankKeywordOrIllegalLimit() {
        assertThat(store.search("run-1", "", 5)).isEmpty();
        assertThat(store.search("run-1", "   ", 5)).isEmpty();
        assertThat(store.search("run-1", "关键词", 0)).isEmpty();

        verify(mapper, never()).selectList(any());
    }

    /** 检索异常 fail-open 为空列表。 */
    @Test
    void shouldFailOpenWhenSelectListThrows() {
        when(mapper.selectList(any())).thenThrow(new RuntimeException("db down"));

        assertThat(store.search("run-1", "关键词", 5)).isEmpty();
    }

    /** 构造证据行。 */
    private static AgentArtifact artifact(String id, String content) {
        AgentArtifact artifact = new AgentArtifact();
        artifact.setId(id);
        artifact.setRunId("run-1");
        artifact.setContent(content);
        artifact.setTokens(content.length() / 3);
        return artifact;
    }
}
