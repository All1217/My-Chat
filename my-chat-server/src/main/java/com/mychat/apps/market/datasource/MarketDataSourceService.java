package com.mychat.apps.market.datasource;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.market.datasource.entity.dto.DataSourceUpdateRequest;
import com.mychat.apps.market.datasource.entity.po.MarketDataSourceSetting;
import com.mychat.apps.market.datasource.entity.vo.DataSourceVO;
import com.mychat.apps.market.datasource.mapper.MarketDataSourceSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 行情/ETF 溢价数据源配置；全平台共用一份。 */
@Service
public class MarketDataSourceService {

    private final MarketDataSourceSettingMapper mapper;
    private volatile List<MarketDataSourceSetting> cache;

    /** 注入配置 Mapper。 */
    public MarketDataSourceService(MarketDataSourceSettingMapper mapper) {
        this.mapper = mapper;
    }

    /** 返回全部配置，按类型与顺序排序。 */
    public List<DataSourceVO> list() {
        List<MarketDataSourceSetting> ordered = new ArrayList<>(load());
        ordered.sort(displayComparator());
        return ordered.stream().map(this::toVo).toList();
    }

    /** 返回启用的行情源 key，新浪固定在最后。 */
    public List<String> orderedQuoteKeys() {
        List<MarketDataSourceSetting> rows = load().stream()
                .filter(row -> MarketDataSourceKeys.KIND_QUOTE.equals(row.getKind()))
                .filter(row -> Boolean.TRUE.equals(row.getEnabled()))
                .sorted(quoteComparator())
                .toList();
        List<String> keys = new ArrayList<>();
        for (MarketDataSourceSetting row : rows) {
            keys.add(row.getSourceKey());
        }
        return List.copyOf(keys);
    }

    /** 是否启用了指定数据源。 */
    public boolean isEnabled(String sourceKey) {
        return load().stream()
                .anyMatch(row -> sourceKey.equals(row.getSourceKey())
                        && Boolean.TRUE.equals(row.getEnabled()));
    }

    /** 保存启停与顺序；校验失败抛 IllegalArgumentException。 */
    @Transactional
    public List<DataSourceVO> update(DataSourceUpdateRequest request) {
        validate(request);
        Map<String, DataSourceUpdateRequest.SourceUpdate> updates = new HashMap<>();
        for (DataSourceUpdateRequest.SourceUpdate update : request.sources()) {
            updates.put(update.sourceKey(), update);
        }
        List<MarketDataSourceSetting> rows = load();
        List<MarketDataSourceSetting> quoteRows = rows.stream()
                .filter(row -> MarketDataSourceKeys.KIND_QUOTE.equals(row.getKind()))
                .sorted(Comparator.comparing(row -> updates.get(row.getSourceKey()).sortOrder()))
                .toList();
        int order = 1;
        for (MarketDataSourceSetting row : quoteRows) {
            apply(row, updates.get(row.getSourceKey()), order++);
        }
        for (MarketDataSourceSetting row : rows) {
            if (MarketDataSourceKeys.KIND_ETF_PREMIUM.equals(row.getKind())) {
                apply(row, updates.get(row.getSourceKey()), 1);
            }
        }
        cache = null;
        return list();
    }

    /** 供测试/配置更新后主动刷新。 */
    public synchronized void reload() {
        cache = null;
    }

    /** 懒加载，数据库为空时使用内存默认行兜底。 */
    private List<MarketDataSourceSetting> load() {
        List<MarketDataSourceSetting> current = cache;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (cache != null) {
                return cache;
            }
            List<MarketDataSourceSetting> rows = mapper.selectList(
                    new LambdaQueryWrapper<MarketDataSourceSetting>()
                            .orderByAsc(MarketDataSourceSetting::getKind)
                            .orderByAsc(MarketDataSourceSetting::getSortOrder));
            cache = rows == null || rows.isEmpty() ? defaults() : List.copyOf(rows);
            return cache;
        }
    }

    /** 校验所有内置 key、行情至少一个、仅东财/腾讯可互换且新浪最后。 */
    private void validate(DataSourceUpdateRequest request) {
        if (request == null || request.sources() == null) {
            throw new IllegalArgumentException("数据源配置不能为空");
        }
        Map<String, DataSourceUpdateRequest.SourceUpdate> updates = new HashMap<>();
        for (DataSourceUpdateRequest.SourceUpdate update : request.sources()) {
            if (update == null || update.sourceKey() == null
                    || !MarketDataSourceKeys.ALL_KEYS.contains(update.sourceKey())) {
                throw new IllegalArgumentException("未知数据源");
            }
            updates.put(update.sourceKey(), update);
        }
        if (!updates.keySet().containsAll(MarketDataSourceKeys.ALL_KEYS)) {
            throw new IllegalArgumentException("必须提交全部数据源");
        }
        List<DataSourceUpdateRequest.SourceUpdate> quotes = new ArrayList<>();
        for (String key : MarketDataSourceKeys.QUOTE_KEYS) {
            quotes.add(updates.get(key));
        }
        quotes.sort(Comparator.comparing(DataSourceUpdateRequest.SourceUpdate::sortOrder));
        long enabled = quotes.stream().filter(DataSourceUpdateRequest.SourceUpdate::enabled).count();
        if (enabled == 0) {
            throw new IllegalArgumentException("至少启用一个行情源");
        }
        int sinaIndex = quotes.indexOf(updates.get(MarketDataSourceKeys.SINA));
        if (sinaIndex != quotes.size() - 1) {
            throw new IllegalArgumentException("新浪必须作为最后一个行情源");
        }
        DataSourceUpdateRequest.SourceUpdate premium = updates.get(
                MarketDataSourceKeys.ETF_PREMIUM_EASTMONEY);
        if (premium == null) {
            throw new IllegalArgumentException("缺少 ETF 溢价源配置");
        }
    }

    /** 更新一行并写入时间。 */
    private void apply(MarketDataSourceSetting row,
                       DataSourceUpdateRequest.SourceUpdate update, int sortOrder) {
        MarketDataSourceSetting existing = mapper.selectById(row.getSourceKey());
        if (existing == null) {
            throw new IllegalArgumentException("数据源配置不存在: " + row.getSourceKey());
        }
        existing.setEnabled(update.enabled());
        existing.setSortOrder(sortOrder);
        existing.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(existing);
        row.setEnabled(update.enabled());
        row.setSortOrder(sortOrder);
        row.setUpdatedAt(existing.getUpdatedAt());
    }

    /** 行情排序：东财/腾讯按 sortOrder，新浪强制最后。 */
    private Comparator<MarketDataSourceSetting> quoteComparator() {
        return Comparator
                .comparing((MarketDataSourceSetting row) ->
                        MarketDataSourceKeys.SINA.equals(row.getSourceKey()))
                .thenComparing(row -> row.getSortOrder() == null ? 100 : row.getSortOrder());
    }

    /** 列表展示：QUOTE 在前，其次 ETF_PREMIUM；同类按各自顺序。 */
    private Comparator<MarketDataSourceSetting> displayComparator() {
        return (left, right) -> {
            boolean leftQuote = MarketDataSourceKeys.KIND_QUOTE.equals(left.getKind());
            boolean rightQuote = MarketDataSourceKeys.KIND_QUOTE.equals(right.getKind());
            if (leftQuote != rightQuote) {
                return leftQuote ? -1 : 1;
            }
            if (leftQuote) {
                return quoteComparator().compare(left, right);
            }
            return Integer.compare(
                    left.getSortOrder() == null ? 100 : left.getSortOrder(),
                    right.getSortOrder() == null ? 100 : right.getSortOrder());
        };
    }

    /** 默认行，数据库尚未 seed 时兜底。 */
    private List<MarketDataSourceSetting> defaults() {
        List<MarketDataSourceSetting> rows = new ArrayList<>();
        for (MarketDataSourceKeys.SourceDefinition definition : MarketDataSourceKeys.DEFAULTS) {
            MarketDataSourceSetting row = new MarketDataSourceSetting();
            row.setSourceKey(definition.sourceKey());
            row.setKind(definition.kind());
            row.setLabel(definition.label());
            row.setEnabled(true);
            row.setSortOrder(definition.sortOrder());
            row.setBuiltIn(true);
            rows.add(row);
        }
        return List.copyOf(rows);
    }

    /** 转视图；描述由内置 key 决定。 */
    private DataSourceVO toVo(MarketDataSourceSetting row) {
        return new DataSourceVO(row.getSourceKey(), row.getLabel(), row.getKind(),
                description(row.getSourceKey()), Boolean.TRUE.equals(row.getEnabled()),
                row.getSortOrder() == null ? 100 : row.getSortOrder(),
                Boolean.TRUE.equals(row.getBuiltIn()));
    }

    /** 内置数据源说明。 */
    private static String description(String key) {
        return switch (key) {
            case MarketDataSourceKeys.EASTMONEY -> "A股/美股 K 线主源";
            case MarketDataSourceKeys.TENCENT -> "A股前复权备源";
            case MarketDataSourceKeys.SINA -> "A股不复权最后兜底，价格口径不同";
            case MarketDataSourceKeys.ETF_PREMIUM_EASTMONEY -> "当前唯一 ETF 溢价源";
            default -> "";
        };
    }
}
