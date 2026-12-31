package com.kide.glsp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.glsp.graph.GEdge;
import org.eclipse.glsp.graph.GLabel;
import org.eclipse.glsp.graph.GModelElement;
import org.eclipse.glsp.graph.GModelRoot;
import org.eclipse.glsp.graph.GNode;

import com.kide.codegen.CanonicalEngineeringGraph;

/**
 * Adapts a {@code com.kide.glsp} {@link GModelRoot} graph produced from parsed
 * Xtext/EMF models into the shared {@code kide.engineering-graph/1} canonical IR
 * for deterministic SVG, UML 2.5.1 XMI, SysML v2.0, and trace sidecar export.
 */
public final class GlspEngineeringGraphAdapter {
    private GlspEngineeringGraphAdapter() { }

    public static CanonicalEngineeringGraph toCanonicalGraph(
            GModelRoot root, String title, String subtitle) {
        if (root == null) {
            throw new IllegalArgumentException("GLSP GModelRoot is required");
        }
        List<CanonicalEngineeringGraph.Node> nodes = new ArrayList<>();
        List<CanonicalEngineeringGraph.Edge> edges = new ArrayList<>();
        Map<String, String> knownIds = new LinkedHashMap<>();

        for (GModelElement child : root.getChildren()) {
            if (child instanceof GNode gNode) {
                String id = gNode.getId();
                String label = extractLabel(gNode);
                String kind = mapKind(gNode.getType());
                int lane = mapLane(kind);
                nodes.add(new CanonicalEngineeringGraph.Node(id, label, gNode.getType(), lane, kind));
                knownIds.put(id, label);
            }
        }

        for (GModelElement child : root.getChildren()) {
            if (child instanceof GEdge gEdge) {
                if (knownIds.containsKey(gEdge.getSourceId())
                        && knownIds.containsKey(gEdge.getTargetId())) {
                    String edgeLabel = gEdge.getType() == null || gEdge.getType().isBlank()
                            ? "relates"
                            : gEdge.getType();
                    edges.add(new CanonicalEngineeringGraph.Edge(
                            gEdge.getSourceId(), gEdge.getTargetId(), edgeLabel));
                }
            }
        }

        return CanonicalEngineeringGraph.create(title, subtitle, nodes, edges);
    }

    private static String extractLabel(GNode node) {
        for (GModelElement child : node.getChildren()) {
            if (child instanceof GLabel label && label.getText() != null && !label.getText().isBlank()) {
                return label.getText();
            }
        }
        return node.getId();
    }

    private static String mapKind(String type) {
        if (type == null) return "signal";
        if (KideDiagramTypes.MNC_CONTROL_NODE.equals(type)) return "root";
        if (KideDiagramTypes.MNC_INTERFACE.equals(type)) return "device";
        if (KideDiagramTypes.ACTIVITY.equals(type)) return "activity";
        if (KideDiagramTypes.MNC_OPERATING_STATE.equals(type)) return "signal";
        return "signal";
    }

    private static int mapLane(String kind) {
        return switch (kind) {
            case "root" -> 0;
            case "device", "activity", "capability", "operation", "data" -> 1;
            default -> 2;
        };
    }
}
