package com.kide.codegen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Shared canonical engineering graph ({@code kide.engineering-graph/1}).
 */
public record CanonicalEngineeringGraph(
        String format,
        String title,
        String subtitle,
        List<Node> nodes,
        List<Edge> edges) {
    public static final String FORMAT = "kide.engineering-graph/1";

    public static final Set<String> VALID_KINDS = Set.of(
            "root", "data", "operation", "device", "capability", "activity", "signal");

    public record Node(String id, String label, String description, int lane, String kind) {
        public Node {
            if (id == null || id.isBlank()) throw new GenerationException("Graph node id is required");
            if (label == null || label.isBlank()) throw new GenerationException("Graph node label is required");
            description = description == null ? "" : description;
            if (lane < 0 || lane > 2) throw new GenerationException("Graph node lane must be 0, 1, or 2");
            if (kind == null || !VALID_KINDS.contains(kind)) {
                throw new GenerationException("Invalid graph node kind: " + kind);
            }
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("label", label);
            m.put("description", description);
            m.put("lane", lane);
            m.put("kind", kind);
            return m;
        }
    }

    public record Edge(String from, String to, String label) {
        public Edge {
            if (from == null || from.isBlank()) throw new GenerationException("Graph edge from is required");
            if (to == null || to.isBlank()) throw new GenerationException("Graph edge to is required");
            if (label == null || label.isBlank()) throw new GenerationException("Graph edge label is required");
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", from);
            m.put("to", to);
            m.put("label", label);
            return m;
        }
    }

    public CanonicalEngineeringGraph {
        if (!FORMAT.equals(format)) {
            throw new GenerationException("Unsupported engineering graph format: " + format);
        }
        if (title == null || title.isBlank()) {
            throw new GenerationException("Engineering graph title is required");
        }
        subtitle = subtitle == null ? "" : subtitle;
        nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges"));
        if (nodes.isEmpty()) {
            throw new GenerationException("Engineering graph must contain at least one node");
        }
        Set<String> ids = new HashSet<>();
        for (Node node : nodes) {
            if (!ids.add(node.id())) {
                throw new GenerationException("Duplicate graph node ID: " + node.id());
            }
        }
        for (Edge edge : edges) {
            if (!ids.contains(edge.from()) || !ids.contains(edge.to())) {
                throw new GenerationException("Dangling graph edge: " + edge.from() + " -> " + edge.to());
            }
        }
    }

    public static CanonicalEngineeringGraph create(
            String title, String subtitle, List<Node> nodes, List<Edge> edges) {
        return new CanonicalEngineeringGraph(FORMAT, title, subtitle, nodes, edges);
    }

    public String toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("format", format);
        map.put("title", title);
        map.put("subtitle", subtitle);
        map.put("nodes", nodes.stream().map(Node::toMap).toList());
        map.put("edges", edges.stream().map(Edge::toMap).toList());
        return CanonicalJson.pretty(map) + "\n";
    }

    @SuppressWarnings("unchecked")
    public static CanonicalEngineeringGraph fromJson(String json) {
        try {
            Map<String, Object> root = CanonicalJson.parseObject(json);
            String format = reqString(root, "format");
            String title = reqString(root, "title");
            String subtitle = optString(root, "subtitle");
            List<Object> rawNodes = reqList(root, "nodes");
            List<Object> rawEdges = reqList(root, "edges");

            List<Node> nodes = new ArrayList<>();
            for (Object item : rawNodes) {
                Map<String, Object> m = (Map<String, Object>) item;
                Number laneNum = (Number) m.get("lane");
                if (laneNum == null) throw new GenerationException("Missing graph node lane");
                nodes.add(new Node(
                        reqString(m, "id"),
                        reqString(m, "label"),
                        optString(m, "description"),
                        laneNum.intValue(),
                        reqString(m, "kind")));
            }
            List<Edge> edges = new ArrayList<>();
            for (Object item : rawEdges) {
                Map<String, Object> m = (Map<String, Object>) item;
                edges.add(new Edge(
                        reqString(m, "from"),
                        reqString(m, "to"),
                        reqString(m, "label")));
            }
            return new CanonicalEngineeringGraph(format, title, subtitle, nodes, edges);
        } catch (GenerationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GenerationException("Invalid kide.engineering-graph/1 JSON: " + e.getMessage(), e);
        }
    }

    private static String reqString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (!(val instanceof String s) || s.isBlank()) {
            throw new GenerationException("Missing string field: " + key);
        }
        return s;
    }

    private static String optString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val instanceof String s ? s : "";
    }

    @SuppressWarnings("unchecked")
    private static List<Object> reqList(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (!(val instanceof List<?> list)) {
            throw new GenerationException("Missing array field: " + key);
        }
        return (List<Object>) list;
    }
}
