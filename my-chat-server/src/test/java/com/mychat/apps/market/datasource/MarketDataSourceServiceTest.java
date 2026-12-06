package com.mychat.apps.market.datasource;

import com.mychat.apps.market.datasource.entity.dto.DataSourceUpdateRequest;
import com.mychat.apps.market.datasource.entity.po.MarketDataSourceSetting;
import com.mychat.apps.market.datasource.entity.vo.DataSourceVO;
import com.mychat.apps.market.datasource.mapper.MarketDataSourceSettingMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 数据源配置默认值、顺序、启停与保存校验。 */
@ExtendWith(MockitoExtension.class)
class MarketDataSourceServiceTest {

    @Mock
    private MarketDataSourceSettingMapper mapper;

    /** 默认列表按行情/溢价分组顺序返回。 */
    @Test
    void shouldListDefaultsInOrder() {
        when(mapper.selectList(any())).thenReturn(defaultRows());
        MarketDataSourceService service = new MarketDataSourceService(mapper);

        List<DataSourceVO> rows = service.list();

        assertThat(rows).hasSize(4);
        assertThat(rows).extracting(DataSourceVO::sourceKey)
                .containsExactly("EASTMONEY", "TENCENT", "SINA", "ETF_PREMIUM_EASTMONEY");
        assertThat(rows.get(0).enabled()).isTrue();
        assertThat(rows.get(0).description()).contains("主源");
        assertThat(service.orderedQuoteKeys())
                .containsExactly("EASTMONEY", "TENCENT", "SINA");
    }

    /** 停用东财后，腾讯成为第一优先；新浪仍在最后。 */
    @Test
    void shouldSkipDisabledQuoteSource() {
        List<MarketDataSourceSetting> rows = defaultRows();
        rows.get(0).setEnabled(false);
        when(mapper.selectList(any())).thenReturn(rows);
        MarketDataSourceService service = new MarketDataSourceService(mapper);

        assertThat(service.orderedQuoteKeys())
                .containsExactly("TENCENT", "SINA");
    }

    /** 全部行情源停用时保存被拒绝。 */
    @Test
    void shouldRejectAllQuoteSourcesDisabled() {
        MarketDataSourceService service = new MarketDataSourceService(mapper);
        DataSourceUpdateRequest request = new DataSourceUpdateRequest(List.of(
                update("EASTMONEY", false, 1),
                update("TENCENT", false, 2),
                update("SINA", false, 3),
                update("ETF_PREMIUM_EASTMONEY", true, 1)));

        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少启用");
    }

    /** 新浪不能被移到东财/腾讯前面。 */
    @Test
    void shouldRejectSinaBeforeOtherQuoteSources() {
        MarketDataSourceService service = new MarketDataSourceService(mapper);
        DataSourceUpdateRequest request = new DataSourceUpdateRequest(List.of(
                update("EASTMONEY", true, 1),
                update("TENCENT", true, 2),
                update("SINA", true, 0),
                update("ETF_PREMIUM_EASTMONEY", true, 1)));

        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("新浪");
    }

    /** 保存东财/腾讯互换后，服务缓存刷新为新顺序。 */
    @Test
    void shouldPersistSwappedOrderAndReload() {
        List<MarketDataSourceSetting> rows = defaultRows();
        when(mapper.selectList(any())).thenReturn(rows);
        when(mapper.selectById(any())).thenAnswer(invocation -> rows.stream()
                .filter(row -> row.getSourceKey().equals(invocation.getArgument(0)))
                .findFirst().orElse(null));
        MarketDataSourceService service = new MarketDataSourceService(mapper);
        DataSourceUpdateRequest request = new DataSourceUpdateRequest(List.of(
                update("EASTMONEY", true, 2),
                update("TENCENT", true, 1),
                update("SINA", true, 3),
                update("ETF_PREMIUM_EASTMONEY", true, 1)));

        List<DataSourceVO> saved = service.update(request);

        assertThat(saved).extracting(DataSourceVO::sourceKey)
                .containsExactly("TENCENT", "EASTMONEY", "SINA", "ETF_PREMIUM_EASTMONEY");
        assertThat(service.orderedQuoteKeys()).containsExactly("TENCENT", "EASTMONEY", "SINA");
    }

    private static DataSourceUpdateRequest.SourceUpdate update(
            String key, boolean enabled, int order) {
        return new DataSourceUpdateRequest.SourceUpdate(key, enabled, order);
    }

    private static List<MarketDataSourceSetting> defaultRows() {
        return new java.util.ArrayList<>(List.of(
                row("EASTMONEY", "QUOTE", "东方财富", 1),
                row("TENCENT", "QUOTE", "腾讯", 2),
                row("SINA", "QUOTE", "新浪", 3),
                row("ETF_PREMIUM_EASTMONEY", "ETF_PREMIUM", "东方财富 ETF 溢价", 1)));
    }

    private static MarketDataSourceSetting row(String key, String kind, String label, int order) {
        MarketDataSourceSetting row = new MarketDataSourceSetting();
        row.setSourceKey(key);
        row.setKind(kind);
        row.setLabel(label);
        row.setEnabled(true);
        row.setSortOrder(order);
        row.setBuiltIn(true);
        return row;
    }
}
