package com.mychat.apps.market.datasource.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.market.datasource.entity.po.MarketDataSourceSetting;
import org.apache.ibatis.annotations.Mapper;

/** 数据源配置 Mapper。 */
@Mapper
public interface MarketDataSourceSettingMapper extends BaseMapper<MarketDataSourceSetting> {
}
