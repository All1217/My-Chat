package com.mychat.service.document;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/**
 * 共享文档纯文本解析：知识库入库与聊天附件抽取复用同一套按扩展名解析逻辑。
 */
@Service
public class DocumentTextExtractor {

    /**
     * 按扩展名抽取纯文本；不切分、不向量化。
     *
     * @param inputStream 文件流（由调用方关闭生命周期）
     * @param filename    原文件名（按扩展名选择解析器）
     * @return 纯文本；空文件或空内容返回空串
     */
    public String extractPlainText(InputStream inputStream, String filename) throws Exception {
        if (inputStream == null) {
            return "";
        }
        String name = filename != null ? filename : "";
        String ext = name.contains(".")
                ? name.substring(name.lastIndexOf('.') + 1).toLowerCase()
                : "";
        String content = parseByExtension(inputStream, ext);
        return content != null ? content : "";
    }

    /** 按扩展名分发到具体解析器。 */
    private String parseByExtension(InputStream inputStream, String ext) throws Exception {
        return switch (ext) {
            case "pdf" -> parsePdf(inputStream);
            case "docx" -> parseDocx(inputStream);
            case "xlsx" -> parseXlsx(inputStream);
            case "html", "htm" -> parseHtml(inputStream);
            default -> parseText(inputStream);
        };
    }

    /** PDF 文本抽取。 */
    private String parsePdf(InputStream inputStream) throws Exception {
        try (PDDocument document = PDDocument.load(inputStream)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    /** Word 段落文本抽取。 */
    private String parseDocx(InputStream inputStream) throws Exception {
        try (XWPFDocument document = new XWPFDocument(inputStream)) {
            return document.getParagraphs().stream()
                    .map(XWPFParagraph::getText)
                    .filter(line -> !line.isBlank())
                    .collect(Collectors.joining("\n"));
        }
    }

    /** Excel 单元格文本抽取，按工作表拼接。 */
    private String parseXlsx(InputStream inputStream) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(inputStream)) {
            StringBuilder sb = new StringBuilder();
            for (Sheet sheet : workbook) {
                sb.append("## ").append(sheet.getSheetName()).append("\n");
                for (Row row : sheet) {
                    for (Cell cell : row) {
                        sb.append(getCellValue(cell)).append("\t");
                    }
                    sb.append("\n");
                }
                sb.append("\n");
            }
            return sb.toString();
        }
    }

    /** HTML 正文抽取。 */
    private String parseHtml(InputStream inputStream) throws Exception {
        org.jsoup.nodes.Document html = Jsoup.parse(inputStream, "UTF-8", "");
        return html.body().text();
    }

    /** 纯文本按 UTF-8 读取并按行拼接。 */
    private String parseText(InputStream inputStream) {
        return new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8))
                .lines()
                .collect(Collectors.joining("\n"));
    }

    /** 读取单元格显示文本。 */
    private String getCellValue(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> String.valueOf(cell.getNumericCellValue());
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield String.valueOf(cell.getNumericCellValue());
                } catch (Exception e) {
                    yield cell.getStringCellValue();
                }
            }
            default -> "";
        };
    }
}
