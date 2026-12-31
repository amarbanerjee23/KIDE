package com.kide.codegen;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.kide.codegen.CanonicalEngineeringGraph.GraphEdge;
import com.kide.codegen.CanonicalEngineeringGraph.GraphNode;
import com.kide.codegen.CanonicalEngineeringGraph.NodeKind;
import com.kide.codegen.EngineeringDiagramBundleExporter.DiagramBundle;
import com.kide.codegen.EngineeringDiagramBundleExporter.DiagramInput;
import com.kide.codegen.EngineeringDiagramBundleExporter.ExportContext;
import com.kide.codegen.EngineeringDiagramBundleExporter.SourceModelFile;
import com.kide.enterprise.modelrepo.ModelPath;
import com.kide.enterprise.modelrepo.ModelRepository;
import com.kide.enterprise.modelrepo.ModelSnapshot;

public final class ProjectEngineeringDiagramService {
    private static final Pattern DECL_PATTERN = Pattern.compile(
            "(?m)^\\s*(DataModel|Operation|ControlNode|InterfaceDescription|Capability|ActivityDiagram|Activity)\\s+([A-Za-z_][A-Za-z0-9_]*)");

    private final ModelRepository models;

    public ProjectEngineeringDiagramService(ModelRepository models) {
        this.models = Objects.requireNonNull(models, "models");
    }

    public record ExportApiResult(
            String format,
            String filename,
            String sha256,
            String bundleBase64,
            String manifestJson) { }

    public ExportApiResult exportProject(
            String projectId,
            String organizationId,
            String saveStatus,
            String exportedAt) {
        List<ModelPath> modelPaths = models.list().stream()
                .sorted(Comparator.comparing(ModelPath::value))
                .toList();
        List<SourceModelFile> sources = new ArrayList<>();
        List<DiagramInput> diagrams = new ArrayList<>();

        for (ModelPath path : modelPaths) {
            String kind = dslKindForPath(path.value());
            if (kind == null) {
                continue;
            }
            Optional<ModelSnapshot> snapshot = models.read(path);
            if (snapshot.isEmpty()) {
                continue;
            }
            String content = new String(snapshot.get().content(), StandardCharsets.UTF_8);
            if (content.trim().isEmpty()) {
                throw new GenerationException(
                        "Cannot export diagrams for empty model '" + path.value() + "'.");
            }
            sources.add(new SourceModelFile(path.value(), kind, content));
            diagrams.add(new DiagramInput(path.value(), graphFromSource(path.value(), kind, content)));
        }

        if (sources.isEmpty()) {
            throw new GenerationException(
                    "Select a loaded project containing engineering models before exporting.");
        }

        DiagramBundle bundle = EngineeringDiagramBundleExporter.export(
                sources,
                diagrams,
                new ExportContext(projectId, organizationId, saveStatus, exportedAt));
        return new ExportApiResult(
                EngineeringDiagramBundleExporter.BUNDLE_FORMAT,
                bundle.filename(),
                bundle.sha256(),
                Base64.getEncoder().encodeToString(bundle.zipBytes()),
                bundle.manifestJson());
    }

    public static CanonicalEngineeringGraph graphFromSource(String path, String kind, String source) {
        List<GraphNode> nodes = new ArrayList<>();
        List<GraphEdge> edges = new ArrayList<>();
        String rootId = "n0";
        nodes.add(new GraphNode(
                rootId,
                "Model: " + path,
                "KIDE " + kind.toUpperCase(Locale.ROOT) + " source model",
                0,
                NodeKind.ROOT));

        Matcher matcher = DECL_PATTERN.matcher(source);
        while (matcher.find()) {
            String declType = matcher.group(1);
            String name = matcher.group(2);
            String nodeId = "n" + nodes.size();
            NodeKind nodeKind = switch (declType) {
                case "DataModel" -> NodeKind.DATA;
                case "Operation" -> NodeKind.OPERATION;
                case "ControlNode" -> NodeKind.ROOT;
                case "InterfaceDescription" -> NodeKind.DEVICE;
                case "Capability" -> NodeKind.CAPABILITY;
                case "Activity", "ActivityDiagram" -> NodeKind.ACTIVITY;
                default -> NodeKind.SIGNAL;
            };
            int lane = nodeKind == NodeKind.ROOT || nodeKind == NodeKind.CAPABILITY ? 1 : 2;
            nodes.add(new GraphNode(nodeId, declType + ": " + name, "", lane, nodeKind));
            edges.add(new GraphEdge(rootId, nodeId, "declares"));
        }

        if (nodes.size() == 1) {
            throw new GenerationException(
                    "Resolve model syntax errors before exporting diagrams: no declared elements in " + path);
        }

        return CanonicalEngineeringGraph.of(
                path,
                "KIDE " + kind.toUpperCase(Locale.ROOT) + " \u00b7 model-derived engineering diagram",
                nodes,
                edges);
    }

    public static String dslKindForPath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".dml")) return "dml";
        if (lower.endsWith(".op")) return "op";
        if (lower.endsWith(".mncspec")) return "mncspec";
        if (lower.endsWith(".cap")) return "cap";
        if (lower.endsWith(".activity")) return "activity";
        return null;
    }
}
