package com.mychat.apps.papertrade.corporate;

import com.mychat.apps.papertrade.corporate.entity.dto.PaperCorporateActionRequest;
import com.mychat.apps.papertrade.corporate.entity.vo.PaperCorporateActionVO;
import com.mychat.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 模拟炒股公司行为管理 API。 */
@RestController
@RequestMapping("/ai/apps/paper-trade/corporate-actions")
@RequiredArgsConstructor
public class PaperCorporateActionController {

    private final PaperCorporateActionService service;

    /** 事件列表。 */
    @GetMapping
    public Result<List<PaperCorporateActionVO>> list() {
        return Result.ok(service.list());
    }

    /** 新增事件。 */
    @PostMapping
    public Result<PaperCorporateActionVO> create(@RequestBody(required = false) PaperCorporateActionRequest req) {
        try {
            return Result.ok(service.create(req));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }

    /** 删除未应用事件。 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        try {
            service.delete(id);
            return Result.ok(null);
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.fail(409, e.getMessage());
        }
    }
}
