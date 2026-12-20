package com.mychat.apps.papertrade.replay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayFill;
import org.apache.ibatis.annotations.Mapper;

/** 回放成交 Mapper。 */
@Mapper
public interface PaperReplayFillMapper extends BaseMapper<PaperReplayFill> {
}
