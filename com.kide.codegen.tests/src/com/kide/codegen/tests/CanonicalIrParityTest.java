package com.kide.codegen.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kide.codegen.CanonicalCodegenBundle;
import com.kide.codegen.CanonicalCodegenIr;
import com.kide.codegen.CanonicalCodegenRenderer;
import com.kide.codegen.CanonicalEngineeringGraph;
import com.kide.codegen.EngineeringDiagramBundleExporter;
import com.kide.codegen.EngineeringDiagramBundleExporter.DiagramBundle;
import com.kide.codegen.EngineeringDiagramBundleExporter.DiagramInput;
import com.kide.codegen.EngineeringDiagramBundleExporter.ExportContext;
import com.kide.codegen.EngineeringDiagramBundleExporter.SourceModelFile;
import com.kide.codegen.EngineeringStandardsProjector;
import com.kide.codegen.EngineeringStandardsProjector.StandardModelProjection;
import com.kide.codegen.EngineeringSvgRenderer;
import com.kide.codegen.GeneratedArtifact;
import com.kide.codegen.GenerationException;
import com.kide.codegen.GenerationHashes;
import com.kide.codegen.GenerationTarget;
import com.kide.codegen.GenerationTargetRegistry;

public class CanonicalIrParityTest {
    @Test
    public void defaultRegistryRegistersAllFourDeploymentTargets() {
        GenerationTargetRegistry registry = GenerationTargetRegistry.defaults();
        Map<String, String> versions = registry.versions();

        assertEquals(Set.of("java", "ros2-python", "iec61131-st", "zetta-node"), versions.keySet());
        assertEquals("1", versions.get("java"));
        assertEquals("1", versions.get("ros2-python"));
        assertEquals("1", versions.get("iec61131-st"));
        assertEquals("1", versions.get("zetta-node"));
    }

    @Test
    public void allTargetsRejectPathTraversalAndNulBytes() {
        GenerationTargetRegistry registry = GenerationTargetRegistry.defaults();
        for (String targetId : List.of("java", "ros2-python", "iec61131-st", "zetta-node")) {
            GenerationTarget target = registry.require(targetId);
            String ext = switch (targetId) {
                case "java" -> ".java";
                case "ros2-python" -> ".py";
                case "iec61131-st" -> ".st";
                default -> ".js";
            };
            assertThrows(
                    GenerationException.class,
                    () -> target.generate("Bad", "T", "../escape/File" + ext, "content"));
            assertThrows(
                    GenerationException.class,
                    () -> target.generate("Bad", "T", "safe/File" + ext, "bad\0content"));
        }
    }

    @Test
    public void canonicalCodegenIrMatchesGoldenChecksumsAcrossAllFourTargets() throws Exception {
        Path root = repoRoot();
        String irJson = Files.readString(root.resolve("schemas/fixtures/golden-codegen-ir.json"));
        JsonObject expectedRoot = JsonParser.parseString(
                Files.readString(root.resolve("schemas/fixtures/golden-checksums.json")))
                .getAsJsonObject();

        CanonicalCodegenIr ir = CanonicalCodegenIr.fromJson(irJson);
        assertEquals(
                expectedRoot.get("codegenIrFingerprint").getAsString(),
                ir.fingerprint());

        CanonicalCodegenRenderer renderer = new CanonicalCodegenRenderer();
        JsonObject expectedCodegen = expectedRoot.getAsJsonObject("codegen");

        for (String targetId : List.of("java", "ros2-python", "iec61131-st", "zetta-node")) {
            CanonicalCodegenBundle bundle = renderer.render(ir, targetId);
            JsonObject expectedTarget = expectedCodegen.getAsJsonObject(targetId);

            assertEquals(expectedTarget.get("targetVersion").getAsString(), bundle.targetVersion());
            assertEquals(expectedTarget.get("generator").getAsString(), bundle.generator());
            assertEquals(expectedTarget.get("modelFingerprint").getAsString(), bundle.modelFingerprint());
            assertEquals(expectedTarget.get("bundleFingerprint").getAsString(), bundle.bundleFingerprint());

            JsonArray expectedArtifacts = expectedTarget.getAsJsonArray("artifacts");
            assertEquals(expectedArtifacts.size(), bundle.artifacts().size());
            for (int i = 0; i < expectedArtifacts.size(); i++) {
                JsonObject expectedArtifact = expectedArtifacts.get(i).getAsJsonObject();
                GeneratedArtifact actual = bundle.artifacts().get(i);
                assertEquals(expectedArtifact.get("path").getAsString(), actual.path());
                assertEquals(expectedArtifact.get("mediaType").getAsString(), actual.mediaType());
                assertEquals(expectedArtifact.get("bytes").getAsInt(), actual.bytes().length);
                assertEquals(
                        expectedArtifact.get("sha256").getAsString(),
                        GenerationHashes.sha256(actual.bytes()));
            }

            if ("java".equals(targetId)) {
                compileGeneratedJava(bundle.artifacts());
            }
        }
    }

    @Test
    public void canonicalEngineeringGraphMatchesGoldenStandardsAndSvgChecksums() throws Exception {
        Path root = repoRoot();
        String graphJson = Files.readString(
                root.resolve("schemas/fixtures/golden-engineering-graph.json"));
        JsonObject expectedStandards = JsonParser.parseString(
                Files.readString(root.resolve("schemas/fixtures/golden-checksums.json")))
                .getAsJsonObject()
                .getAsJsonObject("standards");

        CanonicalEngineeringGraph graph = CanonicalEngineeringGraph.fromJson(graphJson);
        StandardModelProjection projection = EngineeringStandardsProjector.project(graph);
        String svg = EngineeringSvgRenderer.render(graph);

        assertEquals(EngineeringStandardsProjector.TRACE_FORMAT, projection.trace().format());
        assertEquals(EngineeringStandardsProjector.FIDELITY, projection.trace().fidelity());
        assertEquals(
                expectedStandards.get("umlXmiSha256").getAsString(),
                GenerationHashes.sha256(projection.umlXmi()));
        assertEquals(
                expectedStandards.get("sysmlV2Sha256").getAsString(),
                GenerationHashes.sha256(projection.sysmlV2()));
        assertEquals(
                expectedStandards.get("traceSha256").getAsString(),
                GenerationHashes.sha256(projection.trace().toJson()));
        assertEquals(
                expectedStandards.get("svgSha256").getAsString(),
                GenerationHashes.sha256(svg));

        DiagramBundle bundle = EngineeringDiagramBundleExporter.export(
                List.of(new SourceModelFile(
                        "GreenhouseControl.mncspec",
                        "mncspec",
                        "ControlNode IrrigationSupervisor {}")),
                List.of(new DiagramInput("GreenhouseControl.mncspec", graph)),
                new ExportContext(
                        "project-123",
                        "org-456",
                        "saved",
                        "2026-10-19T00:00:00.000Z"));

        assertEquals("kide-engineering-diagrams-project-123.zip", bundle.filename());
        assertEquals(64, bundle.sha256().length());
        Map<String, String> zipEntries = readZip(bundle.zipBytes());
        assertTrue(zipEntries.containsKey("diagrams/00-system-architecture.svg"));
        assertTrue(zipEntries.containsKey("diagrams/01-greenhousecontrol-mncspec.svg"));
        assertTrue(zipEntries.containsKey("uml/01-greenhousecontrol-mncspec.uml.xmi"));
        assertTrue(zipEntries.containsKey("sysml-v2/01-greenhousecontrol-mncspec.sysml"));
        assertTrue(zipEntries.containsKey("interchange/01-greenhousecontrol-mncspec.trace.json"));
        assertTrue(zipEntries.containsKey("modelset.json"));
        assertTrue(zipEntries.containsKey("manifest.json"));

        JsonObject manifest = JsonParser.parseString(zipEntries.get("manifest.json")).getAsJsonObject();
        assertEquals("kide.engineering-diagrams/1", manifest.get("format").getAsString());
        assertEquals("snapshot-not-release-approved", manifest.get("status").getAsString());
        String note = manifest.get("note").getAsString().toLowerCase();
        assertTrue(note.contains("not independently conformance-certified"));
        assertFalse(note.contains("is conformance-certified"));
    }

    @Test
    public void tamperedIrAndDanglingGraphEdgesFailClosed() throws Exception {
        Path root = repoRoot();
        String irJson = Files.readString(root.resolve("schemas/fixtures/golden-codegen-ir.json"));
        String tampered = irJson.replace("GreenhouseIrrigation", "TamperedController");
        assertThrows(GenerationException.class, () -> CanonicalCodegenIr.fromJson(tampered));

        String danglingGraph = """
                {
                  "format": "kide.engineering-graph/1",
                  "title": "Bad",
                  "subtitle": "",
                  "nodes": [
                    { "id": "n0", "label": "Node", "description": "", "lane": 0, "kind": "root" }
                  ],
                  "edges": [
                    { "from": "n0", "to": "missing", "label": "uses" }
                  ]
                }
                """;
        assertThrows(GenerationException.class, () -> CanonicalEngineeringGraph.fromJson(danglingGraph));
    }

    private static void compileGeneratedJava(List<GeneratedArtifact> artifacts) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull("JDK javac compiler must be available", compiler);
        Path tempDir = Files.createTempDirectory("kide-canonical-java-");
        try {
            List<String> args = new ArrayList<>();
            args.add("-encoding");
            args.add("UTF-8");
            args.add("-d");
            args.add(tempDir.resolve("classes").toString());
            Files.createDirectories(tempDir.resolve("classes"));
            for (GeneratedArtifact artifact : artifacts) {
                Path source = tempDir.resolve(artifact.path());
                Files.createDirectories(source.getParent());
                Files.write(source, artifact.bytes());
                args.add(source.toString());
            }
            int result = compiler.run(null, null, null, args.toArray(String[]::new));
            assertEquals("Generated Java source must compile cleanly with javac", 0, result);
        } finally {
            try (var stream = Files.walk(tempDir)) {
                for (Path p : stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    private static Map<String, String> readZip(byte[] bytes) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
                zis.closeEntry();
            }
        }
        return entries;
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("schemas"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate KIDE repository root containing schemas/");
    }
}
