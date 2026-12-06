package com.mychat.apps.market.datasource;

import com.mychat.apps.market.datasource.entity.po.MarketDataSourceSetting;
import com.mychat.apps.market.datasource.mapper.MarketDataSourceSettingMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** 首次启动写入数据源默认行；已有配置不覆盖。 */
@Component
public class MarketDataSourceSeedRunner implements ApplicationRunner {

    private final MarketDataSourceSettingMapper mapper;

    /** 注入配置 Mapper。 */
    public MarketDataSourceSeedRunner(MarketDataSourceSettingMapper mapper) {
        this.mapper = mapper;
    }

    /** 补齐缺失的内置数据源行。 */
    @Override
    public void run(ApplicationArguments args) {
        for (MarketDataSourceKeys.SourceDefinition definition : MarketDataSourceKeys.DEFAULTS) {
            if (mapper.selectById(definition.sourceKey()) != null) {
                continue;
            }
            MarketDataSourceSetting row = new MarketDataSourceSetting();
            row.setSourceKey(definition.sourceKey());
            row.setKind(definition.kind());
            row.setLabel(definition.label());
            row.setEnabled(true);
            row.setSortOrder(definition.sortOrder());
            row.setBuiltIn(true);
            row.setUpdatedAt(LocalDateTime.now());
            mapper.insert(row);
        }
    }
}
