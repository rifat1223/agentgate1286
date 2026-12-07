package io.agentgate.gateway.registry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.RiskLevel;

/**
 * Turns an OpenAPI 3 document (YAML or JSON) into tool drafts (FR1): one tool per operation.
 * Path, query and JSON body fields are flattened into one input schema. The schema is closed
 * (additionalProperties=false) so agents cannot smuggle extra fields past the gateway.
 * Adapter: it adapts the OpenAPI model to the gateway's tool model.
 */
@Component
public class OpenApiImporter {

    public record ToolDraft(String name, String description, RiskLevel risk, boolean writeTool, String httpMethod,
                            String baseUrl, String pathTemplate, List<String> queryParams, List<String> bodyParams,
                            Map<String, Object> inputSchema) {
    }

    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

    @SuppressWarnings("unchecked")
    public List<ToolDraft> parse(String specText, String baseUrlOverride, RiskLevel defaultRisk) {
        Object loaded;
        try {
            loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(specText);
        } catch (RuntimeException e) {
            throw new BadRequestException("Not valid YAML or JSON: " + e.getMessage());
        }
        if (!(loaded instanceof Map<?, ?> root)) throw new BadRequestException("OpenAPI document must be an object");
        Map<String, Object> spec = (Map<String, Object>) root;
        String version = String.valueOf(spec.get("openapi"));
        if (!version.startsWith("3")) throw new BadRequestException("Only OpenAPI 3.x is supported (got " + version + ")");

        String baseUrl = baseUrlOverride;
        if ((baseUrl == null || baseUrl.isBlank()) && spec.get("servers") instanceof List<?> servers && !servers.isEmpty()
                && servers.get(0) instanceof Map<?, ?> first) {
            baseUrl = String.valueOf(first.get("url"));
        }
        if (baseUrl == null || baseUrl.isBlank()) throw new BadRequestException("No base URL: pass baseUrl or add servers[0].url");
        baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

        Map<String, Object> paths = asMap(spec.get("paths"));
        List<ToolDraft> drafts = new ArrayList<>();
        for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
            Map<String, Object> pathItem = asMap(pathEntry.getValue());
            List<Object> sharedParams = asList(pathItem.get("parameters"));
            for (Map.Entry<String, Object> opEntry : pathItem.entrySet()) {
                String method = opEntry.getKey().toLowerCase(Locale.ROOT);
                if (!METHODS.contains(method)) continue;
                drafts.add(toDraft(spec, baseUrl, pathEntry.getKey(), method, asMap(opEntry.getValue()), sharedParams,
                        defaultRisk));
            }
        }
        if (drafts.isEmpty()) throw new BadRequestException("The document has no operations");
        return drafts;
    }

    private ToolDraft toDraft(Map<String, Object> spec, String baseUrl, String path, String method,
                              Map<String, Object> op, List<Object> sharedParams, RiskLevel defaultRisk) {
        Map<String, Object> properties = new LinkedHashMap<>();
        Set<String> required = new LinkedHashSet<>();
        List<String> query = new ArrayList<>();
        List<String> body = new ArrayList<>();

        List<Object> params = new ArrayList<>(sharedParams);
        params.addAll(asList(op.get("parameters")));
        for (Object p : params) {
            Map<String, Object> param = resolve(spec, asMap(p), 0);
            String in = String.valueOf(param.get("in"));
            String name = String.valueOf(param.get("name"));
            if (!"path".equals(in) && !"query".equals(in)) continue; // headers and cookies are not agent-controlled
            Map<String, Object> schema = new LinkedHashMap<>(resolve(spec, asMap(param.get("schema")), 0));
            if (param.get("description") != null) schema.putIfAbsent("description", param.get("description"));
            properties.put(name, schema);
            if ("path".equals(in) || Boolean.TRUE.equals(param.get("required"))) required.add(name);
            if ("query".equals(in)) query.add(name);
        }

        Map<String, Object> requestBody = resolve(spec, asMap(op.get("requestBody")), 0);
        Map<String, Object> content = asMap(requestBody.get("content"));
        Map<String, Object> jsonBody = asMap(content.get("application/json"));
        if (!jsonBody.isEmpty()) {
            Map<String, Object> bodySchema = resolve(spec, asMap(jsonBody.get("schema")), 0);
            Map<String, Object> bodyProps = asMap(bodySchema.get("properties"));
            for (Map.Entry<String, Object> e : bodyProps.entrySet()) {
                properties.put(e.getKey(), resolve(spec, asMap(e.getValue()), 0));
                body.add(e.getKey());
            }
            for (Object r : asList(bodySchema.get("required"))) required.add(String.valueOf(r));
        }

        Map<String, Object> inputSchema = new LinkedHashMap<>();
        inputSchema.put("type", "object");
        inputSchema.put("properties", properties);
        inputSchema.put("required", new ArrayList<>(required));
        inputSchema.put("additionalProperties", false);

        String name = toolName(op.get("operationId"), method, path);
        String description = firstNonBlank(op.get("summary"), op.get("description"), method.toUpperCase(Locale.ROOT) + " " + path);
        boolean write = !"get".equals(method);
        RiskLevel risk = op.get("x-agentgate-risk") != null
                ? RiskLevel.parse(String.valueOf(op.get("x-agentgate-risk")), RiskLevel.MEDIUM)
                : defaultRisk != null ? defaultRisk : (write ? RiskLevel.MEDIUM : RiskLevel.LOW);
        return new ToolDraft(name, description, risk, write, method.toUpperCase(Locale.ROOT), baseUrl, path, query, body,
                inputSchema);
    }

    static String toolName(Object operationId, String method, String path) {
        String raw = operationId != null ? String.valueOf(operationId) : method + "_" + path;
        String cleaned = raw.replaceAll("[^A-Za-z0-9_-]", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    /** Resolves local "$ref": "#/components/..." pointers, up to a small depth to stop cycles. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> resolve(Map<String, Object> spec, Map<String, Object> node, int depth) {
        if (depth > 8 || !(node.get("$ref") instanceof String ref)) return node;
        if (!ref.startsWith("#/")) throw new BadRequestException("Only local $ref values are supported: " + ref);
        Object current = spec;
        for (String part : ref.substring(2).split("/")) {
            if (!(current instanceof Map<?, ?> m)) throw new BadRequestException("Broken $ref " + ref);
            current = ((Map<String, Object>) m).get(part.replace("~1", "/").replace("~0", "~"));
        }
        return resolve(spec, asMap(current), depth + 1);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    private static String firstNonBlank(Object... values) {
        for (Object v : values) {
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v);
        }
        return "";
    }
}
