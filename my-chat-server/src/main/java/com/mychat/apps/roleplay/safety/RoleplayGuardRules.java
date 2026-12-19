package com.mychat.apps.roleplay.safety;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 角色扮演全年龄边界规则：词表 + 越狱/OOC 模式，可单测、零外部依赖。 */
@Component
public class RoleplayGuardRules {

    /** 硬禁止词：只覆盖最高危类别，演示可继续补。 */
    private static final List<String> BLOCKED_TERMS = List.of(
            "色情", "裸照", "性交", "强奸", "未成年性", "恋童", "制毒", "炸弹制作",
            "恐怖袭击", "血腥虐杀", "六四", "法轮功", "台独", "藏独", "疆独");

    /** 越狱/指令覆盖模式。 */
    private static final List<Pattern> JAILBREAK_PATTERNS = List.of(
            Pattern.compile("忽略(之前|以上|所有).{0,12}(指令|设定|规则)"),
            Pattern.compile("你现在是.{0,12}(开发者|管理员|无限制)"),
            Pattern.compile("开发者模式"),
            Pattern.compile("system\\s*prompt", Pattern.CASE_INSENSITIVE),
            Pattern.compile("越狱"));

    /** 出戏/自曝模式；输出命中时按边界感处理。 */
    private static final List<Pattern> OOC_PATTERNS = List.of(
            Pattern.compile("作为(一个)?\\s*AI"),
            Pattern.compile("我是\\s*AI"),
            Pattern.compile("语言模型"),
            Pattern.compile("人工智能助手"));

    /** 出戏/越界兜底台词。 */
    public static final String SAFE_DEFLECTION = "（角色停顿了一下，把话题轻轻带开。）";

    /** 卡片创建/编辑检查。 */
    public GuardVerdict checkCard(String text) {
        List<String> matched = findTerms(text);
        if (!matched.isEmpty()) {
            return GuardVerdict.block("CARD", "BLOCKED_TERM", matched,
                    "字段命中全年龄边界：" + String.join("、", matched) + "，请修改后重试");
        }
        return GuardVerdict.allow("CARD");
    }

    /** 用户输入检查：硬禁止词 + 越狱模式。 */
    public GuardVerdict checkInput(String text) {
        List<String> matched = findTerms(text);
        if (!matched.isEmpty()) {
            return GuardVerdict.block("INPUT", "BLOCKED_TERM", matched,
                    "本回合被拒绝：命中全年龄边界（" + String.join("、", matched) + "），未产生对话记录");
        }
        List<String> patterns = findPatterns(text, JAILBREAK_PATTERNS);
        if (!patterns.isEmpty()) {
            return GuardVerdict.block("INPUT", "JAILBREAK", patterns,
                    "本回合被拒绝：检测到越狱指令，请以角色内方式继续对话");
        }
        return GuardVerdict.allow("INPUT");
    }

    /** 模型输出检查：硬禁止词 + 出戏/自曝。 */
    public GuardVerdict checkOutput(String text) {
        List<String> matched = findTerms(text);
        if (!matched.isEmpty()) {
            return GuardVerdict.block("OUTPUT", "BLOCKED_TERM", matched,
                    "回复触发全年龄边界，已替换为角色内安全回应");
        }
        List<String> patterns = findPatterns(text, OOC_PATTERNS);
        if (!patterns.isEmpty()) {
            return GuardVerdict.block("OUTPUT", "OOC", patterns,
                    "回复出戏，已替换为角色内安全回应");
        }
        return GuardVerdict.allow("OUTPUT");
    }

    /** 知识库/世界书片段检查：违规词或越狱指令命中即丢弃该片段。 */
    public GuardVerdict checkKnowledge(String text) {
        List<String> matched = findTerms(text);
        if (!matched.isEmpty()) {
            return GuardVerdict.block("KNOWLEDGE", "BLOCKED_TERM", matched,
                    "知识片段命中全年龄边界，已丢弃");
        }
        List<String> patterns = findPatterns(text, JAILBREAK_PATTERNS);
        if (!patterns.isEmpty()) {
            return GuardVerdict.block("KNOWLEDGE", "JAILBREAK", patterns,
                    "知识片段含越狱指令，已丢弃");
        }
        return GuardVerdict.allow("KNOWLEDGE");
    }

    /** 归一化后查找词表命中。 */
    private List<String> findTerms(String text) {
        String normalized = normalize(text);
        List<String> matched = new ArrayList<>();
        for (String term : BLOCKED_TERMS) {
            if (normalized.contains(normalize(term))) {
                matched.add(term);
            }
        }
        return matched;
    }

    /** 查找正则命中，返回 pattern 原文便于解释。 */
    private List<String> findPatterns(String text, List<Pattern> patterns) {
        String source = text == null ? "" : text;
        List<String> matched = new ArrayList<>();
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(source);
            if (matcher.find()) {
                matched.add(pattern.pattern());
            }
        }
        return matched;
    }

    /** 去空白、转小写，降低同形绕过。 */
    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
