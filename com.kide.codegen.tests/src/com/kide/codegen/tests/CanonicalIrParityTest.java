package com.kide.codegen.tests;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.kide.codegen.CanonicalCodegenIr;
import com.kide.codegen.CanonicalCodegenRenderer;
import com.kide.codegen.CanonicalEngineeringGraph;
import com.kide.codegen.CanonicalJson;
import com.kide.codegen.EngineeringDiagramBundle;
import com.kide.codegen.EngineeringModelStandards;
import com.kide.codegen.GenerationException;
import com.kide.codegen.GenerationHashes;
import com.kide.codegen.GenerationTargetRegistry;

public class CanonicalIrParityTest {
    @Test
    public void defaultRegistryRegistersAllFourDeploymentTargets() {
        Map<String, String> versions = GenerationTargetRegistry.defaults().versions();
        assertEquals(Map.of(
                "iec61131-st", "1",
                "java", "1",
                "ros2-python", "1",
                "zetta-node", "1"), versions);
    }

    @Test
    public void allFourTargetsEnforceSafeRelativePathsAndRejectNulBytes() {
        GenerationTargetRegistry registry = GenerationTargetRegistry.defaults();
        for (String targetId : CanonicalCodegenRenderer.SUPPORTED_TARGETS) {
            var target = registry.require(targetId);
            String ext = switch (targetId) {
                case "java" -> ".java";
                case "ros2-python" -> ".py";
                case "iec61131-st" -> ".st";
                case "zetta-node" -> ".js";
                default -> throw new AssertionError(targetId);
            };
            assertThrows(GenerationException.class,
                    () -> target.generate("T", "Tpl", "../escape" + ext, "FUNCTION_BLOCK A\nEND_FUNCTION_BLOCK\n"));
            assertThrows(GenerationException.class,
                    () -> target.generate("T", "Tpl", "safe/out" + ext, "bad\0content"));
        }
    }

    @Test
    public void canonicalIrRendersDeterministicBundlesForAllFourTargets() {
        CanonicalCodegenIr ir = CanonicalCodegenIr.create(
                CanonicalCodegenIr.CODEGEN_VERSION,
                "cand-1",
                "IrrigationDesign",
                "a".repeat(64),
                List.of(new CanonicalCodegenIr.ControlNode(
                        "ValveCtrl",
                        "ValveInterface",
                        List.of(new CanonicalCodegenIr.Signal(
                                "openValve",
                                List.of(new CanonicalCodegenIr.Parameter("duration", "int")))),
                        List.of(new CanonicalCodegenIr.Signal("valveOpened", List.of())),
                        List.of(),
                        List.of(new CanonicalCodegenIr.Signal("overPressure", List.of())))));

        CanonicalCodegenRenderer renderer = new CanonicalCodegenRenderer();
        for (String targetId : CanonicalCodegenRenderer.SUPPORTED_TARGETS) {
            var first = renderer.generate(ir, targetId);
            var second = renderer.generate(ir, targetId);
            assertEquals(first.bundleFingerprint(), second.bundleFingerprint());
            assertEquals("1", first.targetVersion());
            assertEquals(ir.fingerprint(), first.modelFingerprint());
            assertTrue(!first.artifacts().isEmpty());
        }
    }

    @Test
    public void tamperedIrFingerprintFailsClosed() {
        CanonicalCodegenIr valid = CanonicalCodegenIr.create(
                CanonicalCodegenIr.CODEGEN_VERSION,
                "cand-1",
                "Design",
                "a".repeat(64),
                List.of(new CanonicalCodegenIr.ControlNode(
                        "NodeA", "IfaceA", List.of(), List.of(), List.of(), List.of())));
        assertThrows(GenerationException.class, () -> new CanonicalCodegenIr(
                valid.format(),
                valid.version(),
                valid.candidateId(),
                valid.candidateName(),
                valid.candidateFingerprint(),
                valid.nodes(),
                "0".repeat(64)));
    }

    @Test
    public void engineeringGraphExportsStandardsAndZipBundleDeterministically() {
        CanonicalEngineeringGraph graph = CanonicalEngineeringGraph.create(
                "Sample.mncspec",
                "KIDE MNCSPEC · model-derived engineering diagram",
                List.of(
                        new CanonicalEngineeringGraph.Node("n0", "Control node: Ctrl", "", 0, "root"),
                        new CanonicalEngineeringGraph.Node("n1", "Interface: Dev", "", 1, "device")),
                List.of(new CanonicalEngineeringGraph.Edge("n0", "n1", "implements")));

        var projection = EngineeringModelStandards.project(graph);
        assertTrue(projection.umlXmi().contains("http://www.omg.org/spec/UML/20161101"));
        assertTrue(projection.sysmlV2().contains("package KIDE_"));
        assertTrue(projection.traceJson().contains("kide.standard-model-trace/1"));

        var bundle = EngineeringDiagramBundle.build(
                "proj-1",
                "org-1",
                "saved",
                "2026-10-19T00:00:00.000Z",
                List.of(new EngineeringDiagramBundle.ModelSource("Sample.mncspec", "mncspec", "ControlNode Ctrl {}")),
                List.of(new EngineeringDiagramBundle.NamedGraph("Sample.mncspec", graph)));
        assertTrue(bundle.manifestJson().contains("kide.engineering-diagrams/1"));
        assertTrue(bundle.manifestJson().contains("snapshot-not-release-approved"));
        assertEquals(64, bundle.sha256().length());
        assertEquals(GenerationHashes.sha256(bundle.bytes()), bundle.sha256());
    }

    @Test
    public void goldenFixturesMatchExpectedChecksumsWhenAvailable() throws Exception {
        Path golden = Path.of("..", "qualification", "golden", "canonical-ir");
        if (!Files.isDirectory(golden)) {
            golden = Path.of("qualification", "golden", "canonical-ir");
        }
        if (!Files.isDirectory(golden)) return;

        CanonicalCodegenIr ir = CanonicalCodegenIr.fromJson(
                Files.readString(golden.resolve("codegen-ir-v1.json")));
        Map<String, Object> expected = CanonicalJson.parseObject(
                Files.readString(golden.resolve("expected-checksums.json")));
        assertEquals(expected.get("codegenIrFingerprint"), ir.fingerprint());

        CanonicalCodegenRenderer renderer = new CanonicalCodegenRenderer();
        @SuppressWarnings("unchecked")
        Map<String, Object> targets = (Map<String, Object>) expected.get("targets");
        for (String targetId : CanonicalCodegenRenderer.SUPPORTED_TARGETS) {
            var bundle = renderer.generate(ir, targetId);
            @SuppressWarnings("unchecked")
            Map<String, Object> exp = (Map<String, Object>) targets.get(targetId);
            assertEquals(exp.get("bundleFingerprint"), bundle.bundleFingerprint());
        }

        CanonicalEngineeringGraph graph = CanonicalEngineeringGraph.fromJson(
                Files.readString(golden.resolve("engineering-graph-v1.json")));
        var proj = EngineeringModelStandards.project(graph);
        @SuppressWarnings("unchecked")
        Map<String, Object> expGraph = (Map<String, Object>) expected.get("engineeringGraph");
        assertEquals(expGraph.get("svgSha256"), GenerationHashes.sha256(EngineeringDiagramBundle.renderSvg(graph)));
        assertEquals(expGraph.get("umlXmiSha256"), GenerationHashes.sha256(proj.umlXmi()));
        assertEquals(expGraph.get("sysmlV2Sha256"), GenerationHashes.sha256(proj.sysmlV2()));
        assertEquals(expGraph.get("traceJsonSha256"), GenerationHashes.sha256(proj.traceJson()));
    }
}
