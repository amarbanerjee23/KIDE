package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Dual-runtime canonical code generator that renders byte-identical deployment
 * artifacts and manifests to KIDE-webapp-lovable for all four targets:
 * {@code java}, {@code ros2-python}, {@code iec61131-st}, and {@code zetta-node}.
 */
public final class CanonicalCodegenRenderer {
    public static final List<String> SUPPORTED_TARGETS = List.of(
            "java", "ros2-python", "iec61131-st", "zetta-node");

    private static final Set<String> JAVA_KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
            "class", "const", "continue", "default", "do", "double", "else", "enum",
            "extends", "final", "finally", "float", "for", "goto", "if", "implements",
            "import", "instanceof", "int", "interface", "long", "native", "new", "package",
            "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient",
            "try", "void", "volatile", "while");

    private final GenerationTargetRegistry registry;

    public CanonicalCodegenRenderer() {
        this(GenerationTargetRegistry.defaults());
    }

    public CanonicalCodegenRenderer(GenerationTargetRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    public record RenderedArtifact(
            String path,
            String mediaType,
            String content,
            int bytes,
            String sha256) { }

    public record RenderedBundle(
            String target,
            String targetVersion,
            String label,
            String generator,
            String modelFingerprint,
            String bundleFingerprint,
            List<RenderedArtifact> artifacts) { }

    public RenderedBundle generate(CanonicalCodegenIr model, String targetId) {
        Objects.requireNonNull(model, "model");
        GenerationTarget target = registry.require(targetId);

        List<RenderedArtifact> rawArtifacts = switch (targetId) {
            case "java" -> javaArtifacts(model);
            case "ros2-python" -> ros2Artifacts(model);
            case "iec61131-st" -> plcArtifacts(model);
            case "zetta-node" -> zettaArtifacts(model);
            default -> throw new GenerationException("Unsupported canonical IR target: " + targetId);
        };

        Set<String> seenPaths = new HashSet<>();
        List<RenderedArtifact> validated = new ArrayList<>();
        for (RenderedArtifact entry : rawArtifacts) {
            GeneratedArtifact checked = target.generate(
                    model.candidateName(),
                    "canonical-ir-v1",
                    entry.path(),
                    entry.content());
            if (!seenPaths.add(checked.path())) {
                throw new GenerationException("Duplicate generated path: " + checked.path());
            }
            byte[] utf8 = checked.bytes();
            String hash = GenerationHashes.sha256(utf8);
            validated.add(new RenderedArtifact(
                    checked.path(),
                    entry.mediaType(),
                    entry.content(),
                    utf8.length,
                    hash));
        }

        List<Map<String, Object>> artifactManifest = validated.stream()
                .map(a -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("path", a.path());
                    m.put("mediaType", a.mediaType());
                    m.put("bytes", a.bytes());
                    m.put("sha256", a.sha256());
                    return m;
                })
                .toList();

        Map<String, Object> bundleMaterial = new LinkedHashMap<>();
        bundleMaterial.put("target", targetId);
        bundleMaterial.put("targetVersion", target.version());
        bundleMaterial.put("generator", CanonicalCodegenIr.CODEGEN_VERSION);
        bundleMaterial.put("modelFingerprint", model.fingerprint());
        bundleMaterial.put("artifacts", artifactManifest);

        String bundleFingerprint = GenerationHashes.sha256(CanonicalJson.canonical(bundleMaterial));
        return new RenderedBundle(
                targetId,
                target.version(),
                targetLabel(targetId),
                CanonicalCodegenIr.CODEGEN_VERSION,
                model.fingerprint(),
                bundleFingerprint,
                List.copyOf(validated));
    }

    public static String targetLabel(String targetId) {
        return switch (targetId) {
            case "java" -> "Java Controller";
            case "ros2-python" -> "ROS 2 Python";
            case "iec61131-st" -> "IEC 61131-3 Structured Text";
            case "zetta-node" -> "Zetta Node.js";
            default -> throw new GenerationException("Unsupported target: " + targetId);
        };
    }

    private static List<RenderedArtifact> javaArtifacts(CanonicalCodegenIr model) {
        String className = javaClassName(model.candidateName());
        List<String> lines = new ArrayList<>();
        lines.add("// Generated by KIDE from an approved semantic control model.");
        lines.add("// Candidate fingerprint: " + model.candidateFingerprint());
        lines.add("package com.kide.generated;");
        lines.add("");
        lines.add("import java.util.Collections;");
        lines.add("import java.util.LinkedHashMap;");
        lines.add("import java.util.Map;");
        lines.add("import java.util.Objects;");
        lines.add("import java.util.function.BiConsumer;");
        lines.add("");
        lines.add("public final class " + className + " {");
        lines.add("    public static final String CANDIDATE_NAME = \"" + javaStringLiteral(model.candidateName()) + "\";");
        lines.add("    public static final String CANDIDATE_FINGERPRINT = \"" + javaStringLiteral(model.candidateFingerprint()) + "\";");
        lines.add("    public static final String MODEL_FINGERPRINT = \"" + javaStringLiteral(model.fingerprint()) + "\";");
        lines.add("");
        lines.add("    private final BiConsumer<String, Map<String, Object>> commandDispatcher;");
        lines.add("    private final BiConsumer<String, Map<String, Object>> signalListener;");
        lines.add("");
        lines.add("    public " + className + "(");
        lines.add("            BiConsumer<String, Map<String, Object>> commandDispatcher,");
        lines.add("            BiConsumer<String, Map<String, Object>> signalListener) {");
        lines.add("        this.commandDispatcher = Objects.requireNonNull(commandDispatcher, \"commandDispatcher\");");
        lines.add("        this.signalListener = Objects.requireNonNull(signalListener, \"signalListener\");");
        lines.add("    }");
        lines.add("");

        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            for (CanonicalCodegenIr.Signal command : node.commands()) {
                String method = javaIdentifier("send_" + node.name() + "_" + command.name());
                String key = node.componentInterface() + "." + command.name();
                String args = command.parameters().stream()
                        .map(p -> javaType(p.type()) + " " + javaIdentifier(p.name()))
                        .collect(Collectors.joining(", "));
                lines.add("    public void " + method + "(" + args + ") {");
                lines.add("        Map<String, Object> payload = new LinkedHashMap<>();");
                for (CanonicalCodegenIr.Parameter parameter : command.parameters()) {
                    lines.add("        payload.put(\"" + javaStringLiteral(parameter.name()) + "\", " + javaIdentifier(parameter.name()) + ");");
                }
                lines.add("        commandDispatcher.accept(\"" + javaStringLiteral(key) + "\", Collections.unmodifiableMap(payload));");
                lines.add("    }");
                lines.add("");
            }
            appendJavaSignalHandlers(lines, node, "event", node.events());
            appendJavaSignalHandlers(lines, node, "response", node.responses());
            appendJavaSignalHandlers(lines, node, "alarm", node.alarms());
        }

        lines.add("}");
        lines.add("");

        return List.of(artifact(
                "java/com/kide/generated/" + className + ".java",
                "text/x-java-source",
                String.join("\n", lines)));
    }

    private static void appendJavaSignalHandlers(
            List<String> lines,
            CanonicalCodegenIr.ControlNode node,
            String category,
            List<CanonicalCodegenIr.Signal> signals) {
        for (CanonicalCodegenIr.Signal item : signals) {
            String method = javaIdentifier("on_" + node.name() + "_" + item.name());
            lines.add("    public void " + method + "(Map<String, Object> payload) {");
            lines.add("        signalListener.accept(\"" + javaStringLiteral(category + ":" + item.name())
                    + "\", payload == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payload)));");
            lines.add("    }");
            lines.add("");
        }
    }

    private static List<RenderedArtifact> ros2Artifacts(CanonicalCodegenIr model) {
        String packageName = "kide_" + safeIdentifier(model.candidateName(), false);
        String stripped = model.candidateName().replaceAll("[^A-Za-z0-9]+", "");
        String className = (stripped.isEmpty() ? "Generated" : stripped) + "Controller";

        List<String> nodeLines = new ArrayList<>();
        nodeLines.add("\"\"\"Generated by KIDE from an approved semantic control model.\"\"\"");
        nodeLines.add("from __future__ import annotations");
        nodeLines.add("");
        nodeLines.add("import json");
        nodeLines.add("import rclpy");
        nodeLines.add("from rclpy.node import Node");
        nodeLines.add("from std_msgs.msg import String");
        nodeLines.add("");
        nodeLines.add("");
        nodeLines.add("class " + className + "(Node):");
        nodeLines.add("    def __init__(self) -> None:");
        nodeLines.add("        super().__init__(\"" + safeIdentifier(model.candidateName(), false) + "\")");
        nodeLines.add("        self._publishers: dict[str, object] = {}");

        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            for (CanonicalCodegenIr.Signal command : node.commands()) {
                String key = node.componentInterface() + "." + command.name();
                String attr = safeIdentifier(node.name() + "_" + command.name() + "_publisher", false);
                String topic = "/" + safeIdentifier(node.componentInterface(), false)
                        + "/command/" + safeIdentifier(command.name(), false);
                nodeLines.add("        self." + attr + " = self.create_publisher(String, \"" + topic + "\", 10)");
                nodeLines.add("        self._publishers[\"" + key + "\"] = self." + attr);
            }
            List<CanonicalCodegenIr.Signal> combined = new ArrayList<>();
            combined.addAll(node.events());
            combined.addAll(node.responses());
            combined.addAll(node.alarms());
            for (CanonicalCodegenIr.Signal event : combined) {
                String method = safeIdentifier("on_" + node.name() + "_" + event.name(), false);
                String category = hasSignal(node.alarms(), event.name())
                        ? "alarm"
                        : hasSignal(node.responses(), event.name()) ? "response" : "event";
                String topic = "/" + safeIdentifier(node.componentInterface(), false)
                        + "/" + category + "/" + safeIdentifier(event.name(), false);
                nodeLines.add("        self.create_subscription(String, \"" + topic + "\", self." + method + ", 10)");
            }
        }

        nodeLines.add("");
        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            for (CanonicalCodegenIr.Signal command : node.commands()) {
                String method = safeIdentifier("send_" + node.name() + "_" + command.name(), false);
                String key = node.componentInterface() + "." + command.name();
                String args = command.parameters().stream()
                        .map(p -> safeIdentifier(p.name(), false) + ": " + pythonType(p.type()))
                        .collect(Collectors.joining(", "));
                String payload = command.parameters().stream()
                        .map(p -> "\"" + p.name() + "\": " + safeIdentifier(p.name(), false))
                        .collect(Collectors.joining(", "));
                nodeLines.add("    def " + method + "(self" + (args.isEmpty() ? "" : ", " + args) + ") -> None:");
                nodeLines.add("        message = String()");
                nodeLines.add("        message.data = json.dumps({" + payload + "}, sort_keys=True, default=str)");
                nodeLines.add("        self._publishers[\"" + key + "\"].publish(message)");
                nodeLines.add("");
            }
            List<CanonicalCodegenIr.Signal> combined = new ArrayList<>();
            combined.addAll(node.events());
            combined.addAll(node.responses());
            combined.addAll(node.alarms());
            for (CanonicalCodegenIr.Signal event : combined) {
                String method = safeIdentifier("on_" + node.name() + "_" + event.name(), false);
                nodeLines.add("    def " + method + "(self, message: String) -> None:");
                nodeLines.add("        self.get_logger().info(\"" + event.name() + ": %s\" % message.data)");
                nodeLines.add("");
            }
        }

        nodeLines.add("");
        nodeLines.add("def main(args=None) -> None:");
        nodeLines.add("    rclpy.init(args=args)");
        nodeLines.add("    node = " + className + "()");
        nodeLines.add("    try:");
        nodeLines.add("        rclpy.spin(node)");
        nodeLines.add("    finally:");
        nodeLines.add("        node.destroy_node()");
        nodeLines.add("        rclpy.shutdown()");
        nodeLines.add("");
        nodeLines.add("");
        nodeLines.add("if __name__ == \"__main__\":");
        nodeLines.add("    main()");
        nodeLines.add("");

        String setup = String.join("\n", List.of(
                "from setuptools import setup",
                "",
                "package_name = \"" + packageName + "\"",
                "",
                "setup(",
                "    name=package_name,",
                "    version=\"1.0.0\",",
                "    packages=[package_name],",
                "    data_files=[",
                "        ('share/ament_index/resource_index/packages', ['resource/' + package_name]),",
                "        ('share/' + package_name, ['package.xml']),",
                "    ],",
                "    install_requires=['setuptools'],",
                "    zip_safe=True,",
                "    description=\"KIDE generated ROS 2 controller for " + model.candidateName() + "\",",
                "    license='Apache-2.0',",
                "    entry_points={",
                "        'console_scripts': [",
                "            'controller = " + packageName + ".controller:main',",
                "        ],",
                "    },",
                ")",
                ""));

        String packageXml = String.join("\n", List.of(
                "<?xml version=\"1.0\"?>",
                "<package format=\"3\">",
                "  <name>" + packageName + "</name>",
                "  <version>1.0.0</version>",
                "  <description>KIDE generated ROS 2 controller for " + model.candidateName() + "</description>",
                "  <maintainer email=\"engineering@example.invalid\">KIDE Generated</maintainer>",
                "  <license>Apache-2.0</license>",
                "  <buildtool_depend>ament_python</buildtool_depend>",
                "  <exec_depend>rclpy</exec_depend>",
                "  <exec_depend>std_msgs</exec_depend>",
                "</package>",
                ""));

        String setupCfg = String.join("\n", List.of(
                "[develop]",
                "script_dir=$base/lib/" + packageName,
                "[install]",
                "install_scripts=$base/lib/" + packageName,
                ""));

        return List.of(
                artifact("ros2/" + packageName + "/package.xml", "application/xml", packageXml),
                artifact("ros2/" + packageName + "/setup.py", "text/x-python", setup),
                artifact("ros2/" + packageName + "/setup.cfg", "text/plain", setupCfg),
                artifact("ros2/" + packageName + "/resource/" + packageName, "text/plain", ""),
                artifact("ros2/" + packageName + "/" + packageName + "/__init__.py", "text/x-python", ""),
                artifact("ros2/" + packageName + "/" + packageName + "/controller.py", "text/x-python",
                        String.join("\n", nodeLines)));
    }

    private static List<RenderedArtifact> plcArtifacts(CanonicalCodegenIr model) {
        List<String> lines = new ArrayList<>();
        lines.add("(* Generated by KIDE from an approved semantic control model. *)");
        lines.add("(* Candidate fingerprint: " + model.candidateFingerprint() + " *)");
        lines.add("");

        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            String fb = "FB_" + safeIdentifier(node.name(), true);
            lines.add("FUNCTION_BLOCK " + fb);
            lines.add("VAR_INPUT");
            for (CanonicalCodegenIr.Signal command : node.commands()) {
                lines.add("    CMD_" + safeIdentifier(command.name(), true) + " : BOOL;");
                for (CanonicalCodegenIr.Parameter parameter : command.parameters()) {
                    lines.add("    " + safeIdentifier(command.name() + "_" + parameter.name(), true)
                            + " : " + stType(parameter.type()) + ";");
                }
            }
            lines.add("END_VAR");
            lines.add("VAR_OUTPUT");
            for (CanonicalCodegenIr.Signal event : node.events()) {
                lines.add("    EVT_" + safeIdentifier(event.name(), true) + " : BOOL;");
            }
            for (CanonicalCodegenIr.Signal response : node.responses()) {
                lines.add("    RSP_" + safeIdentifier(response.name(), true) + " : BOOL;");
            }
            for (CanonicalCodegenIr.Signal alarm : node.alarms()) {
                lines.add("    ALM_" + safeIdentifier(alarm.name(), true) + " : BOOL;");
            }
            if (node.events().isEmpty() && node.responses().isEmpty() && node.alarms().isEmpty()) {
                lines.add("    READY : BOOL;");
            }
            lines.add("END_VAR");
            lines.add("");

            for (CanonicalCodegenIr.Signal command : node.commands()) {
                String cmd = safeIdentifier(command.name(), true);
                lines.add("IF CMD_" + cmd + " THEN");
                lines.add("    (* Dispatch " + node.componentInterface() + "." + command.name()
                        + " through the bound device adapter. *)");
                lines.add("END_IF;");
                lines.add("");
            }
            lines.add("END_FUNCTION_BLOCK");
            lines.add("");
        }

        return List.of(artifact(
                "plc/" + safeIdentifier(model.candidateName(), false) + ".st",
                "text/x-iec61131",
                String.join("\n", lines)));
    }

    private static List<RenderedArtifact> zettaArtifacts(CanonicalCodegenIr model) {
        String stripped = model.candidateName().replaceAll("[^A-Za-z0-9]+", "");
        String driverName = (stripped.isEmpty() ? "Generated" : stripped) + "Controller";
        List<String> lines = new ArrayList<>();
        lines.add("'use strict';");
        lines.add("");
        lines.add("const util = require('util');");
        lines.add("const Device = require('zetta-device');");
        lines.add("");
        lines.add("const " + driverName + " = module.exports = function " + driverName + "() {");
        lines.add("  Device.call(this);");
        lines.add("};");
        lines.add("");
        lines.add("util.inherits(" + driverName + ", Device);");
        lines.add("");
        lines.add(driverName + ".prototype.init = function init(config) {");
        lines.add("  config");
        lines.add("    .type('" + driverName + "')");
        lines.add("    .name('" + model.candidateName().replace("'", "\\'") + "')");
        lines.add("    .state('ready')");

        record CommandEntry(String method, CanonicalCodegenIr.Signal command, CanonicalCodegenIr.ControlNode node) { }
        List<CommandEntry> commandMethods = new ArrayList<>();
        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            for (CanonicalCodegenIr.Signal command : node.commands()) {
                commandMethods.add(new CommandEntry(
                        safeIdentifier(node.name() + "_" + command.name(), false),
                        command,
                        node));
            }
        }

        if (commandMethods.isEmpty()) {
            lines.add("    ;");
        } else {
            String allowed = commandMethods.stream()
                    .map(e -> "'" + e.method() + "'")
                    .collect(Collectors.joining(", "));
            lines.add("    .when('ready', { allow: [" + allowed + "] })");
            for (CommandEntry entry : commandMethods) {
                String fields = entry.command().parameters().stream()
                        .map(p -> "{ name: '" + safeIdentifier(p.name(), false)
                                + "', type: '" + zettaType(p.type()) + "' }")
                        .collect(Collectors.joining(", "));
                lines.add("    .map('" + entry.method() + "', this." + entry.method()
                        + (fields.isEmpty() ? "" : ", [" + fields + "]") + ")");
            }
            lines.add("    ;");
        }
        lines.add("};");
        lines.add("");

        for (CommandEntry entry : commandMethods) {
            List<String> args = new ArrayList<>();
            for (CanonicalCodegenIr.Parameter parameter : entry.command().parameters()) {
                args.add(safeIdentifier(parameter.name(), false));
            }
            args.add("callback");
            lines.add(driverName + ".prototype." + entry.method() + " = function " + entry.method()
                    + "(" + String.join(", ", args) + ") {");
            lines.add("  // Semantic dispatch hook: " + entry.node().componentInterface() + "." + entry.command().name());
            lines.add("  callback();");
            lines.add("};");
            lines.add("");
        }

        for (CanonicalCodegenIr.ControlNode node : model.nodes()) {
            appendZettaSignalHandlers(lines, driverName, node, "event", node.events());
            appendZettaSignalHandlers(lines, driverName, node, "response", node.responses());
            appendZettaSignalHandlers(lines, driverName, node, "alarm", node.alarms());
        }

        Map<String, Object> deps = new LinkedHashMap<>();
        deps.put("zetta-device", "^1.0.0");
        Map<String, Object> pkg = new LinkedHashMap<>();
        pkg.put("name", "kide-" + safeIdentifier(model.candidateName(), false) + "-zetta");
        pkg.put("version", "1.0.0");
        pkg.put("private", true);
        pkg.put("main", "index.js");
        pkg.put("dependencies", deps);

        return List.of(
                artifact("zetta/package.json", "application/json", CanonicalJson.pretty(pkg) + "\n"),
                artifact("zetta/index.js", "text/javascript", String.join("\n", lines)));
    }

    private static void appendZettaSignalHandlers(
            List<String> lines,
            String driverName,
            CanonicalCodegenIr.ControlNode node,
            String category,
            List<CanonicalCodegenIr.Signal> signals) {
        for (CanonicalCodegenIr.Signal item : signals) {
            String method = safeIdentifier("on_" + node.name() + "_" + item.name(), false);
            lines.add(driverName + ".prototype." + method + " = function " + method + "(payload) {");
            lines.add("  this.emit('" + category + ":" + item.name() + "', payload);");
            lines.add("};");
            lines.add("");
        }
    }

    private static RenderedArtifact artifact(String path, String mediaType, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        return new RenderedArtifact(path, mediaType, content, bytes.length, GenerationHashes.sha256(bytes));
    }

    private static boolean hasSignal(List<CanonicalCodegenIr.Signal> signals, String name) {
        return signals.stream().anyMatch(s -> s.name().equals(name));
    }

    private static String safeIdentifier(String value, boolean upper) {
        String normalized = value
                .replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("[^A-Za-z0-9_]+", "_")
                .replaceAll("^([0-9])", "_$1")
                .replaceAll("^_+|_+$", "");
        String safe = normalized.isEmpty() ? "generated" : normalized;
        return upper ? safe.toUpperCase(Locale.ROOT) : safe.toLowerCase(Locale.ROOT);
    }

    private static String javaIdentifier(String value) {
        String safe = safeIdentifier(value, false);
        return JAVA_KEYWORDS.contains(safe) ? safe + "_param" : safe;
    }

    private static String javaClassName(String candidateName) {
        String raw = candidateName.replaceAll("[^A-Za-z0-9]+", "");
        if (raw.isEmpty()) raw = "Generated";
        return Character.isDigit(raw.charAt(0)) ? "Kide" + raw + "Controller" : raw + "Controller";
    }

    private static String javaStringLiteral(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    private static String javaType(String type) {
        if (type.endsWith("[]")) return "java.util.List<Object>";
        return switch (type) {
            case "int" -> "int";
            case "float" -> "double";
            case "boolean" -> "boolean";
            case "string", "date" -> "String";
            default -> "Object";
        };
    }

    private static String pythonType(String type) {
        if (type.endsWith("[]")) return "list[object]";
        return switch (type) {
            case "int" -> "int";
            case "float" -> "float";
            case "boolean" -> "bool";
            case "string", "date" -> "str";
            default -> "object";
        };
    }

    private static String stType(String type) {
        if (type.endsWith("[]")) return "STRING";
        return switch (type) {
            case "int" -> "DINT";
            case "float" -> "LREAL";
            case "boolean" -> "BOOL";
            default -> "STRING";
        };
    }

    private static String zettaType(String type) {
        if (type.endsWith("[]")) return "string";
        return switch (type) {
            case "int", "float" -> "number";
            case "boolean" -> "boolean";
            default -> "string";
        };
    }
}
