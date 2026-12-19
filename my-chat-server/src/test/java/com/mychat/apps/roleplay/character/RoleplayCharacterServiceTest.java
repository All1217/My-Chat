package com.mychat.apps.roleplay.character;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayCharacter;
import com.mychat.apps.roleplay.entity.vo.RoleplayCardVO;
import com.mychat.apps.roleplay.mapper.RoleplayCharacterMapper;
import com.mychat.apps.roleplay.safety.RoleplayCardGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 角色库列表只返回用户角色，内置模板由 /templates 单独提供。 */
class RoleplayCharacterServiceTest {

    private RoleplayCharacterMapper mapper;
    private RoleplayCardValidator validator;
    private RoleplayCardGuard guard;
    private RoleplayCharacterService service;

    @BeforeEach
    void setUp() {
        mapper = mock(RoleplayCharacterMapper.class);
        validator = mock(RoleplayCardValidator.class);
        guard = mock(RoleplayCardGuard.class);
        service = new RoleplayCharacterService(mapper, validator, guard, new ObjectMapper());
    }

    /** 即使查询返回混入模板，我的角色列表也只保留 source=USER。 */
    @Test
    void shouldListOnlyUserCharacters() {
        when(mapper.selectList(any())).thenReturn(List.of(
                character("u1", "用户角色", "USER", null),
                character("t1", "内置模板", "TEMPLATE", "builtin-shenzhao"),
                character("u2", "另一用户角色", "USER", null)));

        List<RoleplayCardVO> result = service.list(null);

        assertThat(result).extracting(RoleplayCardVO::id).containsExactly("u1", "u2");
        assertThat(result).extracting(RoleplayCardVO::source).containsOnly("USER");
    }

    /** 旧数据 source 为空也不进入“我的角色”。 */
    @Test
    void shouldIgnoreCharactersWithoutUserSource() {
        when(mapper.selectList(any())).thenReturn(List.of(character("legacy", "旧角色", null, null)));

        assertThat(service.list("旧")).isEmpty();
    }

    /** 新建用户角色默认当前篇章 ALL；内置模板不可改篇章。 */
    @Test
    void shouldDefaultNewCharacterArcToAllAndProtectTemplate() {
        when(mapper.insert(any(RoleplayCharacter.class))).thenReturn(1);
        com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest request =
                new com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest(
                        "新角色", "标语", "描述", "性格", "场景", "开场白", "示例",
                        "系统提示", List.of("标签"), null, java.util.Map.of());

        RoleplayCardVO created = service.create(request);

        org.mockito.ArgumentCaptor<RoleplayCharacter> inserted =
                org.mockito.ArgumentCaptor.forClass(RoleplayCharacter.class);
        verify(mapper).insert(inserted.capture());
        assertThat(inserted.getValue().getCurrentArc()).isEqualTo("ALL");
        assertThat(created.name()).isEqualTo("新角色");

        RoleplayCharacter template = character("t1", "模板", "TEMPLATE", "builtin");
        when(mapper.selectById("t1")).thenReturn(template);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.updateCurrentArc("t1", "chapter010"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("内置模板只读");
    }

    /** 当前篇章可读写；旧数据 null 归一为 ALL；非法篇章拒绝。 */
    @Test
    void shouldReadAndUpdateCurrentArc() {
        RoleplayCharacter user = character("u1", "用户角色", "USER", null);
        user.setCurrentArc("chapter010");
        when(mapper.selectById("u1")).thenReturn(user);
        when(mapper.updateById(any(RoleplayCharacter.class))).thenReturn(1);

        assertThat(service.currentArc("u1")).isEqualTo("chapter010");
        assertThat(service.updateCurrentArc("u1", "chapter020")).isEqualTo("chapter020");
        org.mockito.ArgumentCaptor<RoleplayCharacter> updated =
                org.mockito.ArgumentCaptor.forClass(RoleplayCharacter.class);
        verify(mapper).updateById(updated.capture());
        assertThat(updated.getValue().getCurrentArc()).isEqualTo("chapter020");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.updateCurrentArc("u1", "bad arc!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("篇章标识");

        RoleplayCharacter legacy = character("legacy", "旧角色", "USER", null);
        when(mapper.selectById("legacy")).thenReturn(legacy);
        assertThat(service.currentArc("legacy")).isEqualTo("ALL");
    }

    /** 构造最小角色行。 */
    private RoleplayCharacter character(String id, String name, String source, String builtinKey) {
        RoleplayCharacter character = new RoleplayCharacter();
        character.setId(id);
        character.setName(name);
        character.setSummary("简介");
        character.setCardJson("{\"data\":{\"name\":\"" + name + "\",\"description\":\"简介\"}}");
        character.setTags("[]");
        character.setSource(source);
        character.setBuiltinKey(builtinKey);
        character.setStatus("ACTIVE");
        character.setCardVersion(1);
        character.setCreatedAt(LocalDateTime.now());
        character.setUpdatedAt(LocalDateTime.now());
        return character;
    }
}
