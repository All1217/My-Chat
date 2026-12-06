package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** 从 src/test/resources/agent-eval/cases 加载评测用例。 */
public final class EvalCaseLoader {

    private static final Path DEFAULT_DIRECTORY = Path.of(
            "src", "test", "resources", "agent-eval", "cases");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private EvalCaseLoader() {
    }

    /** 读取默认目录下全部 JSON 用例，按文件名排序。 */
    public static List<EvalCase> loadDefault() throws IOException {
        return load(DEFAULT_DIRECTORY);
    }

    /** 读取指定目录下全部 JSON 用例。 */
    public static List<EvalCase> load(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            throw new IllegalStateException("评测用例目录不存在: " + directory.toAbsolutePath());
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .map(EvalCaseLoader::read)
                    .toList();
        }
    }

    /** 读取单条用例；解析失败直接抛出，避免静默跳过。 */
    private static EvalCase read(Path path) {
        try {
            return MAPPER.readValue(path.toFile(), EvalCase.class);
        } catch (IOException exception) {
            throw new IllegalStateException("评测用例解析失败: " + path, exception);
        }
    }
}
