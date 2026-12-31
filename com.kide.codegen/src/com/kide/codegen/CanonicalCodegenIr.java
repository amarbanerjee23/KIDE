package com.kide.codegen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared canonical semantic code generation IR ({@code kide.codegen-ir/1}).
 */
public record CanonicalCodegenIr(
        String format,
        String version,
        String candidateId,
        String candidateName,
        String candidateFingerprint,
        List<ControlNode> nodes,
        String fingerprint) {
    public static final String FORMAT = "kide.codegen-ir/1";
    public static final String CODEGEN_VERSION = "kide-codegen 1.0.0";

    public record Parameter(String name, String type) {
        public Parameter {
            name = requireNonBlank(name, "parameter.name");
            type = requireNonBlank(type, "parameter.type");
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("type", type);
            return m;
        }
    }

    public record Signal(String name, List<Parameter> parameters) {
        public Signal {
            name = requireNonBlank(name, "signal.name");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "signal.parameters"));
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("parameters", parameters.stream().map(Parameter::toMap).toList());
            return m;
        }
    }

    public record ControlNode(
            String name,
            String componentInterface,
            List<Signal> commands,
            List<Signal> events,
            List<Signal> responses,
            List<Signal> alarms) {
        public ControlNode {
            name = requireNonBlank(name, "node.name");
            componentInterface = requireNonBlank(componentInterface, "node.componentInterface");
            commands = List.copyOf(Objects.requireNonNull(commands, "node.commands"));
            events = List.copyOf(Objects.requireNonNull(events, "node.events"));
            responses = List.copyOf(Objects.requireNonNull(responses, "node.responses"));
            alarms = List.copyOf(Objects.requireNonNull(alarms, "node.alarms"));
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("componentInterface", componentInterface);
            m.put("commands", commands.stream().map(Signal::toMap).toList());
            m.put("events", events.stream().map(Signal::toMap).toList());
            m.put("responses", responses.stream().map(Signal::toMap).toList());
            m.put("alarms", alarms.stream().map(Signal::toMap).toList());
            return m;
        }
    }

    public CanonicalCodegenIr {
        format = requireNonBlank(format, "format");
        version = requireNonBlank(version, "version");
        candidateId = requireNonBlank(candidateId, "candidateId");
        candidateName = requireNonBlank(candidateName, "candidateName");
        candidateFingerprint = requireSha256(candidateFingerprint, "candidateFingerprint");
        nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
        fingerprint = requireSha256(fingerprint, "fingerprint");
        if (!FORMAT.equals(format)) {
            throw new GenerationException("Unsupported codegen IR format: " + format);
        }
        if (nodes.isEmpty()) {
            throw new GenerationException("Codegen IR must declare at least one control node");
        }
        String expected = computeFingerprint(
                format, version, candidateId, candidateName, candidateFingerprint, nodes);
        if (!expected.equals(fingerprint)) {
            throw new GenerationException(
                    "Codegen IR fingerprint does not match canonical model content");
        }
    }

    public static CanonicalCodegenIr create(
            String version,
            String candidateId,
            String candidateName,
            String candidateFingerprint,
            List<ControlNode> nodes) {
        String fp = computeFingerprint(
                FORMAT, version, candidateId, candidateName, candidateFingerprint, nodes);
        return new CanonicalCodegenIr(
                FORMAT, version, candidateId, candidateName, candidateFingerprint, nodes, fp);
    }

    public static String computeFingerprint(
            String format,
            String version,
            String candidateId,
            String candidateName,
            String candidateFingerprint,
            List<ControlNode> nodes) {
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("format", format);
        material.put("version", version);
        material.put("candidateId", candidateId);
        material.put("candidateName", candidateName);
        material.put("candidateFingerprint", candidateFingerprint);
        material.put("nodes", nodes.stream().map(ControlNode::toMap).toList());
        return GenerationHashes.sha256(CanonicalJson.canonical(material));
    }

    public String toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("format", format);
        map.put("version", version);
        map.put("candidateId", candidateId);
        map.put("candidateName", candidateName);
        map.put("candidateFingerprint", candidateFingerprint);
        map.put("nodes", nodes.stream().map(ControlNode::toMap).toList());
        map.put("fingerprint", fingerprint);
        return CanonicalJson.pretty(map) + "\n";
    }

    public static CanonicalCodegenIr fromJson(String json) {
        try {
            Map<String, Object> root = CanonicalJson.parseObject(json);
            String format = reqString(root, "format");
            String version = reqString(root, "version");
            String candidateId = reqString(root, "candidateId");
            String candidateName = reqString(root, "candidateName");
            String candidateFingerprint = reqString(root, "candidateFingerprint");
            String fingerprint = reqString(root, "fingerprint");
            List<Object> rawNodes = reqList(root, "nodes");
            List<ControlNode> nodes = new ArrayList<>();
            for (Object item : rawNodes) {
                Map<String, Object> nodeMap = asObject(item, "node");
                nodes.add(new ControlNode(
                        reqString(nodeMap, "name"),
                        reqString(nodeMap, "componentInterface"),
                        parseSignals(reqList(nodeMap, "commands")),
                        parseSignals(reqList(nodeMap, "events")),
                        parseSignals(reqList(nodeMap, "responses")),
                        parseSignals(reqList(nodeMap, "alarms"))));
            }
            return new CanonicalCodegenIr(
                    format, version, candidateId, candidateName,
                    candidateFingerprint, nodes, fingerprint);
        } catch (GenerationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GenerationException("Invalid kide.codegen-ir/1 JSON: " + e.getMessage(), e);
        }
    }

    private static List<Signal> parseSignals(List<Object> raw) {
        List<Signal> out = new ArrayList<>();
        for (Object item : raw) {
            Map<String, Object> sigMap = asObject(item, "signal");
            List<Object> rawParams = reqList(sigMap, "parameters");
            List<Parameter> params = new ArrayList<>();
            for (Object p : rawParams) {
                Map<String, Object> pMap = asObject(p, "parameter");
                params.add(new Parameter(reqString(pMap, "name"), reqString(pMap, "type")));
            }
            out.add(new Signal(reqString(sigMap, "name"), params));
        }
        return out;
    }

    private static String reqString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (!(val instanceof String s) || s.isBlank()) {
            throw new GenerationException("Missing or blank string field: " + key);
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> reqList(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (!(val instanceof List<?> list)) {
            throw new GenerationException("Missing array field: " + key);
        }
        return (List<Object>) list;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value, String name) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new GenerationException("Expected JSON object for " + name);
        }
        return (Map<String, Object>) map;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new GenerationException(field + " is required");
        }
        return value;
    }

    private static String requireSha256(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new GenerationException(field + " must be a 64-character lowercase SHA-256 hex string");
        }
        return value;
    }
}
