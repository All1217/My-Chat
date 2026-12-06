package com.mychat.apps.papertrade.datasource;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.EtfPremiumClient;
import com.mychat.apps.market.datasource.MarketDataSourceKeys;
import com.mychat.apps.market.datasource.MarketDataSourceProbe;
import com.mychat.apps.market.datasource.MarketDataSourceService;
import com.mychat.apps.market.datasource.entity.dto.DataSourceUpdateRequest;
import com.mychat.apps.market.datasource.entity.vo.DataSourceTestVO;
import com.mychat.apps.market.datasource.entity.vo.DataSourceVO;
import com.mychat.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** 模拟炒股下的数据源管理入口；配置本身由全平台行情共用。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/data-sources")
public class PaperDataSourceController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MarketDataSourceService settings;
    private final MarketQuoteClient quoteClient;
    private final EtfPremiumClient premiumClient;

    /** 注入配置服务与两个行情客户端。 */
    public PaperDataSourceController(MarketDataSourceService settings,
                                     MarketQuoteClient quoteClient,
                                     EtfPremiumClient premiumClient) {
        this.settings = settings;
        this.quoteClient = quoteClient;
        this.premiumClient = premiumClient;
    }

    /** 当前数据源配置。 */
    @GetMapping
    public Result<List<DataSourceVO>> list() {
        return Result.ok(settings.list());
    }

    /** 保存启停与主备顺序；保存后立即清空行情缓存。 */
    @PutMapping
    public Result<List<DataSourceVO>> update(@RequestBody DataSourceUpdateRequest request) {
        try {
            List<DataSourceVO> saved = settings.update(request);
            quoteClient.invalidateCache();
            return Result.ok(saved);
        } catch (IllegalArgumentException exception) {
            return Result.fail(400, exception.getMessage());
        }
    }

    /** 单源连通性测试；失败返回 ok=false，不抛 500。 */
    @PostMapping("/{sourceKey}/test")
    public Result<DataSourceTestVO> test(@PathVariable String sourceKey) {
        MarketDataSourceProbe probe;
        if (MarketDataSourceKeys.ETF_PREMIUM_EASTMONEY.equals(sourceKey)) {
            probe = premiumClient.probe();
        } else if (MarketDataSourceKeys.QUOTE_KEYS.contains(sourceKey)) {
            probe = quoteClient.probe(sourceKey);
        } else {
            return Result.fail(400, "未知数据源: " + sourceKey);
        }
        return Result.ok(new DataSourceTestVO(sourceKey, probe.ok(), probe.latencyMs(),
                probe.message(), LocalDateTime.now().format(TS)));
    }
}
