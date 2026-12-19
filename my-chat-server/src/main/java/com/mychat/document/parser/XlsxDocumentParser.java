package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/** XLSX 解析：每个工作表生成标题与 Markdown 表格。 */
@Component
public class XlsxDocumentParser implements DocumentParser {

    private final DataFormatter formatter = new DataFormatter();

    @Override
    public String name() {
        return "xlsx";
    }

    @Override
    public boolean supports(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        return lower.endsWith(".xlsx");
    }

    @Override
    public ParsedDocument parse(DocumentSource source) throws Exception {
        ParsedDocument out = new ParsedDocument();
        out.setFilename(source.filename());
        out.getMetadata().setTitle(source.filename());
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(source.bytes()))) {
            int order = 0;
            for (Sheet sheet : workbook) {
                List<String[]> rows = new ArrayList<>();
                int columns = 0;
                for (Row row : sheet) {
                    String[] values = new String[row.getLastCellNum() > 0 ? row.getLastCellNum() : 0];
                    for (int c = 0; c < values.length; c++) {
                        Cell cell = row.getCell(c);
                        values[c] = cell == null ? "" : formatter.formatCellValue(cell)
                                .replace("|", "\\|").replace('\n', ' ').trim();
                    }
                    columns = Math.max(columns, values.length);
                    rows.add(values);
                }
                if (rows.isEmpty() || columns == 0) {
                    continue;
                }
                out.getBlocks().add(new DocumentBlock(BlockType.HEADING, sheet.getSheetName(),
                        1, null, null, order++));
                StringBuilder table = new StringBuilder();
                for (int r = 0; r < rows.size(); r++) {
                    String[] values = rows.get(r);
                    table.append('|');
                    for (int c = 0; c < columns; c++) {
                        table.append(' ').append(c < values.length ? values[c] : "").append(" |");
                    }
                    table.append('\n');
                    if (r == 0) {
                        table.append('|');
                        for (int c = 0; c < columns; c++) {
                            table.append(" --- |");
                        }
                        table.append('\n');
                    }
                }
                out.getBlocks().add(new DocumentBlock(BlockType.TABLE, table.toString().trim(),
                        null, null, null, order++));
            }
        }
        return out;
    }
}
