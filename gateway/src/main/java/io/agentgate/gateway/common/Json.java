package io.agentgate.gateway.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

/**
 * Thin wrapper over Spring Boot's Jackson 3 mapper. The rest of the code works on plain
 * Map/List trees so it does not depend on Jackson's tree API.
 */
@Component
public class Json {

    private final ObjectMapper mapper;

    public Json(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }

    public <T> T read(String text, Class<T> type) {
        return mapper.readValue(text, type);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> readMap(String text) {
        if (text == null || text.isBlank()) return new LinkedHashMap<>();
        Object value = mapper.readValue(text, Object.class);
        if (value instanceof Map<?, ?> m) return (Map<String, Object>) m;
        throw new BadRequestException("Expected a JSON object");
    }

    public Object readAny(String text) {
        return mapper.readValue(text, Object.class);
    }

    @SuppressWarnings("unchecked")
    public List<Object> readList(String text) {
        Object value = mapper.readValue(text, Object.class);
        if (value instanceof List<?> l) return (List<Object>) l;
        throw new BadRequestException("Expected a JSON array");
    }

    public <T> T convert(Object value, Class<T> type) {
        return mapper.convertValue(value, type);
    }
}
