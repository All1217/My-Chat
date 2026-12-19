package com.mychat.controller;

import com.mychat.common.result.Result;
import com.mychat.service.knowledge.api.DocumentChunkListView;
import com.mychat.service.knowledge.api.DocumentView;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RetrieveTestCommand;
import com.mychat.service.knowledge.api.RetrieveTestResponse;
import com.mychat.service.knowledge.api.UpdateKnowledgeBaseCommand;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库与文档元数据 API：只做协议适配，全部业务委托给 KnowledgeFacade。
 */
@Slf4j
@RestController
@RequestMapping("/ai/knowledge-base")
@AllArgsConstructor
public class KnowledgeBaseController {

    private final KnowledgeFacade knowledgeFacade;

    /** 列出全部知识库。 */
    @GetMapping("/list")
    public Result<List<KnowledgeBaseView>> list() {
        return Result.ok(knowledgeFacade.listKnowledgeBases());
    }

    /** 创建知识库；名称与描述沿用既有查询参数形式。 */
    @PostMapping("/create")
    public Result<KnowledgeBaseView> create(
            @RequestParam String name, @RequestParam(required = false) String description) {
        return Result.ok(knowledgeFacade.createKnowledgeBase(name, description));
    }

    /**
     * 更新名称/描述与切分、检索参数。切分变更只影响之后新上传的文档，已入库文档需重新向量化。
     */
    @PostMapping("/update")
    public Result<KnowledgeBaseView> update(@RequestBody UpdateKnowledgeBaseCommand request) {
        try {
            return Result.ok(knowledgeFacade.updateKnowledgeBase(request));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }

    /** 删除知识库及其关联文档、向量和文件。 */
    @PostMapping("/delete")
    public Result<Void> delete(@RequestParam String id) {
        knowledgeFacade.deleteKnowledgeBase(id);
        return Result.ok();
    }

    /**
     * 召回测试：只检索命中片段，不调用生成模型。topK/阈值可临时覆盖且不写库。
     */
    @PostMapping("/documents/retrieve-test")
    public Result<RetrieveTestResponse> retrieveTest(@RequestBody RetrieveTestCommand request) {
        try {
            return Result.ok(knowledgeFacade.retrieveForTest(request));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (Exception e) {
            log.error("召回测试失败", e);
            return Result.fail(500, e.getMessage() != null ? e.getMessage() : "召回测试失败");
        }
    }

    /**
     * 只读分段列表：按 position 升序返回原文与摘要；无行返回空数组。
     */
    @GetMapping("/documents/chunks")
    public Result<DocumentChunkListView> listDocumentChunks(@RequestParam("id") String id) {
        try {
            return Result.ok(knowledgeFacade.listDocumentChunks(id));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
    }

    /**
     * 文档级重新向量化：读落盘原文，按当前切分参数重切。立刻返回。
     */
    @PostMapping("/documents/reindex")
    public Result<DocumentView> reindexDocument(@RequestParam("id") String id) {
        try {
            return Result.ok(knowledgeFacade.submitReindex(id));
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        } catch (Exception e) {
            log.error("重新向量化提交失败 id={}", id, e);
            return Result.fail(500, e.getMessage() != null ? e.getMessage() : "提交失败");
        }
    }

    /**
     * 批量提交入库：只落盘并登记 PROCESSING，立刻返回。向量化走 kb_ingest Job。
     * 校验失败返回 HTTP 400（与 R3 上传错误语义一致），body 仍为 Result 结构。
     */
    @PostMapping(value = "/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Result<List<DocumentView>>> uploadDocuments(
            @RequestParam("kbId") String kbId,
            @RequestParam("files") List<MultipartFile> files) {
        try {
            return ResponseEntity.ok(Result.ok(knowledgeFacade.uploadDocuments(kbId, files)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Result.fail(400, e.getMessage()));
        } catch (Exception e) {
            log.error("批量入库提交失败 kbId={}", kbId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Result.fail(500, e.getMessage() != null ? e.getMessage() : "上传失败"));
        }
    }

    /** 列出知识库下文档，按创建时间降序。 */
    @GetMapping("/documents")
    public Result<List<DocumentView>> listDocuments(@RequestParam String kbId) {
        return Result.ok(knowledgeFacade.listDocuments(kbId));
    }
}
