package com.kide.codegen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.kide.codegen.CanonicalEngineeringGraph.GraphEdge;
import com.kide.codegen.CanonicalEngineeringGraph.GraphNode;
import com.kide.codegen.CanonicalEngineeringGraph.NodeKind;

public final class EngineeringSvgRenderer {
    private static final int BOX_W = 312;
    private static final int BOX_H = 68;
    private static final int COL_STEP = 367;
    private static final int ROW_STEP = 96;

    private EngineeringSvgRenderer() { }

    public static String render(CanonicalEngineeringGraph graph) {
        Objects.requireNonNull(graph, "graph");
        List<List<GraphNode>> columns = List.of(
                new ArrayList<>(),
                new ArrayList<>(),
                new ArrayList<>());
        for (GraphNode node : graph.nodes()) {
            columns.get(node.lane()).add(node);
        }

        record Point(int x, int y) { }
        Map<String, Point> positions = new LinkedHashMap<>();
        int maxCol = 0;
        for (int lane = 0; lane < columns.size(); lane++) {
            List<GraphNode> column = columns.get(lane);
            if (column.size() > maxCol) maxCol = column.size();
            for (int index = 0; index < column.size(); index++) {
                positions.put(
                        column.get(index).id(),
                        new Point(30 + lane * COL_STEP, 132 + index * ROW_STEP));
            }
        }

        int height = Math.max(320, 184 + maxCol * ROW_STEP);

        List<String> lines = new ArrayList<>(graph.edges().size());
        for (GraphEdge edge : graph.edges()) {
            Point from = positions.get(edge.from());
            Point to = positions.get(edge.to());
            if (from == null || to == null) {
                throw new GenerationException("Diagram refers to an undeclared node.");
            }
            int x1 = from.x() + BOX_W;
            int y1 = from.y() + (BOX_H / 2);
            int x2 = to.x();
            int y2 = to.y() + (BOX_H / 2);
            boolean sameColumn = from.x() == to.x();
            String d = sameColumn
                    ? "M " + x1 + " " + y1 + " C " + (x1 + 42) + " " + y1
                            + ", " + (x2 + BOX_W + 42) + " " + y2 + ", " + (x2 + BOX_W) + " " + y2
                    : "M " + x1 + " " + y1 + " C " + (x1 + 55) + " " + y1
                            + ", " + (x2 - 55) + " " + y2 + ", " + x2 + " " + y2;
            lines.add("<path d=\"" + d + "\" stroke=\"#94a3b8\" stroke-width=\"1.4\" fill=\"none\" marker-end=\"url(#arrow)\"><title>"
                    + xml(edge.label()) + "</title></path>");
        }

        List<String> boxes = new ArrayList<>(graph.nodes().size());
        for (GraphNode node : graph.nodes()) {
            Point p = positions.get(node.id());
            String[] colors = palette(node.kind());
            String titleSuffix = node.description().isEmpty()
                    ? ""
                    : " \u2014 " + xml(node.description());
            String subtitleText = node.description().isEmpty() ? node.kind().wire() : node.description();
            boxes.add("<g><title>" + xml(node.label()) + titleSuffix + "</title>"
                    + "<rect x=\"" + p.x() + "\" y=\"" + p.y() + "\" width=\"" + BOX_W + "\" height=\"" + BOX_H
                    + "\" rx=\"10\" fill=\"" + colors[0] + "\" stroke=\"" + colors[1] + "\" stroke-width=\"1.1\"/>"
                    + "<text x=\"" + (p.x() + 12) + "\" y=\"" + (p.y() + 27)
                    + "\" font-size=\"13\" font-weight=\"600\" fill=\"" + colors[1] + "\">"
                    + xml(shorten(node.label(), 42)) + "</text>"
                    + "<text x=\"" + (p.x() + 12) + "\" y=\"" + (p.y() + 48)
                    + "\" font-size=\"10.5\" fill=\"#334155\">"
                    + xml(shorten(subtitleText, 47)) + "</text></g>");
        }

        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1134\" height=\"" + height
                + "\" viewBox=\"0 0 1134 " + height + "\" role=\"img\" aria-label=\"" + xml(graph.title()) + "\">\n"
                + "<title>" + xml(graph.title()) + "</title><desc>" + xml(graph.subtitle()) + ". "
                + graph.nodes().size() + " nodes and " + graph.edges().size() + " relationships.</desc>\n"
                + "<defs><marker id=\"arrow\" viewBox=\"0 0 10 10\" refX=\"8\" refY=\"5\" markerWidth=\"5\" markerHeight=\"5\" orient=\"auto\">"
                + "<path d=\"M0 0 L10 5 L0 10 Z\" fill=\"#64748b\"/></marker></defs>\n"
                + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n"
                + "<text x=\"30\" y=\"40\" font-size=\"24\" font-weight=\"700\" fill=\"#0f172a\">"
                + xml(shorten(graph.title(), 70)) + "</text>\n"
                + "<text x=\"30\" y=\"66\" font-size=\"13\" fill=\"#475569\">" + xml(graph.subtitle()) + "</text>\n"
                + "<text x=\"30\" y=\"98\" font-size=\"11\" fill=\"#64748b\">Source-derived architecture \u2014 not a verified or safety-approved control design</text>\n"
                + String.join("\n", lines) + "\n"
                + String.join("\n", boxes) + "\n"
                + "</svg>\n";
    }

    private static String[] palette(NodeKind kind) {
        return switch (kind) {
            case ROOT -> new String[] { "#e0e7ff", "#3730a3" };
            case DATA -> new String[] { "#dbeafe", "#1d4ed8" };
            case OPERATION -> new String[] { "#fef3c7", "#92400e" };
            case DEVICE -> new String[] { "#ccfbf1", "#115e59" };
            case CAPABILITY -> new String[] { "#ede9fe", "#6d28d9" };
            case ACTIVITY -> new String[] { "#dcfce7", "#166534" };
            case SIGNAL -> new String[] { "#f1f5f9", "#475569" };
        };
    }

    private static String shorten(String value, int max) {
        return value.length() > max ? value.substring(0, max - 1) + "\u2026" : value;
    }

    private static String xml(String value) {
        return EngineeringStandardsProjector.xml(value);
    }
}
