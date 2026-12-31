package com.kide.codegen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.kide.codegen.CanonicalEngineeringGraph.GraphEdge;
import com.kide.codegen.CanonicalEngineeringGraph.GraphNode;
import com.kide.codegen.CanonicalEngineeringGraph.NodeKind;
import com.kide.codegen.EngineeringStandardsProjector.StandardModelProjection;

public final class EngineeringDiagramBundleExporter {
    public static final String BUNDLE_FORMAT = "kide.engineering-diagrams/1";
    public static final String MODELSET_FORMAT = "kide.modelset/1";
    public static final String SNAPSHOT_STATUS = "snapshot-not-release-approved";

    private EngineeringDiagramBundleExporter() { }

    public record SourceModelFile(String path, String kind, String source) {
        public SourceModelFile {
            path = GenerationPaths.requireSafeRelative(path);
            kind = Objects.requireNonNull(kind, "kind").trim();
            source = Objects.requireNonNull(source, "source");
            if (kind.isEmpty()) {
                throw new GenerationException("source model kind is required");
            }
            if (source.indexOf('\0') >= 0) {
                throw new GenerationException("source model contains a NUL byte: " + path);
            }
        }
    }

    public record DiagramInput(String sourceModel, CanonicalEngineeringGraph graph) {
        public DiagramInput {
            graph = Objects.requireNonNull(graph, "graph");
        }
    }

    public record ExportContext(
            String projectId,
            String organizationId,
            String saveStatus,
            String exportedAt) {
        public ExportContext {
            projectId = requireNonBlank(projectId, "projectId");
            organizationId = requireNonBlank(organizationId, "organizationId");
            saveStatus = requireNonBlank(saveStatus, "saveStatus");
            exportedAt = (exportedAt == null || exportedAt.isBlank())
                    ? Instant.now().toString()
                    : exportedAt;
        }
    }

    public record DiagramBundle(
            String filename,
            byte[] zipBytes,
            String sha256,
            String manifestJson,
            Map<String, String> entries) {
        public DiagramBundle {
            filename = requireNonBlank(filename, "filename");
            zipBytes = zipBytes.clone();
            sha256 = requireNonBlank(sha256, "sha256");
            manifestJson = requireNonBlank(manifestJson, "manifestJson");
            entries = Map.copyOf(entries);
        }

        @Override
        public byte[] zipBytes() {
            return zipBytes.clone();
        }
    }

    public static DiagramBundle export(
            List<SourceModelFile> sources,
            List<DiagramInput> modelDiagrams,
            ExportContext context) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(modelDiagrams, "modelDiagrams");
        Objects.requireNonNull(context, "context");
        if (sources.isEmpty() || modelDiagrams.isEmpty()) {
            throw new GenerationException(
                    "Select a loaded project containing engineering models before exporting.");
        }

        List<SourceModelFile> sortedSources = sources.stream()
                .sorted(Comparator.comparing(SourceModelFile::path))
                .toList();

        Map<String, String> entries = new LinkedHashMap<>();
        List<Map<String, Object>> manifestDiagrams = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();

        addDiagram(
                "diagrams/00-system-architecture.svg",
                null,
                overviewGraph(sortedSources),
                entries,
                manifestDiagrams,
                seenPaths);

        List<DiagramInput> sortedDiagrams = modelDiagrams.stream()
                .sorted(Comparator.comparing(
                        d -> d.sourceModel() == null ? d.graph().title() : d.sourceModel()))
                .toList();
        for (int index = 0; index < sortedDiagrams.size(); index++) {
            DiagramInput item = sortedDiagrams.get(index);
            String nameBasis = item.sourceModel() != null ? item.sourceModel() : item.graph().title();
            String file = String.format(
                    Locale.ROOT,
                    "diagrams/%02d-%s.svg",
                    index + 1,
                    slug(nameBasis));
            addDiagram(file, item.sourceModel(), item.graph(), entries, manifestDiagrams, seenPaths);
        }

        String modelSetJson = renderModelSetJson(sortedSources, context.exportedAt());
        addEntry("modelset.json", modelSetJson, entries, seenPaths);

        String manifestJson = renderManifestJson(context, manifestDiagrams, sortedSources);
        addEntry("manifest.json", manifestJson, entries, seenPaths);

        byte[] zipBytes = buildDeterministicZip(entries);
        String projectSlug = slug(context.projectId());
        if (projectSlug.length() > 24) {
            projectSlug = projectSlug.substring(0, 24);
        }
        String filename = "kide-engineering-diagrams-" + projectSlug + ".zip";
        return new DiagramBundle(
                filename,
                zipBytes,
                GenerationHashes.sha256(zipBytes),
                manifestJson,
                entries);
    }

    private static void addDiagram(
            String svgPath,
            String sourceModel,
            CanonicalEngineeringGraph graph,
            Map<String, String> entries,
            List<Map<String, Object>> manifestDiagrams,
            Set<String> seenPaths) {
        String id = svgPath.replaceFirst("^diagrams/", "").replaceFirst("\\.svg$", "");
        String umlXmiPath = "uml/" + id + ".uml.xmi";
        String sysmlV2Path = "sysml-v2/" + id + ".sysml";
        String tracePath = "interchange/" + id + ".trace.json";

        StandardModelProjection projection = EngineeringStandardsProjector.project(graph);
        addEntry(svgPath, EngineeringSvgRenderer.render(graph), entries, seenPaths);
        addEntry(umlXmiPath, projection.umlXmi(), entries, seenPaths);
        addEntry(sysmlV2Path, projection.sysmlV2(), entries, seenPaths);
        addEntry(tracePath, projection.trace().toJson(), entries, seenPaths);

        Map<String, Object> record = new LinkedHashMap<>();
        record.put("file", svgPath);
        record.put("title", graph.title());
        record.put("sourceModel", sourceModel);
        record.put("nodeCount", graph.nodes().size());
        record.put("edgeCount", graph.edges().size());
        record.put("umlXmi", umlXmiPath);
        record.put("sysmlV2", sysmlV2Path);
        record.put("trace", tracePath);
        manifestDiagrams.add(record);
    }

    private static void addEntry(
            String path,
            String content,
            Map<String, String> entries,
            Set<String> seenPaths) {
        String safe = GenerationPaths.requireSafeRelative(path);
        if (content.indexOf('\0') >= 0) {
            throw new GenerationException("Exported bundle entry contains a NUL byte: " + safe);
        }
        if (!seenPaths.add(safe)) {
            throw new GenerationException("Duplicate bundle entry path: " + safe);
        }
        entries.put(safe, content);
    }

    public static CanonicalEngineeringGraph overviewGraph(List<SourceModelFile> files) {
        List<GraphNode> nodes = new ArrayList<>();
        List<GraphEdge> edges = new ArrayList<>();
        String root = addNode(nodes, "KIDE engineering system", NodeKind.ROOT, 0, "");
        String[][] kinds = {
                { "dml", "Data models" },
                { "op", "Operations" },
                { "mncspec", "Device / control topology" },
                { "cap", "Capabilities" },
                { "activity", "Activity workflows" },
        };
        for (String[] pair : kinds) {
            String category = addNode(nodes, pair[1], NodeKind.CAPABILITY, 1, "");
            edges.add(new GraphEdge(root, category, "model layer"));
            for (SourceModelFile file : files) {
                if (pair[0].equals(file.kind())) {
                    String leaf = addNode(nodes, file.path(), NodeKind.DATA, 2, "");
                    edges.add(new GraphEdge(category, leaf, "source"));
                }
            }
        }
        return CanonicalEngineeringGraph.of(
                "System architecture",
                "All five modelling languages \u00b7 traceable model inventory",
                nodes,
                edges);
    }

    private static String addNode(
            List<GraphNode> nodes,
            String label,
            NodeKind kind,
            int lane,
            String description) {
        String id = "n" + nodes.size();
        nodes.add(new GraphNode(id, label, description, lane, kind));
        return id;
    }

    private static String renderModelSetJson(List<SourceModelFile> sources, String exportedAt) {
        StringBuilder out = new StringBuilder(1024);
        out.append("{\n");
        out.append("  \"format\": ").append(CanonicalJson.quote(MODELSET_FORMAT)).append(",\n");
        out.append("  \"exportedAt\": ").append(CanonicalJson.quote(exportedAt)).append(",\n");
        out.append("  \"files\": [\n");
        for (int i = 0; i < sources.size(); i++) {
            SourceModelFile file = sources.get(i);
            out.append("    {\n");
            out.append("      \"path\": ").append(CanonicalJson.quote(file.path())).append(",\n");
            out.append("      \"kind\": ").append(CanonicalJson.quote(file.kind())).append(",\n");
            out.append("      \"source\": ").append(CanonicalJson.quote(file.source())).append(",\n");
            out.append("      \"sha256\": ").append(CanonicalJson.quote(GenerationHashes.sha256(file.source()))).append('\n');
            out.append("    }");
            if (i + 1 < sources.size()) out.append(',');
            out.append('\n');
        }
        out.append("  ]\n");
        out.append("}\n");
        return out.toString();
    }

    private static String renderManifestJson(
            ExportContext context,
            List<Map<String, Object>> diagrams,
            List<SourceModelFile> sources) {
        StringBuilder out = new StringBuilder(2048);
        out.append("{\n");
        out.append("  \"format\": ").append(CanonicalJson.quote(BUNDLE_FORMAT)).append(",\n");
        out.append("  \"projectId\": ").append(CanonicalJson.quote(context.projectId())).append(",\n");
        out.append("  \"organizationId\": ").append(CanonicalJson.quote(context.organizationId())).append(",\n");
        out.append("  \"exportedAt\": ").append(CanonicalJson.quote(context.exportedAt())).append(",\n");
        out.append("  \"saveStatus\": ").append(CanonicalJson.quote(context.saveStatus())).append(",\n");
        out.append("  \"status\": ").append(CanonicalJson.quote(SNAPSHOT_STATUS)).append(",\n");
        out.append("  \"note\": ").append(CanonicalJson.quote(
                "Derived from the current open KIDE workspace. Not a certified, reviewed, built or deployed control system. UML/SysML projections are structural trace projections, not independently conformance-certified.")).append(",\n");
        out.append("  \"diagrams\": [\n");
        for (int i = 0; i < diagrams.size(); i++) {
            Map<String, Object> d = diagrams.get(i);
            out.append("    {\n");
            out.append("      \"file\": ").append(CanonicalJson.quote((String) d.get("file"))).append(",\n");
            out.append("      \"title\": ").append(CanonicalJson.quote((String) d.get("title"))).append(",\n");
            String sourceModel = (String) d.get("sourceModel");
            out.append("      \"sourceModel\": ")
                    .append(sourceModel == null ? "null" : CanonicalJson.quote(sourceModel)).append(",\n");
            out.append("      \"nodeCount\": ").append(d.get("nodeCount")).append(",\n");
            out.append("      \"edgeCount\": ").append(d.get("edgeCount")).append(",\n");
            out.append("      \"umlXmi\": ").append(CanonicalJson.quote((String) d.get("umlXmi"))).append(",\n");
            out.append("      \"sysmlV2\": ").append(CanonicalJson.quote((String) d.get("sysmlV2"))).append(",\n");
            out.append("      \"trace\": ").append(CanonicalJson.quote((String) d.get("trace"))).append('\n');
            out.append("    }");
            if (i + 1 < diagrams.size()) out.append(',');
            out.append('\n');
        }
        out.append("  ],\n");
        out.append("  \"interchange\": {\n");
        out.append("    \"uml\": \"UML 2.5.1 XMI\",\n");
        out.append("    \"sysml\": \"SysML 2.0 textual\",\n");
        out.append("    \"fidelity\": ").append(CanonicalJson.quote(EngineeringStandardsProjector.FIDELITY)).append('\n');
        out.append("  },\n");
        out.append("  \"sources\": [\n");
        for (int i = 0; i < sources.size(); i++) {
            SourceModelFile file = sources.get(i);
            out.append("    {\n");
            out.append("      \"path\": ").append(CanonicalJson.quote(file.path())).append(",\n");
            out.append("      \"sha256\": ").append(CanonicalJson.quote(GenerationHashes.sha256(file.source()))).append(",\n");
            out.append("      \"kind\": ").append(CanonicalJson.quote(file.kind())).append('\n');
            out.append("    }");
            if (i + 1 < sources.size()) out.append(',');
            out.append('\n');
        }
        out.append("  ],\n");
        out.append("  \"modelSet\": \"modelset.json\"\n");
        out.append("}\n");
        return out.toString();
    }

    private static byte[] buildDeterministicZip(Map<String, String> entries) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                byte[] body = entry.getValue().getBytes(StandardCharsets.UTF_8);
                CRC32 crc = new CRC32();
                crc.update(body);
                ZipEntry zipEntry = new ZipEntry(entry.getKey());
                zipEntry.setMethod(ZipEntry.STORED);
                zipEntry.setSize(body.length);
                zipEntry.setCompressedSize(body.length);
                zipEntry.setCrc(crc.getValue());
                zipEntry.setTime(0L);
                zos.putNextEntry(zipEntry);
                zos.write(body);
                zos.closeEntry();
            }
        } catch (IOException e) {
            throw new GenerationException("Failed to package engineering diagram bundle", e);
        }
        return baos.toByteArray();
    }

    static String slug(String value) {
        String s = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
        if (s.length() > 45) {
            s = s.substring(0, 45);
        }
        return s.isEmpty() ? "model" : s;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new GenerationException(field + " is required");
        }
        return value;
    }
}
