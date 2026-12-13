package com.mychat.apps.roleplay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import org.apache.ibatis.annotations.Mapper;

/** roleplay_session 表访问。 */
@Mapper
public interface RoleplaySessionMapper extends BaseMapper<RoleplaySession> {
}
