package com.kide.codegen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public record CanonicalEngineeringGraph(
        String format,
        String title,
        String subtitle,
        List<GraphNode> nodes,
        List<GraphEdge> edges) {
    public static final String FORMAT = "kide.engineering-graph/1";

    public enum NodeKind {
        ROOT("root"),
        DATA("data"),
        OPERATION("operation"),
        DEVICE("device"),
        CAPABILITY("capability"),
        ACTIVITY("activity"),
        SIGNAL("signal");

        private final String wire;

        NodeKind(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        public static NodeKind fromWire(String value) {
            if (value == null) {
                throw new GenerationException("Engineering graph node kind is required");
            }
            for (NodeKind kind : values()) {
                if (kind.wire.equals(value)) {
                    return kind;
                }
            }
            throw new GenerationException("Invalid engineering graph node kind: " + value);
        }
    }

    public record GraphNode(
            String id,
            String label,
            String description,
            int lane,
            NodeKind kind) {
        public GraphNode {
            id = requireNonBlank(id, "node.id");
            label = requireNonBlank(label, "node.label");
            description = Objects.requireNonNull(description, "node.description");
            if (lane < 0 || lane > 2) {
                throw new GenerationException("Engineering graph node lane must be 0, 1, or 2");
            }
            kind = Objects.requireNonNull(kind, "node.kind");
        }
    }

    public record GraphEdge(String from, String to, String label) {
        public GraphEdge {
            from = requireNonBlank(from, "edge.from");
            to = requireNonBlank(to, "edge.to");
            label = requireNonBlank(label, "edge.label");
        }
    }

    public CanonicalEngineeringGraph {
        if (!FORMAT.equals(format)) {
            throw new GenerationException(
                    "Unsupported engineering graph format: expected '" + FORMAT + "'");
        }
        title = requireNonBlank(title, "title");
        subtitle = Objects.requireNonNull(subtitle, "subtitle");
        nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges"));
        if (nodes.isEmpty()) {
            throw new GenerationException("Engineering graph must contain at least one node");
        }
        Set<String> ids = new HashSet<>();
        for (GraphNode node : nodes) {
            if (!ids.add(node.id())) {
                throw new GenerationException(
                        "Cannot export standard models with duplicate source element IDs: " + node.id());
            }
        }
        for (GraphEdge edge : edges) {
            if (!ids.contains(edge.from()) || !ids.contains(edge.to())) {
                throw new GenerationException(
                        "Cannot export standard models with dangling relationships");
            }
        }
    }

    public static CanonicalEngineeringGraph of(
            String title,
            String subtitle,
            List<GraphNode> nodes,
            List<GraphEdge> edges) {
        return new CanonicalEngineeringGraph(FORMAT, title, subtitle, nodes, edges);
    }

    public static CanonicalEngineeringGraph fromJson(String json) {
        Objects.requireNonNull(json, "json");
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            throw new GenerationException("Engineering graph is not valid JSON: " + e.getMessage(), e);
        }
        if (!parsed.isJsonObject()) {
            throw new GenerationException("Engineering graph must be a JSON object");
        }
        JsonObject root = parsed.getAsJsonObject();
        String format = requiredString(root, "format");
        String title = requiredString(root, "title");
        String subtitle = requiredString(root, "subtitle");

        JsonArray rawNodes = requiredArray(root, "nodes");
        List<GraphNode> nodes = new ArrayList<>();
        for (JsonElement element : rawNodes) {
            if (!element.isJsonObject()) {
                throw new GenerationException("Engineering graph node must be a JSON object");
            }
            JsonObject obj = element.getAsJsonObject();
            JsonElement laneEl = obj.get("lane");
            if (laneEl == null || !laneEl.isJsonPrimitive() || !laneEl.getAsJsonPrimitive().isNumber()) {
                throw new GenerationException("Engineering graph node lane must be an integer");
            }
            nodes.add(new GraphNode(
                    requiredString(obj, "id"),
                    requiredString(obj, "label"),
                    requiredString(obj, "description"),
                    laneEl.getAsInt(),
                    NodeKind.fromWire(requiredString(obj, "kind"))));
        }

        JsonArray rawEdges = requiredArray(root, "edges");
        List<GraphEdge> edges = new ArrayList<>();
        for (JsonElement element : rawEdges) {
            if (!element.isJsonObject()) {
                throw new GenerationException("Engineering graph edge must be a JSON object");
            }
            JsonObject obj = element.getAsJsonObject();
            edges.add(new GraphEdge(
                    requiredString(obj, "from"),
                    requiredString(obj, "to"),
                    requiredString(obj, "label")));
        }

        return new CanonicalEngineeringGraph(format, title, subtitle, nodes, edges);
    }

    private static String requiredString(JsonObject obj, String field) {
        JsonElement element = obj.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new GenerationException("Missing required string field '" + field + "'");
        }
        return element.getAsString();
    }

    private static JsonArray requiredArray(JsonObject obj, String field) {
        JsonElement element = obj.get(field);
        if (element == null || !element.isJsonArray()) {
            throw new GenerationException("Missing required array field '" + field + "'");
        }
        return element.getAsJsonArray();
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new GenerationException(field + " is required");
        }
        return value;
    }
}
