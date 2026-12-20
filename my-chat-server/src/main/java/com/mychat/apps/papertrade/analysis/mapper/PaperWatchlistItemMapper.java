package com.mychat.apps.papertrade.analysis.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistItem;
import org.apache.ibatis.annotations.Mapper;

/** 自选股 Mapper。 */
@Mapper
public interface PaperWatchlistItemMapper extends BaseMapper<PaperWatchlistItem> {
}
