package com.kide.codegen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public record CanonicalCodegenIr(
        String format,
        String version,
        String candidateId,
        String candidateName,
        String candidateFingerprint,
        List<CodegenNode> nodes,
        String fingerprint) {
    public static final String FORMAT = "kide.codegen-ir/1";

    public record CodegenParameter(String name, String type) {
        public CodegenParameter {
            name = requireNonBlank(name, "parameter.name");
            type = requireNonBlank(type, "parameter.type");
        }
    }

    public record CodegenSignal(String name, List<CodegenParameter> parameters) {
        public CodegenSignal {
            name = requireNonBlank(name, "signal.name");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        }
    }

    public record CodegenNode(
            String name,
            String componentInterface,
            List<CodegenSignal> commands,
            List<CodegenSignal> events,
            List<CodegenSignal> responses,
            List<CodegenSignal> alarms) {
        public CodegenNode {
            name = requireNonBlank(name, "node.name");
            componentInterface = requireNonBlank(componentInterface, "node.componentInterface");
            commands = List.copyOf(Objects.requireNonNull(commands, "commands"));
            events = List.copyOf(Objects.requireNonNull(events, "events"));
            responses = List.copyOf(Objects.requireNonNull(responses, "responses"));
            alarms = List.copyOf(Objects.requireNonNull(alarms, "alarms"));
        }
    }

    public CanonicalCodegenIr {
        if (!FORMAT.equals(format)) {
            throw new GenerationException(
                    "Unsupported codegen IR format: expected '" + FORMAT + "'");
        }
        version = requireNonBlank(version, "version");
        candidateId = requireNonBlank(candidateId, "candidateId");
        candidateName = requireNonBlank(candidateName, "candidateName");
        candidateFingerprint = requireSha256(candidateFingerprint, "candidateFingerprint");
        nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
        if (nodes.isEmpty()) {
            throw new GenerationException("Codegen IR must contain at least one control node");
        }
        Set<String> seen = new HashSet<>();
        for (CodegenNode node : nodes) {
            if (!seen.add(node.name())) {
                throw new GenerationException(
                        "Duplicate control node '" + node.name() + "' in codegen IR");
            }
        }
        fingerprint = requireSha256(fingerprint, "fingerprint");
        String expected = computeFingerprint(
                format, version, candidateId, candidateName, candidateFingerprint, nodes);
        if (!fingerprint.equals(expected)) {
            throw new GenerationException(
                    "Codegen IR fingerprint does not match canonical IR content");
        }
    }

    public static String computeFingerprint(
            String format,
            String version,
            String candidateId,
            String candidateName,
            String candidateFingerprint,
            List<CodegenNode> nodes) {
        Map<String, Object> material = new LinkedHashMap<>();
        material.put("format", format);
        material.put("version", version);
        material.put("candidateId", candidateId);
        material.put("candidateName", candidateName);
        material.put("candidateFingerprint", candidateFingerprint);
        material.put("nodes", nodes.stream().map(CanonicalCodegenIr::nodeToMap).toList());
        return GenerationHashes.sha256(CanonicalJson.stringify(material));
    }

    public static CanonicalCodegenIr fromJson(String json) {
        Objects.requireNonNull(json, "json");
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            throw new GenerationException("Codegen IR is not valid JSON: " + e.getMessage(), e);
        }
        if (!parsed.isJsonObject()) {
            throw new GenerationException("Codegen IR must be a JSON object");
        }
        JsonObject root = parsed.getAsJsonObject();
        String format = requiredString(root, "format");
        String version = requiredString(root, "version");
        String candidateId = requiredString(root, "candidateId");
        String candidateName = requiredString(root, "candidateName");
        String candidateFingerprint = requiredString(root, "candidateFingerprint");
        String fingerprint = requiredString(root, "fingerprint");

        JsonArray rawNodes = requiredArray(root, "nodes");
        List<CodegenNode> nodes = new ArrayList<>();
        for (JsonElement element : rawNodes) {
            if (!element.isJsonObject()) {
                throw new GenerationException("Codegen IR node must be a JSON object");
            }
            JsonObject obj = element.getAsJsonObject();
            nodes.add(new CodegenNode(
                    requiredString(obj, "name"),
                    requiredString(obj, "componentInterface"),
                    parseSignals(requiredArray(obj, "commands")),
                    parseSignals(requiredArray(obj, "events")),
                    parseSignals(requiredArray(obj, "responses")),
                    parseSignals(requiredArray(obj, "alarms"))));
        }
        return new CanonicalCodegenIr(
                format,
                version,
                candidateId,
                candidateName,
                candidateFingerprint,
                nodes,
                fingerprint);
    }

    private static List<CodegenSignal> parseSignals(JsonArray array) {
        List<CodegenSignal> signals = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                throw new GenerationException("Codegen signal must be a JSON object");
            }
            JsonObject obj = element.getAsJsonObject();
            JsonArray rawParams = requiredArray(obj, "parameters");
            List<CodegenParameter> parameters = new ArrayList<>();
            for (JsonElement p : rawParams) {
                if (!p.isJsonObject()) {
                    throw new GenerationException("Codegen parameter must be a JSON object");
                }
                JsonObject paramObj = p.getAsJsonObject();
                parameters.add(new CodegenParameter(
                        requiredString(paramObj, "name"),
                        requiredString(paramObj, "type")));
            }
            signals.add(new CodegenSignal(requiredString(obj, "name"), parameters));
        }
        return signals;
    }

    private static Map<String, Object> nodeToMap(CodegenNode node) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", node.name());
        map.put("componentInterface", node.componentInterface());
        map.put("commands", signalsToList(node.commands()));
        map.put("events", signalsToList(node.events()));
        map.put("responses", signalsToList(node.responses()));
        map.put("alarms", signalsToList(node.alarms()));
        return map;
    }

    private static List<Map<String, Object>> signalsToList(List<CodegenSignal> signals) {
        return signals.stream().map(sig -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", sig.name());
            map.put("parameters", sig.parameters().stream().map(param -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("name", param.name());
                p.put("type", param.type());
                return p;
            }).toList());
            return map;
        }).toList();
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

    private static String requireSha256(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new GenerationException(field + " must be a lowercase SHA-256 hex digest");
        }
        return value;
    }
}
