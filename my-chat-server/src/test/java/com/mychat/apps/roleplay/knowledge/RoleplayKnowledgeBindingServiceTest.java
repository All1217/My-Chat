package com.mychat.apps.roleplay.knowledge;

import com.mychat.apps.roleplay.character.RoleplayCharacterService;
import com.mychat.apps.roleplay.entity.dto.RoleplayKnowledgeBindingRequest;
import com.mychat.apps.roleplay.entity.po.RoleplayKnowledgeBinding;
import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;
import com.mychat.apps.roleplay.mapper.RoleplayKnowledgeBindingMapper;
import com.mychat.apps.roleplay.session.RoleplaySessionService;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.mapper.KnowledgeBaseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 绑定优先级、会话覆盖与替换校验。 */
class RoleplayKnowledgeBindingServiceTest {

    private RoleplayKnowledgeBindingMapper mapper;
    private RoleplayCharacterService characterService;
    private RoleplaySessionService sessionService;
    private KnowledgeBaseMapper knowledgeBaseMapper;
    private RoleplayKnowledgeBindingService service;

    @BeforeEach
    void setUp() {
        mapper = mock(RoleplayKnowledgeBindingMapper.class);
        characterService = mock(RoleplayCharacterService.class);
        sessionService = mock(RoleplaySessionService.class);
        knowledgeBaseMapper = mock(KnowledgeBaseMapper.class);
        service = new RoleplayKnowledgeBindingService(
                mapper, characterService, sessionService, knowledgeBaseMapper);
    }

    /** 会话启用绑定非空时覆盖角色绑定。 */
    @Test
    void shouldPreferSessionBindings() {
        when(mapper.selectList(any())).thenReturn(List.of(row("SESSION", "s1", "kb2", 10)));
        when(knowledgeBaseMapper.selectById("kb2")).thenReturn(kb("kb2", "世界资料"));

        assertThat(service.effectiveKbIds("c1", "s1")).containsExactly("kb2");
    }

    /** 会话没有启用绑定时回退角色绑定。 */
    @Test
    void shouldFallbackToCharacterBindings() {
        when(mapper.selectList(any())).thenReturn(
                List.of(), List.of(row("CHARACTER", "c1", "kb1", 20)));
        when(knowledgeBaseMapper.selectById("kb1")).thenReturn(kb("kb1", "同学设定集"));

        assertThat(service.effectiveKbIds("c1", "s1")).containsExactly("kb1");
    }

    /** 替换绑定会校验知识库存在与重复，并落库后回读。 */
    @Test
    void shouldReplaceBindings() {
        when(characterService.require("c1")).thenReturn(new com.mychat.apps.roleplay.entity.po.RoleplayCharacter());
        when(knowledgeBaseMapper.selectById("kb1")).thenReturn(kb("kb1", "同学设定集"));
        when(mapper.delete(any())).thenReturn(1);
        when(mapper.insert(any(RoleplayKnowledgeBinding.class))).thenReturn(1);
        when(mapper.selectList(any())).thenReturn(List.of(row("CHARACTER", "c1", "kb1", 100)));

        List<RoleplayKnowledgeBindingVO> result = service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 100, true))));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).kbName()).isEqualTo("同学设定集");
        assertThat(result.get(0).priority()).isEqualTo(100);
        verify(mapper).delete(any());
        verify(mapper).insert(any(RoleplayKnowledgeBinding.class));
    }

    /** 同一知识库重复绑定直接拒绝，且不删旧绑定。 */
    @Test
    void shouldRejectDuplicateKb() {
        when(characterService.require("c1")).thenReturn(new com.mychat.apps.roleplay.entity.po.RoleplayCharacter());
        when(knowledgeBaseMapper.selectById("kb1")).thenReturn(kb("kb1", "同学设定集"));

        assertThatThrownBy(() -> service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 100, true),
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 200, true)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能重复绑定");
        verify(mapper, never()).delete(any());
    }

    /** 不存在的知识库拒绝。 */
    @Test
    void shouldRejectUnknownKb() {
        when(characterService.require("c1")).thenReturn(new com.mychat.apps.roleplay.entity.po.RoleplayCharacter());
        when(knowledgeBaseMapper.selectById("missing")).thenReturn(null);

        assertThatThrownBy(() -> service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("missing", 100, true)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("知识库不存在");
    }

    /** 生效篇章过滤：只取该篇章 + ALL 的角色绑定，另一篇章不生效。 */
    @Test
    void shouldFilterCharacterBindingsByArc() {
        when(mapper.selectList(any())).thenReturn(List.of(),
                List.of(row("CHARACTER", "c1", "kb1", 10, "chapter010"),
                        row("CHARACTER", "c1", "kb2", 20, "chapter020"),
                        row("CHARACTER", "c1", "kb3", 30, "ALL")));
        when(knowledgeBaseMapper.selectById(any())).thenAnswer(invocation -> kb(invocation.getArgument(0), "kb"));

        assertThat(service.effectiveKbIds("c1", "s1", "chapter010")).containsExactly("kb1", "kb3");
        assertThat(service.effectiveKbIds("c1", "s1", "chapter020")).containsExactly("kb2", "kb3");
        assertThat(service.effectiveKbIds("c1", "s1", "ALL")).containsExactly("kb3");
    }

    /** 同一 KB 同时以具体篇章和 ALL 命中时，生效列表按 kbId 去重并保留优先级靠前的一条。 */
    @Test
    void shouldDedupeSameKbAcrossSpecificAndAll() {
        when(mapper.selectList(any())).thenReturn(List.of(),
                List.of(row("CHARACTER", "c1", "kb1", 10, "chapter010"),
                        row("CHARACTER", "c1", "kb1", 30, "ALL")));
        when(knowledgeBaseMapper.selectById(any())).thenAnswer(invocation -> kb(invocation.getArgument(0), "kb"));

        List<RoleplayKnowledgeBindingVO> effective = service.effectiveBindings("c1", "s1", "chapter010");

        assertThat(effective).hasSize(1);
        assertThat(effective.get(0).kbId()).isEqualTo("kb1");
        assertThat(effective.get(0).arc()).isEqualTo("chapter010");
        assertThat(effective.get(0).priority()).isEqualTo(10);
        assertThat(service.effectiveKbIds("c1", "s1", "chapter010")).containsExactly("kb1");
    }

    /** 会话覆盖按篇章过滤后为空时回退角色绑定，避免“覆盖了别的篇章”导致完全无知识。 */
    @Test
    void shouldFallbackWhenSessionBindingsOnlyForOtherArc() {
        when(mapper.selectList(any())).thenReturn(
                List.of(row("SESSION", "s1", "kb2", 10, "chapter020")),
                List.of(row("CHARACTER", "c1", "kb1", 10, "chapter010")));
        when(knowledgeBaseMapper.selectById(any())).thenAnswer(invocation -> kb(invocation.getArgument(0), "kb"));

        assertThat(service.effectiveKbIds("c1", "s1", "chapter010")).containsExactly("kb1");
    }

    /** 会话覆盖含当前篇章（或 ALL）时覆盖角色绑定。 */
    @Test
    void shouldUseSessionBindingsMatchingArc() {
        when(mapper.selectList(any())).thenReturn(
                List.of(row("SESSION", "s1", "kb2", 10, "chapter010"),
                        row("SESSION", "s1", "kb3", 20, "chapter020")));
        when(knowledgeBaseMapper.selectById(any())).thenAnswer(invocation -> kb(invocation.getArgument(0), "kb"));

        assertThat(service.effectiveKbIds("c1", "s1", "chapter010")).containsExactly("kb2");
    }

    /** 同一 KB 可在不同篇章各绑一次；同 KB 同篇章重复拒绝。 */
    @Test
    void shouldAllowSameKbAcrossArcsButRejectSameArcDuplicate() {
        when(characterService.require("c1")).thenReturn(new com.mychat.apps.roleplay.entity.po.RoleplayCharacter());
        when(knowledgeBaseMapper.selectById("kb1")).thenReturn(kb("kb1", "同学设定集"));
        when(mapper.delete(any())).thenReturn(1);
        when(mapper.insert(any(RoleplayKnowledgeBinding.class))).thenReturn(1);
        when(mapper.selectList(any())).thenReturn(List.of(
                row("CHARACTER", "c1", "kb1", 10, "chapter010"),
                row("CHARACTER", "c1", "kb1", 20, "chapter020")));

        List<RoleplayKnowledgeBindingVO> result = service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 10, true, "chapter010"),
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 20, true, "chapter020"))));

        assertThat(result).hasSize(2);
        assertThat(result).extracting(RoleplayKnowledgeBindingVO::arc)
                .containsExactly("chapter010", "chapter020");
        verify(mapper, org.mockito.Mockito.times(2)).insert(any(RoleplayKnowledgeBinding.class));

        assertThatThrownBy(() -> service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 10, true, "chapter010"),
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 20, true, "chapter010")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能重复绑定");
    }

    /** 非法篇章标识拒绝。 */
    @Test
    void shouldRejectInvalidArc() {
        when(characterService.require("c1")).thenReturn(new com.mychat.apps.roleplay.entity.po.RoleplayCharacter());
        when(knowledgeBaseMapper.selectById("kb1")).thenReturn(kb("kb1", "同学设定集"));

        assertThatThrownBy(() -> service.replaceCharacter("c1",
                new RoleplayKnowledgeBindingRequest(List.of(
                        new RoleplayKnowledgeBindingRequest.BindingItem("kb1", 10, true, "bad arc!")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("篇章标识");
    }

    /** 旧按篇章自动 KB 迁移：旧绑定移除，保留其它绑定，补一条新单库 arcScoped 绑定。 */
    @Test
    void shouldMigrateOldKbBindingsToSingleScopedKb() {
        RoleplayKnowledgeBinding oldRow = row("CHARACTER", "c1", "old1", 10, "chapter010");
        RoleplayKnowledgeBinding keepRow = row("CHARACTER", "c1", "keep", 20, "ALL");
        when(mapper.selectList(any())).thenReturn(
                List.of(oldRow),
                List.of(oldRow, keepRow),
                List.of());
        when(knowledgeBaseMapper.selectById("old1")).thenReturn(kb("old1", "旧库"));
        when(knowledgeBaseMapper.selectById("keep")).thenReturn(kb("keep", "手工库"));
        when(knowledgeBaseMapper.selectById("new1")).thenReturn(kb("new1", "单库"));
        when(mapper.delete(any())).thenReturn(1);
        when(mapper.insert(any(RoleplayKnowledgeBinding.class))).thenReturn(1);

        service.migrateBindingsFromKbs(List.of("old1"), "new1");

        org.mockito.ArgumentCaptor<RoleplayKnowledgeBinding> captor =
                org.mockito.ArgumentCaptor.forClass(RoleplayKnowledgeBinding.class);
        verify(mapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(RoleplayKnowledgeBinding::getKbId)
                .containsExactly("keep", "new1");
        RoleplayKnowledgeBinding migrated = captor.getAllValues().get(1);
        assertThat(migrated.getArc()).isEqualTo("ALL");
        assertThat(migrated.getArcScoped()).isTrue();
    }

    /** 绑定行。 */
    private RoleplayKnowledgeBinding row(String ownerType, String ownerId, String kbId, int priority) {
        return row(ownerType, ownerId, kbId, priority, "ALL");
    }

    /** 绑定行（带篇章）。 */
    private RoleplayKnowledgeBinding row(String ownerType, String ownerId, String kbId, int priority, String arc) {
        RoleplayKnowledgeBinding row = new RoleplayKnowledgeBinding();
        row.setId(ownerType + "-" + kbId);
        row.setOwnerType(ownerType);
        row.setOwnerId(ownerId);
        row.setKbId(kbId);
        row.setPriority(priority);
        row.setEnabled(true);
        row.setArc(arc);
        return row;
    }

    /** 知识库行。 */
    private KnowledgeBase kb(String id, String name) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(id);
        kb.setName(name);
        return kb;
    }
}
