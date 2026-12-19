package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.common.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 角色扮演目录一键生成 API；R3 的 /creation/* 既有接口保持不变。 */
@RestController
@RequestMapping("/ai/apps/roleplay/creation/workspace")
public class RoleplayWorkspaceController {

    private final RoleplayWorkspaceImportService importService;

    /** 注入工作区导入服务。 */
    public RoleplayWorkspaceController(RoleplayWorkspaceImportService importService) {
        this.importService = importService;
    }

    /** 预扫描目录，返回识别报告（不落库、不调 LLM）。 */
    @PostMapping("/scan")
    public Result<RoleplayWorkspaceScanVO> scan(@RequestBody(required = false) RoleplayWorkspaceScanRequest request) {
        return Result.ok(importService.scan(request));
    }

    /** 启动一键生成（异步任务）。 */
    @PostMapping("/start")
    public Result<RoleplayWorkspaceImportVO> start(
            @RequestBody(required = false) RoleplayWorkspaceStartRequest request) {
        return Result.ok(importService.start(request));
    }

    /** 轮询生成进度/结果。 */
    @GetMapping("/{id}")
    public Result<RoleplayWorkspaceImportVO> get(@PathVariable String id) {
        return Result.ok(importService.get(id));
    }

    /** 失败后重试（复用已完成节点）。 */
    @PostMapping("/{id}/retry")
    public Result<RoleplayWorkspaceImportVO> retry(@PathVariable String id) {
        return Result.ok(importService.retry(id));
    }

    /** 保存草稿并可选直接开始聊天；自动建/绑知识库。 */
    @PostMapping("/{id}/save")
    public Result<RoleplayWorkspaceSaveVO> save(@PathVariable String id,
                                                @RequestBody(required = false) RoleplayWorkspaceSaveRequest request) {
        return Result.ok(importService.save(id, request));
    }
}
