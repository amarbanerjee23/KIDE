package com.kide.codegen;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.kide.codegen.CanonicalEngineeringGraph.GraphEdge;
import com.kide.codegen.CanonicalEngineeringGraph.GraphNode;
import com.kide.codegen.CanonicalEngineeringGraph.NodeKind;

/**
 * Projects a canonical KIDE engineering graph into UML 2.5.1 XMI, SysML v2.0
 * textual notation, and a kide.standard-model-trace/1 sidecar.
 *
 * These interchange files are a structural and traceability projection and are
 * not independently conformance-certified.
 */
public final class EngineeringStandardsProjector {
    public static final String TRACE_FORMAT = "kide.standard-model-trace/1";
    public static final String FIDELITY = "structural-trace-projection";
    private static final String XMI_NS = "http://www.omg.org/spec/XMI/20131001";
    private static final String UML_NS = "http://www.omg.org/spec/UML/20161101";

    private EngineeringStandardsProjector() { }

    public record ProjectedNode(
            String sourceId,
            String label,
            String description,
            String umlId,
            String sysmlName,
            String umlType,
            String sysmlType) { }

    public record ProjectedRelationship(
            String source,
            String target,
            String label,
            String umlId) { }

    public record StandardModelTrace(
            String format,
            String sourceDiagram,
            String fidelity,
            List<ProjectedNode> elements,
            List<ProjectedRelationship> relationships) {
        public String toJson() {
            StringBuilder out = new StringBuilder(1024);
            out.append("{\n");
            out.append("  \"format\": ").append(CanonicalJson.quote(format)).append(",\n");
            out.append("  \"sourceDiagram\": ").append(CanonicalJson.quote(sourceDiagram)).append(",\n");
            out.append("  \"fidelity\": ").append(CanonicalJson.quote(fidelity)).append(",\n");
            out.append("  \"elements\": [");
            if (!elements.isEmpty()) {
                out.append('\n');
                for (int i = 0; i < elements.size(); i++) {
                    ProjectedNode el = elements.get(i);
                    out.append("    {\n");
                    out.append("      \"sourceId\": ").append(CanonicalJson.quote(el.sourceId())).append(",\n");
                    out.append("      \"label\": ").append(CanonicalJson.quote(el.label())).append(",\n");
                    out.append("      \"description\": ").append(CanonicalJson.quote(el.description())).append(",\n");
                    out.append("      \"umlId\": ").append(CanonicalJson.quote(el.umlId())).append(",\n");
                    out.append("      \"sysmlName\": ").append(CanonicalJson.quote(el.sysmlName())).append(",\n");
                    out.append("      \"umlType\": ").append(CanonicalJson.quote(el.umlType())).append(",\n");
                    out.append("      \"sysmlType\": ").append(CanonicalJson.quote(el.sysmlType())).append('\n');
                    out.append("    }");
                    if (i + 1 < elements.size()) out.append(',');
                    out.append('\n');
                }
                out.append("  ");
            }
            out.append("],\n");
            out.append("  \"relationships\": [");
            if (!relationships.isEmpty()) {
                out.append('\n');
                for (int i = 0; i < relationships.size(); i++) {
                    ProjectedRelationship rel = relationships.get(i);
                    out.append("    {\n");
                    out.append("      \"source\": ").append(CanonicalJson.quote(rel.source())).append(",\n");
                    out.append("      \"target\": ").append(CanonicalJson.quote(rel.target())).append(",\n");
                    out.append("      \"label\": ").append(CanonicalJson.quote(rel.label())).append(",\n");
                    out.append("      \"umlId\": ").append(CanonicalJson.quote(rel.umlId())).append('\n');
                    out.append("    }");
                    if (i + 1 < relationships.size()) out.append(',');
                    out.append('\n');
                }
                out.append("  ");
            }
            out.append("]\n");
            out.append("}\n");
            return out.toString();
        }
    }

    public record StandardModelProjection(
            String umlXmi,
            String sysmlV2,
            StandardModelTrace trace) { }

    public static StandardModelProjection project(CanonicalEngineeringGraph graph) {
        Objects.requireNonNull(graph, "graph");
        String scope = GenerationHashes.sha256(graph.title()).substring(0, 12);

        List<ProjectedNode> nodes = new ArrayList<>(graph.nodes().size());
        Map<String, ProjectedNode> lookup = new LinkedHashMap<>();
        for (int index = 0; index < graph.nodes().size(); index++) {
            GraphNode node = graph.nodes().get(index);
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

        List<ProjectedRelationship> relationships = new ArrayList<>(graph.edges().size());
        for (int index = 0; index < graph.edges().size(); index++) {
            GraphEdge edge = graph.edges().get(index);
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
                    + "\" name=\"" + xml(node.label()) + "\">"
                    + comment + "</packagedElement>");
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
            ProjectedNode source = lookup.get(rel.source());
            ProjectedNode target = lookup.get(rel.target());
            sysmlLines.add("  dependency " + source.sysmlName() + " to " + target.sysmlName() + ";");
        }
        sysmlLines.add("}");
        sysmlLines.add("");

        StandardModelTrace trace = new StandardModelTrace(
                TRACE_FORMAT,
                graph.title(),
                FIDELITY,
                List.copyOf(nodes),
                List.copyOf(relationships));

        return new StandardModelProjection(
                String.join("\n", umlLines),
                String.join("\n", sysmlLines),
                trace);
    }

    private static String[] mapping(NodeKind kind) {
        return switch (kind) {
            case ROOT -> new String[] { "uml:Class", "part" };
            case DATA -> new String[] { "uml:Class", "item" };
            case OPERATION, ACTIVITY -> new String[] { "uml:Activity", "action" };
            case DEVICE -> new String[] { "uml:Component", "part" };
            case CAPABILITY -> new String[] { "uml:Class", "part" };
            case SIGNAL -> new String[] { "uml:Class", "item" };
        };
    }

    private static String identifier(String value, String prefix) {
        String cleaned = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("[^a-zA-Z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        if (cleaned.length() > 46) {
            cleaned = cleaned.substring(0, 46);
        }
        return prefix + "_" + (cleaned.isEmpty() ? "Unnamed" : cleaned);
    }

    static String xml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
