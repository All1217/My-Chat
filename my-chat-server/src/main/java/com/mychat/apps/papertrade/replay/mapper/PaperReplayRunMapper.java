package com.mychat.apps.papertrade.replay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Delete;

/** 回放运行 Mapper。 */
@Mapper
public interface PaperReplayRunMapper extends BaseMapper<PaperReplayRun> {

    /** 仅允许删除已结束（SUCCEEDED/FAILED）的运行。 */
    @Delete("DELETE FROM paper_replay_run WHERE id=#{id} AND status IN ('SUCCEEDED','FAILED')")
    int deleteFinished(@Param("id") String id);
}
