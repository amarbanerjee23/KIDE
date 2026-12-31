package com.kide.codegen;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Renders self-contained engineering SVG diagrams and packages
 * {@code kide.engineering-diagrams/1} ZIP bundles containing SVG diagrams,
 * UML 2.5.1 XMI, SysML v2.0 textual packages, {@code kide.standard-model-trace/1}
 * sidecars, {@code modelset.json}, and {@code manifest.json}.
 */
public final class EngineeringDiagramBundle {
    public static final String FORMAT = "kide.engineering-diagrams/1";
    public static final String MODELSET_FORMAT = "kide.modelset/1";
    public static final String SNAPSHOT_STATUS = "snapshot-not-release-approved";

    private static final Map<String, String[]> PALETTE = Map.of(
            "root", new String[] { "#e0e7ff", "#3730a3" },
            "data", new String[] { "#dbeafe", "#1d4ed8" },
            "operation", new String[] { "#fef3c7", "#92400e" },
            "device", new String[] { "#ccfbf1", "#115e59" },
            "capability", new String[] { "#ede9fe", "#6d28d9" },
            "activity", new String[] { "#dcfce7", "#166534" },
            "signal", new String[] { "#f1f5f9", "#475569" });

    private EngineeringDiagramBundle() { }

    public record ModelSource(String path, String kind, String content) { }

    public record NamedGraph(String sourceModel, CanonicalEngineeringGraph graph) { }

    public record BundleEntry(String path, String content) { }

    public record Bundle(
            String filename,
            byte[] bytes,
            String sha256,
            String manifestJson,
            List<BundleEntry> entries) { }

    public static String renderSvg(CanonicalEngineeringGraph g) {
        List<List<CanonicalEngineeringGraph.Node>> columns = List.of(
                g.nodes().stream().filter(n -> n.lane() == 0).toList(),
                g.nodes().stream().filter(n -> n.lane() == 1).toList(),
                g.nodes().stream().filter(n -> n.lane() == 2).toList());
        int boxW = 312;
        int boxH = 68;
        int colStep = 367;
        int rowStep = 96;

        Map<String, int[]> positions = new LinkedHashMap<>();
        for (int lane = 0; lane < 3; lane++) {
            List<CanonicalEngineeringGraph.Node> col = columns.get(lane);
            for (int index = 0; index < col.size(); index++) {
                positions.put(col.get(index).id(), new int[] { 30 + lane * colStep, 132 + index * rowStep });
            }
        }
        int maxCol = Math.max(columns.get(0).size(), Math.max(columns.get(1).size(), columns.get(2).size()));
        int height = Math.max(320, 184 + maxCol * rowStep);

        List<String> lines = new ArrayList<>();
        for (CanonicalEngineeringGraph.Edge e : g.edges()) {
            int[] from = positions.get(e.from());
            int[] to = positions.get(e.to());
            if (from == null || to == null) {
                throw new GenerationException("Diagram refers to an undeclared node.");
            }
            int x1 = from[0] + boxW;
            int y1 = from[1] + boxH / 2;
            int x2 = to[0];
            int y2 = to[1] + boxH / 2;
            boolean sameColumn = from[0] == to[0];
            String d = sameColumn
                    ? "M " + x1 + " " + y1 + " C " + (x1 + 42) + " " + y1 + ", "
                            + (x2 + boxW + 42) + " " + y2 + ", " + (x2 + boxW) + " " + y2
                    : "M " + x1 + " " + y1 + " C " + (x1 + 55) + " " + y1 + ", "
                            + (x2 - 55) + " " + y2 + ", " + x2 + " " + y2;
            lines.add("<path d=\"" + d + "\" stroke=\"#94a3b8\" stroke-width=\"1.4\" fill=\"none\""
                    + " marker-end=\"url(#arrow)\"><title>" + escapeXml(e.label()) + "</title></path>");
        }

        List<String> boxes = new ArrayList<>();
        for (CanonicalEngineeringGraph.Node n : g.nodes()) {
            int[] p = positions.get(n.id());
            String[] colors = PALETTE.get(n.kind());
            String titleText = escapeXml(n.label())
                    + (n.description().isEmpty() ? "" : " — " + escapeXml(n.description()));
            String subtitleText = n.description().isEmpty() ? n.kind() : n.description();
            boxes.add("<g><title>" + titleText + "</title>"
                    + "<rect x=\"" + p[0] + "\" y=\"" + p[1] + "\" width=\"" + boxW + "\" height=\"" + boxH
                    + "\" rx=\"10\" fill=\"" + colors[0] + "\" stroke=\"" + colors[1] + "\" stroke-width=\"1.1\"/>"
                    + "<text x=\"" + (p[0] + 12) + "\" y=\"" + (p[1] + 27)
                    + "\" font-size=\"13\" font-weight=\"600\" fill=\"" + colors[1] + "\">"
                    + escapeXml(shortText(n.label(), 42)) + "</text>"
                    + "<text x=\"" + (p[0] + 12) + "\" y=\"" + (p[1] + 48)
                    + "\" font-size=\"10.5\" fill=\"#334155\">"
                    + escapeXml(shortText(subtitleText, 47)) + "</text></g>");
        }

        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1134\" height=\"" + height
                + "\" viewBox=\"0 0 1134 " + height + "\" role=\"img\" aria-label=\"" + escapeXml(g.title()) + "\">\n"
                + "<title>" + escapeXml(g.title()) + "</title><desc>" + escapeXml(g.subtitle()) + ". "
                + g.nodes().size() + " nodes and " + g.edges().size() + " relationships.</desc>\n"
                + "<defs><marker id=\"arrow\" viewBox=\"0 0 10 10\" refX=\"8\" refY=\"5\" markerWidth=\"5\""
                + " markerHeight=\"5\" orient=\"auto\"><path d=\"M0 0 L10 5 L0 10 Z\" fill=\"#64748b\"/></marker></defs>\n"
                + "<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n"
                + "<text x=\"30\" y=\"40\" font-size=\"24\" font-weight=\"700\" fill=\"#0f172a\">"
                + escapeXml(shortText(g.title(), 70)) + "</text>\n"
                + "<text x=\"30\" y=\"66\" font-size=\"13\" fill=\"#475569\">" + escapeXml(g.subtitle()) + "</text>\n"
                + "<text x=\"30\" y=\"98\" font-size=\"11\" fill=\"#64748b\">"
                + "Source-derived architecture — not a verified or safety-approved control design</text>\n"
                + String.join("\n", lines) + "\n"
                + String.join("\n", boxes) + "\n"
                + "</svg>\n";
    }

    public static CanonicalEngineeringGraph overviewGraph(List<ModelSource> sortedSources) {
        List<CanonicalEngineeringGraph.Node> nodes = new ArrayList<>();
        List<CanonicalEngineeringGraph.Edge> edges = new ArrayList<>();
        String rootId = addNode(nodes, "KIDE engineering system", "root", 0, "");
        String[][] kinds = {
                { "dml", "Data models" },
                { "op", "Operations" },
                { "mncspec", "Device / control topology" },
                { "cap", "Capabilities" },
                { "activity", "Activity workflows" }
        };
        for (String[] pair : kinds) {
            String catId = addNode(nodes, pair[1], "capability", 1, "");
            edges.add(new CanonicalEngineeringGraph.Edge(rootId, catId, "model layer"));
            for (ModelSource src : sortedSources) {
                if (pair[0].equals(src.kind())) {
                    String fileId = addNode(nodes, src.path(), "data", 2, "");
                    edges.add(new CanonicalEngineeringGraph.Edge(catId, fileId, "source"));
                }
            }
        }
        return CanonicalEngineeringGraph.create(
                "System architecture",
                "All five modelling languages · traceable model inventory",
                nodes,
                edges);
    }

    public static Bundle build(
            String projectId,
            String organizationId,
            String saveStatus,
            String exportedAt,
            List<ModelSource> sources,
            List<NamedGraph> modelGraphs) {
        if (projectId == null || projectId.isBlank()
                || organizationId == null || organizationId.isBlank()
                || sources == null || sources.isEmpty()) {
            throw new GenerationException(
                    "Select a loaded project containing engineering models before exporting.");
        }
        List<ModelSource> sortedSources = sources.stream()
                .sorted(Comparator.comparing(ModelSource::path))
                .toList();

        List<BundleEntry> entries = new ArrayList<>();
        List<Map<String, Object>> diagrams = new ArrayList<>();

        addDiagram(entries, diagrams, "diagrams/00-system-architecture.svg", null,
                overviewGraph(sortedSources));

        int index = 0;
        for (NamedGraph ng : modelGraphs) {
            index++;
            String file = String.format(Locale.ROOT, "diagrams/%02d-%s.svg",
                    index, slug(ng.sourceModel() != null ? ng.sourceModel() : ng.graph().title()));
            addDiagram(entries, diagrams, file, ng.sourceModel(), ng.graph());
        }

        Map<String, Object> modelSet = new LinkedHashMap<>();
        modelSet.put("format", MODELSET_FORMAT);
        modelSet.put("exportedAt", exportedAt);
        List<Map<String, Object>> modelSetFiles = new ArrayList<>();
        for (ModelSource src : sortedSources) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("path", src.path());
            f.put("kind", src.kind());
            f.put("sha256", GenerationHashes.sha256(src.content()));
            f.put("content", src.content());
            modelSetFiles.add(f);
        }
        modelSet.put("files", modelSetFiles);
        entries.add(new BundleEntry("modelset.json", CanonicalJson.pretty(modelSet) + "\n"));

        Map<String, Object> interchange = new LinkedHashMap<>();
        interchange.put("uml", "UML 2.5.1 XMI");
        interchange.put("sysml", "SysML 2.0 textual");
        interchange.put("fidelity", EngineeringModelStandards.FIDELITY);

        List<Map<String, Object>> sourceSummaries = new ArrayList<>();
        for (ModelSource src : sortedSources) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("path", src.path());
            s.put("sha256", GenerationHashes.sha256(src.content()));
            s.put("kind", src.kind());
            sourceSummaries.add(s);
        }

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("format", FORMAT);
        manifest.put("projectId", projectId);
        manifest.put("organizationId", organizationId);
        manifest.put("exportedAt", exportedAt);
        manifest.put("saveStatus", saveStatus);
        manifest.put("status", SNAPSHOT_STATUS);
        manifest.put("note",
                "Derived from the current workspace models. Structural/traceability projection only; not independently conformance-certified or safety-approved.");
        manifest.put("diagrams", diagrams);
        manifest.put("interchange", interchange);
        manifest.put("sources", sourceSummaries);
        manifest.put("modelSet", "modelset.json");

        String manifestJson = CanonicalJson.pretty(manifest) + "\n";
        entries.add(new BundleEntry("manifest.json", manifestJson));

        byte[] zipBytes = buildStoredZip(entries);
        String projectSlug = slug(projectId);
        if (projectSlug.length() > 24) projectSlug = projectSlug.substring(0, 24);
        return new Bundle(
                "kide-engineering-diagrams-" + projectSlug + ".zip",
                zipBytes,
                GenerationHashes.sha256(zipBytes),
                manifestJson,
                List.copyOf(entries));
    }

    private static void addDiagram(
            List<BundleEntry> entries,
            List<Map<String, Object>> diagrams,
            String file,
            String sourceModel,
            CanonicalEngineeringGraph g) {
        String id = file.replaceFirst("^diagrams/", "").replaceFirst("\\.svg$", "");
        String umlXmi = "uml/" + id + ".uml.xmi";
        String sysmlV2 = "sysml-v2/" + id + ".sysml";
        String trace = "interchange/" + id + ".trace.json";
        EngineeringModelStandards.StandardModelProjection projection = EngineeringModelStandards.project(g);

        entries.add(new BundleEntry(file, renderSvg(g)));
        entries.add(new BundleEntry(umlXmi, projection.umlXmi()));
        entries.add(new BundleEntry(sysmlV2, projection.sysmlV2()));
        entries.add(new BundleEntry(trace, projection.traceJson()));

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("file", file);
        entry.put("title", g.title());
        entry.put("sourceModel", sourceModel);
        entry.put("nodeCount", g.nodes().size());
        entry.put("edgeCount", g.edges().size());
        entry.put("umlXmi", umlXmi);
        entry.put("sysmlV2", sysmlV2);
        entry.put("trace", trace);
        diagrams.add(entry);
    }

    private static String addNode(
            List<CanonicalEngineeringGraph.Node> nodes,
            String label,
            String kind,
            int lane,
            String description) {
        String id = "n" + nodes.size();
        nodes.add(new CanonicalEngineeringGraph.Node(id, label, description, lane, kind));
        return id;
    }

    /**
     * Deterministic uncompressed (stored) ZIP with UTF-8 flag and CRC-32,
     * rejecting unsafe relative paths, NUL bytes, and duplicate entry names.
     */
    static byte[] buildStoredZip(List<BundleEntry> entries) {
        Set<String> seen = new HashSet<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream central = new ByteArrayOutputStream();
        int count = 0;

        for (BundleEntry entry : entries) {
            String safePath;
            try {
                safePath = GenerationPaths.requireSafeRelative(entry.path());
            } catch (IllegalArgumentException e) {
                throw new GenerationException(e.getMessage(), e);
            }
            if (entry.content().indexOf('\0') >= 0) {
                throw new GenerationException("Diagram bundle entry contains a NUL byte: " + safePath);
            }
            if (!seen.add(safePath)) {
                throw new GenerationException("Duplicate diagram bundle entry: " + safePath);
            }

            byte[] name = safePath.getBytes(StandardCharsets.UTF_8);
            byte[] body = entry.content().getBytes(StandardCharsets.UTF_8);
            CRC32 crc32 = new CRC32();
            crc32.update(body);
            int crc = (int) crc32.getValue();
            int offset = out.size();

            ByteBuffer local = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
            local.putInt(0, 0x04034b50);
            local.putShort(4, (short) 20);
            local.putShort(6, (short) 0x0800);
            local.putInt(14, crc);
            local.putInt(18, body.length);
            local.putInt(22, body.length);
            local.putShort(26, (short) name.length);
            out.writeBytes(local.array());
            out.writeBytes(name);
            out.writeBytes(body);

            ByteBuffer head = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
            head.putInt(0, 0x02014b50);
            head.putShort(4, (short) 20);
            head.putShort(6, (short) 20);
            head.putShort(8, (short) 0x0800);
            head.putInt(16, crc);
            head.putInt(20, body.length);
            head.putInt(24, body.length);
            head.putShort(28, (short) name.length);
            head.putInt(42, offset);
            central.writeBytes(head.array());
            central.writeBytes(name);
            count++;
        }

        int centralStart = out.size();
        byte[] centralBytes = central.toByteArray();
        out.writeBytes(centralBytes);

        ByteBuffer end = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        end.putInt(0, 0x06054b50);
        end.putShort(8, (short) count);
        end.putShort(10, (short) count);
        end.putInt(12, centralBytes.length);
        end.putInt(16, centralStart);
        out.writeBytes(end.array());
        return out.toByteArray();
    }

    private static String slug(String value) {
        String s = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
        if (s.length() > 45) s = s.substring(0, 45);
        return s.isEmpty() ? "model" : s;
    }

    private static String shortText(String value, int max) {
        return value.length() > max ? value.substring(0, max - 1) + "…" : value;
    }

    private static String escapeXml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
