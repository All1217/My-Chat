package com.mychat.apps.roleplay.creation.workspace;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/** 工作区通用工具：文本解码、自然排序、哈希与截断。 */
public final class RoleplayWorkspaceTextUtils {

    private RoleplayWorkspaceTextUtils() {
    }

    /** 读取文本：优先 UTF-8（去 BOM），失败回退 GB18030。 */
    public static String readText(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String text = decodeUtf8Strict(bytes);
        if (text == null) {
            text = new String(bytes, Charset.forName("GB18030"));
        }
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return text;
    }

    /** 严格 UTF-8 解码；失败返回 null 由调用方回退。 */
    private static String decodeUtf8Strict(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            return null;
        }
    }

    /** 自然排序：数字段按数值比较，其余忽略大小写。 */
    public static int naturalCompare(String a, String b) {
        String x = a == null ? "" : a;
        String y = b == null ? "" : b;
        int i = 0;
        int j = 0;
        while (i < x.length() && j < y.length()) {
            char cx = x.charAt(i);
            char cy = y.charAt(j);
            if (Character.isDigit(cx) && Character.isDigit(cy)) {
                int si = i;
                int sj = j;
                while (i < x.length() && Character.isDigit(x.charAt(i))) {
                    i++;
                }
                while (j < y.length() && Character.isDigit(y.charAt(j))) {
                    j++;
                }
                String na = x.substring(si, i).replaceFirst("^0+(?!$)", "");
                String nb = y.substring(sj, j).replaceFirst("^0+(?!$)", "");
                if (na.length() != nb.length()) {
                    return Integer.compare(na.length(), nb.length());
                }
                int cmp = na.compareTo(nb);
                if (cmp != 0) {
                    return cmp;
                }
            } else {
                int cmp = Character.compare(Character.toLowerCase(cx), Character.toLowerCase(cy));
                if (cmp != 0) {
                    return cmp;
                }
                i++;
                j++;
            }
        }
        return Integer.compare(x.length() - i, y.length() - j);
    }

    /** 自然排序比较器。 */
    public static Comparator<String> naturalOrder() {
        return RoleplayWorkspaceTextUtils::naturalCompare;
    }

    /** 字节数组 SHA-256 十六进制。 */
    public static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    /** 字符串 SHA-256 十六进制。 */
    public static String sha256(String text) {
        return sha256((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }

    /** 文件字节 SHA-256（流式，不整文件读入内存）。 */
    public static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    /** 安全截断（不切代理对之外，简单按字符）。 */
    public static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, Math.max(0, max));
    }

    /** 文本中汉字与假名计数（用于中文/日文集合识别）。 */
    public static int[] hanKana(String text) {
        int han = 0;
        int kana = 0;
        if (text == null) {
            return new int[]{0, 0};
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                han++;
            } else if ((c >= '\u3040' && c <= '\u30ff')) {
                kana++;
            }
        }
        return new int[]{han, kana};
    }

    /** 把相对路径统一为 / 分隔。 */
    public static String slashPath(Path path) {
        return path.toString().replace('\\', '/');
    }

    /** 自然排序列表副本。 */
    public static List<String> sortedNatural(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        copy.sort(RoleplayWorkspaceTextUtils::naturalCompare);
        return copy;
    }
}
