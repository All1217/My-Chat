package com.mychat.apps.papertrade.analysis.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistSignal;
import org.apache.ibatis.annotations.Mapper;

/** 自选股低点信号 Mapper。 */
@Mapper
public interface PaperWatchlistSignalMapper extends BaseMapper<PaperWatchlistSignal> {
}
