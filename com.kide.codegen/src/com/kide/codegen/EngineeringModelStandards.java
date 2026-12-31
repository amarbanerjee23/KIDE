package com.kide.codegen;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Projects a {@link CanonicalEngineeringGraph} into UML 2.5.1 XMI, SysML v2.0
 * textual packages, and a {@code kide.standard-model-trace/1} sidecar.
 *
 * <p>These outputs are structural and traceability projections only and must not
 * be labeled as independently conformance-certified UML or SysML v2 baselines.
 */
public final class EngineeringModelStandards {
    private static final String XMI_NS = "http://www.omg.org/spec/XMI/20131001";
    private static final String UML_NS = "http://www.omg.org/spec/UML/20161101";
    public static final String TRACE_FORMAT = "kide.standard-model-trace/1";
    public static final String FIDELITY = "structural-trace-projection";

    private EngineeringModelStandards() { }

    public record ProjectedNode(
            String sourceId,
            String label,
            String description,
            String umlId,
            String sysmlName,
            String umlType,
            String sysmlType) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sourceId", sourceId);
            m.put("label", label);
            m.put("description", description);
            m.put("umlId", umlId);
            m.put("sysmlName", sysmlName);
            m.put("umlType", umlType);
            m.put("sysmlType", sysmlType);
            return m;
        }
    }

    public record ProjectedRelationship(
            String source,
            String target,
            String label,
            String umlId) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", source);
            m.put("target", target);
            m.put("label", label);
            m.put("umlId", umlId);
            return m;
        }
    }

    public record StandardModelProjection(
            String umlXmi,
            String sysmlV2,
            String traceJson,
            List<ProjectedNode> elements,
            List<ProjectedRelationship> relationships) { }

    public static StandardModelProjection project(CanonicalEngineeringGraph graph) {
        String scope = GenerationHashes.sha256(graph.title()).substring(0, 12);
        List<ProjectedNode> nodes = new ArrayList<>();
        Map<String, ProjectedNode> lookup = new LinkedHashMap<>();

        for (int index = 0; index < graph.nodes().size(); index++) {
            CanonicalEngineeringGraph.Node node = graph.nodes().get(index);
            String[] mapped = mapping(node.kind());
            ProjectedNode projected = new ProjectedNode(
                    node.id(),
                    node.label(),
                    node.description(),
                    "element_" + scope + "_" + index,
                    identifier(node.label(), "KIDE") + "_" + index,
                    mapped[0],
                    mapped[1]);
            if (lookup.put(projected.sourceId(), projected) != null) {
                throw new GenerationException(
                        "Cannot export standard models with duplicate source element IDs.");
            }
            nodes.add(projected);
        }

        List<ProjectedRelationship> relationships = new ArrayList<>();
        for (int index = 0; index < graph.edges().size(); index++) {
            CanonicalEngineeringGraph.Edge edge = graph.edges().get(index);
            if (!lookup.containsKey(edge.from()) || !lookup.containsKey(edge.to())) {
                throw new GenerationException(
                        "Cannot export standard models with dangling relationships.");
            }
            relationships.add(new ProjectedRelationship(
                    edge.from(),
                    edge.to(),
                    edge.label(),
                    "relationship_" + scope + "_" + index));
        }

        List<String> umlLines = new ArrayList<>();
        umlLines.add("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        umlLines.add("<xmi:XMI xmlns:xmi=\"" + XMI_NS + "\" xmlns:uml=\"" + UML_NS + "\" xmi:version=\"2.5.1\">");
        umlLines.add("  <uml:Model xmi:id=\"model_" + scope + "\" name=\"" + xml(graph.title()) + "\">");
        umlLines.add("  <packagedElement xmi:type=\"uml:Package\" xmi:id=\"package_" + scope + "\" name=\"KIDE\">");
        for (ProjectedNode node : nodes) {
            String comment = node.description().isEmpty()
                    ? ""
                    : "<ownedComment xmi:type=\"uml:Comment\" xmi:id=\"" + node.umlId()
                            + "_comment\" body=\"" + xml(node.description())
                            + "\" annotatedElement=\"" + node.umlId() + "\"/>";
            umlLines.add("    <packagedElement xmi:type=\"" + node.umlType()
                    + "\" xmi:id=\"" + node.umlId()
                    + "\" name=\"" + xml(node.label()) + "\">" + comment + "</packagedElement>");
        }
        for (ProjectedRelationship rel : relationships) {
            ProjectedNode client = lookup.get(rel.source());
            ProjectedNode supplier = lookup.get(rel.target());
            umlLines.add("    <packagedElement xmi:type=\"uml:Dependency\" xmi:id=\"" + rel.umlId()
                    + "\" name=\"" + xml(rel.label())
                    + "\" client=\"" + client.umlId()
                    + "\" supplier=\"" + supplier.umlId() + "\"/>");
        }
        umlLines.add("  </packagedElement>");
        umlLines.add("  </uml:Model>");
        umlLines.add("</xmi:XMI>");
        umlLines.add("");
        String umlXmi = String.join("\n", umlLines);

        String packageName = identifier(graph.title(), "KIDE");
        List<String> sysmlLines = new ArrayList<>();
        sysmlLines.add("// SysML v2.0 textual notation: KIDE structural/traceability projection");
        sysmlLines.add("// Original KIDE labels, element IDs and relationship roles: see trace.json");
        sysmlLines.add("// This file does not encode all behavioral, timing or safety semantics.");
        sysmlLines.add("package " + packageName + " {");
        for (ProjectedNode node : nodes) {
            sysmlLines.add("  " + node.sysmlType() + " def " + node.sysmlName() + ";");
        }
        for (ProjectedRelationship rel : relationships) {
            sysmlLines.add("  dependency " + lookup.get(rel.source()).sysmlName()
                    + " to " + lookup.get(rel.target()).sysmlName() + ";");
        }
        sysmlLines.add("}");
        sysmlLines.add("");
        String sysmlV2 = String.join("\n", sysmlLines);

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("format", TRACE_FORMAT);
        trace.put("sourceDiagram", graph.title());
        trace.put("fidelity", FIDELITY);
        trace.put("elements", nodes.stream().map(ProjectedNode::toMap).toList());
        trace.put("relationships", relationships.stream().map(ProjectedRelationship::toMap).toList());
        String traceJson = CanonicalJson.pretty(trace) + "\n";

        return new StandardModelProjection(
                umlXmi, sysmlV2, traceJson, List.copyOf(nodes), List.copyOf(relationships));
    }

    private static String[] mapping(String kind) {
        return switch (kind) {
            case "root" -> new String[] { "uml:Class", "part" };
            case "data", "signal" -> new String[] { "uml:Class", "item" };
            case "operation", "activity" -> new String[] { "uml:Activity", "action" };
            case "device" -> new String[] { "uml:Component", "part" };
            case "capability" -> new String[] { "uml:Class", "part" };
            default -> throw new GenerationException("Unsupported graph node kind: " + kind);
        };
    }

    private static String identifier(String value, String prefix) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("[^a-zA-Z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        if (normalized.length() > 46) {
            normalized = normalized.substring(0, 46);
        }
        return prefix + "_" + (normalized.isEmpty() ? "Unnamed" : normalized);
    }

    private static String xml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
