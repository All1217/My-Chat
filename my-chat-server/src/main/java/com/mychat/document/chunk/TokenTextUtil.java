package com.mychat.document.chunk;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;

import java.util.ArrayList;
import java.util.List;

/** 文档模块 token 计数与滑窗切分工具（CL100K_BASE）。 */
public final class TokenTextUtil {

    private static final Encoding ENCODING =
            Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

    private TokenTextUtil() {
    }

    /** 统计 token 数。 */
    public static int count(String text) {
        return text == null || text.isEmpty() ? 0 : ENCODING.encodeOrdinary(text).size();
    }

    /** 按 token 窗口切分；overlap 必须小于 size。 */
    public static List<String> split(String text, int size, int overlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        if (size < 1) {
            throw new IllegalArgumentException("chunkSize 必须 ≥ 1");
        }
        if (overlap < 0 || overlap >= size) {
            throw new IllegalArgumentException("chunkOverlap 须 ≥ 0 且小于 chunkSize");
        }
        IntArrayList tokens = ENCODING.encodeOrdinary(text);
        int total = tokens.size();
        if (total == 0) {
            return List.of();
        }
        int step = size - overlap;
        List<String> out = new ArrayList<>();
        for (int start = 0; start < total; start += step) {
            int end = Math.min(start + size, total);
            IntArrayList slice = new IntArrayList(end - start);
            for (int i = start; i < end; i++) {
                slice.add(tokens.get(i));
            }
            out.add(ENCODING.decode(slice));
            if (end >= total) {
                break;
            }
        }
        return out;
    }
}
