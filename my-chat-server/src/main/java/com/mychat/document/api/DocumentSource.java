package com.mychat.document.api;

/** 上传文档输入源。 */
public record DocumentSource(String filename, byte[] bytes) {
}
