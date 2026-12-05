package com.campuswatch.framework.web.json;

import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lightweight JSON codec facade for modules that must not depend directly on *Mapper types.
 */
public class JsonCodec {

    private final ObjectMapper delegate;

    public JsonCodec(ObjectMapper delegate) {
        this.delegate = delegate;
    }

    public String writeValueAsString(Object value) {
        try {
            return delegate.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON value", ex);
        }
    }

    public byte[] writeValueAsBytes(Object value) {
        try {
            return delegate.writeValueAsBytes(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON bytes", ex);
        }
    }

    public JsonNode valueToTree(Object value) {
        return delegate.valueToTree(value);
    }

    public <T> T readValue(String json, Class<T> targetType) {
        try {
            return delegate.readValue(json, targetType);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize JSON value", ex);
        }
    }

    public <T> List<T> readList(String json, Class<T> elementType) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return delegate.readValue(
                    json, delegate.getTypeFactory().constructCollectionType(List.class, elementType));
        } catch (Exception ex) {
            return List.of();
        }
    }

    public Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return delegate.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
