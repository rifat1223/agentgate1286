package io.agentgate.gateway.common;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The result of a tool call in MCP shape: a list of content blocks plus an error flag.
 * Immutable; guards that change a result (redaction, truncation) build a new one.
 */
public record ToolResult(List<Map<String, Object>> content, boolean isError, Map<String, Object> structuredContent) {

    public ToolResult {
        content = content == null ? List.of() : List.copyOf(content);
        // Map.copyOf would reject null values, which JSON results can contain.
        structuredContent = structuredContent == null ? null
                : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(structuredContent));
    }

    public static ToolResult text(String text) {
        return new ToolResult(List.of(textBlock(text)), false, null);
    }

    public static ToolResult error(String text) {
        return new ToolResult(List.of(textBlock(text)), true, null);
    }

    public static ToolResult error(String text, Map<String, Object> structured) {
        return new ToolResult(List.of(textBlock(text)), true, structured);
    }

    public static Map<String, Object> textBlock(String text) {
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("type", "text");
        block.put("text", text);
        return block;
    }

    /** All text blocks joined, used for audit summaries and size checks. */
    public String allText() {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> block : content) {
            Object t = block.get("text");
            if (t != null) {
                if (!sb.isEmpty()) sb.append('\n');
                sb.append(t);
            }
        }
        return sb.toString();
    }

    /** Returns a copy whose text blocks have been transformed by the given function. */
    public ToolResult mapText(java.util.function.UnaryOperator<String> fn) {
        List<Map<String, Object>> out = new ArrayList<>(content.size());
        for (Map<String, Object> block : content) {
            if ("text".equals(block.get("type")) && block.get("text") instanceof String s) {
                Map<String, Object> copy = new LinkedHashMap<>(block);
                copy.put("text", fn.apply(s));
                out.add(copy);
            } else {
                out.add(block);
            }
        }
        return new ToolResult(out, isError, structuredContent);
    }

    public ToolResult withStructuredContent(Map<String, Object> structured) {
        return new ToolResult(content, isError, structured);
    }
}
