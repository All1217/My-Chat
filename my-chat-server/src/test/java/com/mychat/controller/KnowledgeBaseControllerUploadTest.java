package com.mychat.controller;

import com.mychat.service.knowledge.api.DocumentView;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 知识库上传接口：校验失败返回 HTTP 400 + 可读 message，与 R3 上传保持一致。 */
class KnowledgeBaseControllerUploadTest {

    private final KnowledgeFacade facade = mock(KnowledgeFacade.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new KnowledgeBaseController(facade)).build();

    /** 坏扩展名/非法参数：HTTP 400，body 保留业务码与原始 message。 */
    @Test
    void shouldReturnHttp400ForInvalidUpload() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "files", "bad.exe", "application/octet-stream", "MZ".getBytes());
        when(facade.uploadDocuments(eq("kb-1"), anyList()))
                .thenThrow(new IllegalArgumentException("不支持的文件类型: exe"));

        mockMvc.perform(multipart("/ai/knowledge-base/documents/upload").file(file).param("kbId", "kb-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("不支持的文件类型: exe"));
    }

    /** 空文件同样 HTTP 400，不落到 500。 */
    @Test
    void shouldReturnHttp400ForEmptyFile() throws Exception {
        MockMultipartFile file = new MockMultipartFile("files", "empty.md", "text/markdown", new byte[0]);
        when(facade.uploadDocuments(eq("kb-1"), anyList()))
                .thenThrow(new IllegalArgumentException("请选择文件"));

        mockMvc.perform(multipart("/ai/knowledge-base/documents/upload").file(file).param("kbId", "kb-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("请选择文件"));
    }

    /** 正常上传仍是 HTTP 200 + code 200。 */
    @Test
    void shouldReturnOkForValidUpload() throws Exception {
        MockMultipartFile file = new MockMultipartFile("files", "a.md", "text/markdown", "# 标题".getBytes());
        when(facade.uploadDocuments(eq("kb-1"), anyList())).thenReturn(List.of(new DocumentView()));

        mockMvc.perform(multipart("/ai/knowledge-base/documents/upload").file(file).param("kbId", "kb-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }
}
