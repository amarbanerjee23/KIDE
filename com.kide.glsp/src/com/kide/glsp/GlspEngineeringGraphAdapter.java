package com.kide.glsp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.glsp.graph.GEdge;
import org.eclipse.glsp.graph.GLabel;
import org.eclipse.glsp.graph.GModelElement;
import org.eclipse.glsp.graph.GModelRoot;
import org.eclipse.glsp.graph.GNode;

import com.kide.codegen.CanonicalEngineeringGraph;
import com.kide.codegen.CanonicalEngineeringGraph.GraphEdge;
import com.kide.codegen.CanonicalEngineeringGraph.GraphNode;
import com.kide.codegen.CanonicalEngineeringGraph.NodeKind;
import com.kide.codegen.EngineeringStandardsProjector;
import com.kide.codegen.EngineeringStandardsProjector.StandardModelProjection;
import com.kide.codegen.GenerationException;

import activityDiagramModel.Activity;
import activityDiagramModel.ActivityDiagram;
import mncModel.ControlNode;
import mncModel.InterfaceDescription;
import mncModel.Model;

/**
 * Adapts parsed Xtext/EMF models and com.kide.glsp GModelRoot graphs into the
 * shared kide.engineering-graph/1 canonical representation for UML 2.5.1 XMI,
 * SysML v2.0 textual, trace sidecar, and SVG export.
 */
public final class GlspEngineeringGraphAdapter {
    private GlspEngineeringGraphAdapter() { }

    public static CanonicalEngineeringGraph fromMncModel(String title, Model model) {
        Objects.requireNonNull(model, "model");
        List<GraphNode> nodes = new ArrayList<>();
        List<GraphEdge> edges = new ArrayList<>();
        Map<InterfaceDescription, String> interfaceIds = new LinkedHashMap<>();
        Map<ControlNode, String> controlIds = new LinkedHashMap<>();

        for (mncModel.System system : model.getSystems()) {
            if (system instanceof InterfaceDescription iface) {
                String id = "n" + nodes.size();
                interfaceIds.put(iface, id);
                nodes.add(new GraphNode(
                        id,
                        "Interface: " + safe(iface.getName(), "Interface"),
                        "",
                        1,
                        NodeKind.DEVICE));
            }
        }
        for (mncModel.System system : model.getSystems()) {
            if (system instanceof ControlNode control) {
                String id = "n" + nodes.size();
                controlIds.put(control, id);
                nodes.add(new GraphNode(
                        id,
                        "Control node: " + safe(control.getName(), "ControlNode"),
                        "",
                        0,
                        NodeKind.ROOT));
            }
        }
        for (mncModel.System system : model.getSystems()) {
            if (system instanceof ControlNode control) {
                String parent = controlIds.get(control);
                InterfaceDescription iface = control.getInterfaceDescription();
                if (iface != null) {
                    String target = interfaceIds.get(iface);
                    if (target == null) {
                        target = "n" + nodes.size();
                        interfaceIds.put(iface, target);
                        nodes.add(new GraphNode(
                                target,
                                "Interface: " + safe(iface.getName(), "Interface"),
                                "",
                                1,
                                NodeKind.DEVICE));
                    }
                    edges.add(new GraphEdge(parent, target, "implements"));
                }
                for (ControlNode child : control.getChildNodes()) {
                    String target = controlIds.get(child);
                    if (target != null) {
                        edges.add(new GraphEdge(parent, target, "child"));
                    }
                }
            }
        }
        if (nodes.isEmpty()) {
            throw new GenerationException("No declared diagram elements in " + title);
        }
        return CanonicalEngineeringGraph.of(
                title,
                "KIDE MNCSPEC \u00b7 model-derived engineering diagram",
                nodes,
                edges);
    }

    public static CanonicalEngineeringGraph fromActivityDiagram(String title, ActivityDiagram diagram) {
        Objects.requireNonNull(diagram, "diagram");
        List<GraphNode> nodes = new ArrayList<>();
        List<GraphEdge> edges = new ArrayList<>();
        String rootId = "n0";
        nodes.add(new GraphNode(
                rootId,
                "Workflow: " + safe(diagram.getName(), "Workflow"),
                "",
                0,
                NodeKind.ROOT));

        Map<Activity, String> activityIds = new LinkedHashMap<>();
        for (Activity activity : diagram.getActivities()) {
            String id = "n" + nodes.size();
            activityIds.put(activity, id);
            nodes.add(new GraphNode(
                    id,
                    "Activity: " + safe(activity.getName(), "Activity"),
                    "",
                    1,
                    NodeKind.ACTIVITY));
        }
        for (Activity activity : diagram.getActivities()) {
            String current = activityIds.get(activity);
            edges.add(new GraphEdge(rootId, current, "contains"));
            Activity next = activity.getNextActivity();
            if (next != null && activityIds.containsKey(next)) {
                edges.add(new GraphEdge(current, activityIds.get(next), "next"));
            }
        }
        return CanonicalEngineeringGraph.of(
                title,
                "KIDE ACTIVITY \u00b7 model-derived engineering diagram",
                nodes,
                edges);
    }

    public static CanonicalEngineeringGraph fromGlspModel(String title, GModelRoot root) {
        Objects.requireNonNull(root, "root");
        List<GraphNode> nodes = new ArrayList<>();
        List<GraphEdge> edges = new ArrayList<>();

        for (GModelElement child : root.getChildren()) {
            if (child instanceof GNode gnode) {
                String label = extractLabel(gnode, gnode.getId());
                NodeKind kind = mapGlspType(gnode.getType());
                int lane = kind == NodeKind.ROOT ? 0 : kind == NodeKind.SIGNAL ? 2 : 1;
                nodes.add(new GraphNode(gnode.getId(), label, "", lane, kind));
            }
        }
        for (GModelElement child : root.getChildren()) {
            if (child instanceof GEdge gedge) {
                String label = gedge.getType() != null && !gedge.getType().isBlank()
                        ? gedge.getType()
                        : "dependency";
                edges.add(new GraphEdge(gedge.getSourceId(), gedge.getTargetId(), label));
            }
        }
        return CanonicalEngineeringGraph.of(
                title,
                "KIDE GLSP \u00b7 model-derived engineering diagram",
                nodes,
                edges);
    }

    public static StandardModelProjection projectGlspModel(String title, GModelRoot root) {
        return EngineeringStandardsProjector.project(fromGlspModel(title, root));
    }

    private static String extractLabel(GNode node, String fallback) {
        for (GModelElement child : node.getChildren()) {
            if (child instanceof GLabel label && label.getText() != null && !label.getText().isBlank()) {
                return label.getText();
            }
        }
        return safe(fallback, "Element");
    }

    private static NodeKind mapGlspType(String glspType) {
        if (glspType == null) return NodeKind.SIGNAL;
        if (KideDiagramTypes.MNC_CONTROL_NODE.equals(glspType)) return NodeKind.ROOT;
        if (KideDiagramTypes.MNC_INTERFACE.equals(glspType)) return NodeKind.DEVICE;
        if (KideDiagramTypes.ACTIVITY.equals(glspType)) return NodeKind.ACTIVITY;
        return NodeKind.SIGNAL;
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
