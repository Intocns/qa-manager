package com.qamanager.search;

import java.util.regex.Pattern;

/** Markdown 본문에서 서식 기호를 걷어내 검색 색인·미리보기용 일반 텍스트로 바꾼다. */
final class MarkdownText {

    private static final Pattern FENCE = Pattern.compile("(?m)^ {0,3}```.*$\\n?");
    private static final Pattern BLOCK_PREFIX =
        Pattern.compile("(?m)^[ \\t]*(?:>[ \\t]?)*(?:#{1,6}[ \\t]+|[-*+][ \\t]+(?:\\[[ xX]][ \\t]+)?)?");
    private static final Pattern TABLE_RULE = Pattern.compile("(?m)^\\|?[ \\t]*:?-{3,}:?[ \\t]*(?:\\|[ \\t]*:?-{3,}:?[ \\t]*)*\\|?[ \\t]*$\\n?");
    private static final Pattern LINK = Pattern.compile("!?(?<!\\\\)\\[((?:\\\\.|[^\\]\\\\])*)]\\([^()\\s]*(?:\\([^()\\s]*\\)[^()\\s]*)*(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern MARK = Pattern.compile("(?<!\\\\)(?:\\*\\*\\*|\\*\\*|~~|`)");
    private static final Pattern EM = Pattern.compile("(?<![\\\\*])\\*(?=[^\\s*])((?:\\\\.|[^*\\\\\\n])+?)(?<=\\S)\\*(?!\\*)");
    private static final Pattern ESCAPE = Pattern.compile("\\\\([\\\\`*_{}\\[\\]()#+\\-.!~|<>])");

    private MarkdownText() {}

    static String toPlain(String markdown) {
        if (markdown == null || markdown.isBlank()) return markdown;
        String s = FENCE.matcher(markdown).replaceAll("");
        s = TABLE_RULE.matcher(s).replaceAll("");
        s = BLOCK_PREFIX.matcher(s).replaceAll("");
        s = LINK.matcher(s).replaceAll("$1");
        s = MARK.matcher(s).replaceAll("");
        s = EM.matcher(s).replaceAll("$1");
        s = ESCAPE.matcher(s).replaceAll("$1");
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").strip();
    }
}
