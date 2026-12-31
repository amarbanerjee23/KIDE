package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.kide.enterprise.modelrepo.ModelPath;
import com.kide.enterprise.modelrepo.ModelRepository;
import com.kide.enterprise.modelrepo.ModelSnapshot;

/**
 * Shared desktop and enterprise service for exporting {@code kide.engineering-diagrams/1}
 * archives containing AST-derived SVG diagrams, UML 2.5.1 XMI, SysML v2.0 textual
 * packages, {@code kide.standard-model-trace/1} sidecars, and {@code modelset.json}.
 */
public final class ProjectDiagramExportService {
    private static final Map<String, String> EXTENSION_KIND = Map.of(
            ".dml", "dml",
            ".op", "op",
            ".mncspec", "mncspec",
            ".cap", "cap",
            ".activity", "activity");

    private static final Pattern DECL_PATTERN = Pattern.compile(
            "\\b(DataModel|Operation|InterfaceDescription|ControlNode|Capability|ActivityDiagram|Activity)\\s+([A-Za-z_][A-Za-z0-9_]*)");

    private final ModelRepository models;

    public ProjectDiagramExportService(ModelRepository models) {
        this.models = Objects.requireNonNull(models, "models");
    }

    public record ApiResult(
            String filename,
            String format,
            String bundleSha256,
            String bundleBase64,
            String manifestJson,
            int diagramCount,
            int sourceCount) { }

    public ApiResult exportDiagrams(
            String projectId,
            String organizationId,
            String saveStatus,
            String exportedAt) {
        String effectiveExportedAt = (exportedAt == null || exportedAt.isBlank())
                ? Instant.now().toString()
                : exportedAt.trim();
        String effectiveSaveStatus = (saveStatus == null || saveStatus.isBlank())
                ? "saved"
                : saveStatus.trim();

        List<ModelPath> allPaths = models.list().stream()
                .sorted(Comparator.comparing(ModelPath::value))
                .toList();

        List<EngineeringDiagramBundle.ModelSource> sources = new ArrayList<>();
        List<EngineeringDiagramBundle.NamedGraph> graphs = new ArrayList<>();

        for (ModelPath path : allPaths) {
            String kind = kindFor(path.value());
            if (kind == null) continue;
            ModelSnapshot snapshot = models.read(path).orElse(null);
            if (snapshot == null) continue;
            String content = new String(snapshot.content(), StandardCharsets.UTF_8);
            if (content.indexOf('\0') >= 0) {
                throw new GenerationException("Model file contains a NUL byte: " + path.value());
            }
            sources.add(new EngineeringDiagramBundle.ModelSource(path.value(), kind, content));
            graphs.add(new EngineeringDiagramBundle.NamedGraph(
                    path.value(), extractGraph(path.value(), kind, content)));
        }

        if (sources.isEmpty()) {
            throw new GenerationException(
                    "Project contains no exportable engineering models (.dml, .op, .mncspec, .cap, .activity).");
        }

        EngineeringDiagramBundle.Bundle bundle = EngineeringDiagramBundle.build(
                projectId,
                organizationId,
                effectiveSaveStatus,
                effectiveExportedAt,
                sources,
                graphs);

        return new ApiResult(
                bundle.filename(),
                EngineeringDiagramBundle.FORMAT,
                bundle.sha256(),
                Base64.getEncoder().encodeToString(bundle.bytes()),
                bundle.manifestJson(),
                graphs.size() + 1,
                sources.size());
    }

    private static String kindFor(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : EXTENSION_KIND.entrySet()) {
            if (lower.endsWith(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private static CanonicalEngineeringGraph extractGraph(String path, String kind, String content) {
        List<CanonicalEngineeringGraph.Node> nodes = new ArrayList<>();
        List<CanonicalEngineeringGraph.Edge> edges = new ArrayList<>();
        String rootId = "n0";
        nodes.add(new CanonicalEngineeringGraph.Node(rootId, path, kind.toUpperCase(Locale.ROOT) + " model", 0, "root"));

        Map<String, String> seen = new LinkedHashMap<>();
        Matcher matcher = DECL_PATTERN.matcher(content);
        while (matcher.find()) {
            String keyword = matcher.group(1);
            String name = matcher.group(2);
            String key = keyword + ":" + name;
            if (seen.containsKey(key)) continue;
            String id = "n" + nodes.size();
            String nodeKind = switch (keyword) {
                case "DataModel" -> "data";
                case "Operation" -> "operation";
                case "InterfaceDescription" -> "device";
                case "ControlNode" -> "root";
                case "Capability" -> "capability";
                case "ActivityDiagram", "Activity" -> "activity";
                default -> "signal";
            };
            String label = keyword + ": " + name;
            nodes.add(new CanonicalEngineeringGraph.Node(id, label, "", 1, nodeKind));
            edges.add(new CanonicalEngineeringGraph.Edge(rootId, id, "declares"));
            seen.put(key, id);
        }

        return CanonicalEngineeringGraph.create(
                path,
                "KIDE " + kind.toUpperCase(Locale.ROOT) + " · model-derived engineering diagram",
                nodes,
                edges);
    }
}
