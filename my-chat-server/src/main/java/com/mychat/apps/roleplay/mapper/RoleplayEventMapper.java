package com.mychat.apps.roleplay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayEvent;
import org.apache.ibatis.annotations.Mapper;

/** roleplay_event 表访问。 */
@Mapper
public interface RoleplayEventMapper extends BaseMapper<RoleplayEvent> {
}
