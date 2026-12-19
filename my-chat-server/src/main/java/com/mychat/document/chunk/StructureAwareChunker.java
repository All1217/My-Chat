package com.mychat.document.chunk;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.spi.DocumentChunker;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 结构感知切分：标题树/章节边界优先，表格与代码块尽量整体保留，超长再按 token 切分。
 */
@Component
public class StructureAwareChunker implements DocumentChunker {

    @Override
    public List<ProcessedChunk> chunk(ParsedDocument document, ProcessingProfile profile) {
        List<ProcessedChunk> out = new ArrayList<>();
        if (document == null || document.getBlocks() == null || document.getBlocks().isEmpty()) {
            return out;
        }
        int chunkSize = Math.max(1, profile.chunkSize());
        int overlap = Math.max(0, Math.min(profile.chunkOverlap(), chunkSize - 1));
        Deque<Heading> headings = new ArrayDeque<>();
        Section current = new Section(null, new ArrayList<>());
        List<Section> sections = new ArrayList<>();
        sections.add(current);
        for (DocumentBlock block : document.getBlocks()) {
            if (block == null || block.getText() == null || block.getText().isBlank()) {
                continue;
            }
            if (block.getType() == BlockType.HEADING) {
                int level = block.getHeadingLevel() == null ? 1 : Math.max(1, block.getHeadingLevel());
                while (!headings.isEmpty() && headings.peekLast().level() >= level) {
                    headings.removeLast();
                }
                headings.addLast(new Heading(level, block.getText().trim()));
                String path = headings.stream().map(Heading::text)
                        .reduce((a, b) -> a + " > " + b).orElse(null);
                current = new Section(path, new ArrayList<>());
                sections.add(current);
            } else {
                current.blocks().add(block);
            }
        }
        for (Section section : sections) {
            addSection(section, out, chunkSize, overlap);
        }
        for (int i = 0; i < out.size(); i++) {
            out.get(i).setIndex(i);
        }
        return out;
    }

    /** 将单个章节的块聚合为 chunk：表格/代码单独处理，其余按 token 窗口聚合。 */
    private void addSection(Section section, List<ProcessedChunk> out, int chunkSize, int overlap) {
        if (section.blocks().isEmpty()) {
            return;
        }
        List<String> buffer = new ArrayList<>();
        int bufferTokens = 0;
        Integer pageStart = null;
        Integer pageEnd = null;
        for (DocumentBlock block : section.blocks()) {
            String text = block.getText().trim();
            if (block.getType() == BlockType.TABLE || block.getType() == BlockType.CODE) {
                if (!buffer.isEmpty()) {
                    addChunk(out, section.path(), String.join("\n\n", buffer), pageStart, pageEnd, "TEXT");
                    buffer.clear();
                    bufferTokens = 0;
                    pageStart = null;
                    pageEnd = null;
                }
                if (block.getType() == BlockType.TABLE) {
                    addTableChunks(section.path(), text, block.getPageNo(), out, chunkSize);
                } else {
                    addCodeChunks(section.path(), text, block.getPageNo(), out, chunkSize, overlap);
                }
                continue;
            }
            int tokens = TokenTextUtil.count(text);
            if (!buffer.isEmpty() && bufferTokens + tokens > chunkSize) {
                addChunk(out, section.path(), String.join("\n\n", buffer), pageStart, pageEnd, "TEXT");
                buffer.clear();
                bufferTokens = 0;
                pageStart = null;
                pageEnd = null;
            }
            if (tokens > chunkSize) {
                for (String part : TokenTextUtil.split(text, chunkSize, overlap)) {
                    addChunk(out, section.path(), part, block.getPageNo(), block.getPageNo(), "TEXT");
                }
                continue;
            }
            buffer.add(text);
            bufferTokens += tokens;
            if (block.getPageNo() != null) {
                pageStart = pageStart == null ? block.getPageNo() : Math.min(pageStart, block.getPageNo());
                pageEnd = pageEnd == null ? block.getPageNo() : Math.max(pageEnd, block.getPageNo());
            }
        }
        if (!buffer.isEmpty()) {
            addChunk(out, section.path(), String.join("\n\n", buffer), pageStart, pageEnd, "TEXT");
        }
    }

    /** 表格整体保留；超过 2*chunkSize token 时按行分组并重复表头。 */
    private void addTableChunks(String path, String table, Integer page, List<ProcessedChunk> out, int chunkSize) {
        int maxTokens = chunkSize * 2;
        if (TokenTextUtil.count(table) <= maxTokens) {
            addChunk(out, path, table, page, page, "TABLE");
            return;
        }
        String[] lines = table.split("\n");
        if (lines.length <= 2) {
            addChunk(out, path, table, page, page, "TABLE");
            return;
        }
        String header = lines[0] + "\n" + lines[1];
        List<String> group = new ArrayList<>();
        for (int i = 2; i < lines.length; i++) {
            group.add(lines[i]);
            String candidate = header + "\n" + String.join("\n", group);
            if (TokenTextUtil.count(candidate) >= maxTokens && group.size() > 1) {
                group.remove(group.size() - 1);
                addChunk(out, path, header + "\n" + String.join("\n", group), page, page, "TABLE");
                group.clear();
                group.add(lines[i]);
            }
        }
        if (!group.isEmpty()) {
            addChunk(out, path, header + "\n" + String.join("\n", group), page, page, "TABLE");
        }
    }

    /** 代码块超长时按 token 滑窗切分。 */
    private void addCodeChunks(String path, String code, Integer page, List<ProcessedChunk> out,
                               int chunkSize, int overlap) {
        if (TokenTextUtil.count(code) <= chunkSize) {
            addChunk(out, path, code, page, page, "CODE");
            return;
        }
        for (String part : TokenTextUtil.split(code, chunkSize, overlap)) {
            addChunk(out, path, part, page, page, "CODE");
        }
    }

    /** 生成 chunk 并把章节路径拼入 embeddingText（不修改展示原文）。 */
    private static void addChunk(List<ProcessedChunk> out, String path, String text,
                                 Integer pageStart, Integer pageEnd, String chunkType) {
        if (text == null || text.isBlank()) {
            return;
        }
        ProcessedChunk chunk = new ProcessedChunk();
        chunk.setIndex(out.size());
        chunk.setText(text);
        chunk.setEmbeddingText(path == null || path.isBlank()
                ? text : "【章节】\n" + path + "\n\n" + text);
        chunk.setSectionPath(path);
        chunk.setPageStart(pageStart);
        chunk.setPageEnd(pageEnd);
        chunk.setChunkType(chunkType);
        out.add(chunk);
    }

    private record Heading(int level, String text) {
    }

    private record Section(String path, List<DocumentBlock> blocks) {
    }
}
