package com.mychat.apps.roleplay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayCharacter;
import org.apache.ibatis.annotations.Mapper;

/** roleplay_character 表访问。 */
@Mapper
public interface RoleplayCharacterMapper extends BaseMapper<RoleplayCharacter> {
}
