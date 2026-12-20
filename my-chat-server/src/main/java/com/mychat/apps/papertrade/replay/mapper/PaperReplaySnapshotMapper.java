package com.mychat.apps.papertrade.replay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplaySnapshot;
import org.apache.ibatis.annotations.Mapper;

/** 回放快照 Mapper。 */
@Mapper
public interface PaperReplaySnapshotMapper extends BaseMapper<PaperReplaySnapshot> {
}
