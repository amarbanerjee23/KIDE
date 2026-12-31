#!/usr/bin/env python3
"""Verify KIDE canonical IR schemas, 4-target codegen parity, and standards bundle export."""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CODEGEN_SRC = ROOT / "com.kide.codegen" / "src" / "com" / "kide" / "codegen"
GOLDEN_DIR = ROOT / "qualification" / "golden" / "canonical-ir"
SCHEMAS_DIR = ROOT / "docs" / "schemas"

JAVA_SOURCES = [
    CODEGEN_SRC / "GenerationException.java",
    CODEGEN_SRC / "GenerationHashes.java",
    CODEGEN_SRC / "GenerationPaths.java",
    CODEGEN_SRC / "GeneratedArtifact.java",
    CODEGEN_SRC / "GenerationTarget.java",
    CODEGEN_SRC / "JavaGenerationTarget.java",
    CODEGEN_SRC / "Ros2PythonGenerationTarget.java",
    CODEGEN_SRC / "Iec61131StGenerationTarget.java",
    CODEGEN_SRC / "ZettaNodeGenerationTarget.java",
    CODEGEN_SRC / "GenerationTargetRegistry.java",
    CODEGEN_SRC / "CanonicalJson.java",
    CODEGEN_SRC / "CanonicalCodegenIr.java",
    CODEGEN_SRC / "CanonicalCodegenRenderer.java",
    CODEGEN_SRC / "CanonicalEngineeringGraph.java",
    CODEGEN_SRC / "EngineeringModelStandards.java",
    CODEGEN_SRC / "EngineeringDiagramBundle.java",
]

DRIVER_SOURCE = r"""
import com.kide.codegen.*;
import java.nio.file.*;
import java.util.*;

public final class CanonicalIrParityRunner {
    public static void main(String[] args) throws Exception {
        Path golden = Path.of(args[0]);
        Path outDir = Path.of(args[1]);
        Files.createDirectories(outDir);

        Map<String, String> versions = GenerationTargetRegistry.defaults().versions();
        if (!versions.equals(Map.of(
                "iec61131-st", "1",
                "java", "1",
                "ros2-python", "1",
                "zetta-node", "1"))) {
            throw new AssertionError("Unexpected registered target versions: " + versions);
        }

        CanonicalCodegenIr ir = CanonicalCodegenIr.fromJson(
                Files.readString(golden.resolve("codegen-ir-v1.json")));
        Map<String, Object> expected = CanonicalJson.parseObject(
                Files.readString(golden.resolve("expected-checksums.json")));

        if (!ir.fingerprint().equals(expected.get("codegenIrFingerprint"))) {
            throw new AssertionError("IR fingerprint mismatch");
        }

        CanonicalCodegenRenderer renderer = new CanonicalCodegenRenderer();
        @SuppressWarnings("unchecked")
        Map<String, Object> targets = (Map<String, Object>) expected.get("targets");
        for (String targetId : CanonicalCodegenRenderer.SUPPORTED_TARGETS) {
            var bundle = renderer.generate(ir, targetId);
            @SuppressWarnings("unchecked")
            Map<String, Object> exp = (Map<String, Object>) targets.get(targetId);
            if (!bundle.bundleFingerprint().equals(exp.get("bundleFingerprint"))) {
                throw new AssertionError(targetId + " bundleFingerprint mismatch");
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> expArts = (List<Map<String, Object>>) exp.get("artifacts");
            if (bundle.artifacts().size() != expArts.size()) {
                throw new AssertionError(targetId + " artifact count mismatch");
            }
            for (int i = 0; i < expArts.size(); i++) {
                var a = bundle.artifacts().get(i);
                var e = expArts.get(i);
                if (!a.path().equals(e.get("path")) || !a.sha256().equals(e.get("sha256"))) {
                    throw new AssertionError(targetId + " artifact mismatch for " + a.path());
                }
                Path dest = outDir.resolve("deploy").resolve(a.path());
                Files.createDirectories(dest.getParent());
                Files.writeString(dest, a.content());
            }
        }

        CanonicalEngineeringGraph graph = CanonicalEngineeringGraph.fromJson(
                Files.readString(golden.resolve("engineering-graph-v1.json")));
        String svg = EngineeringDiagramBundle.renderSvg(graph);
        var proj = EngineeringModelStandards.project(graph);
        @SuppressWarnings("unchecked")
        Map<String, Object> expGraph = (Map<String, Object>) expected.get("engineeringGraph");

        assertEq("svgSha256", GenerationHashes.sha256(svg), (String) expGraph.get("svgSha256"));
        assertEq("umlXmiSha256", GenerationHashes.sha256(proj.umlXmi()), (String) expGraph.get("umlXmiSha256"));
        assertEq("sysmlV2Sha256", GenerationHashes.sha256(proj.sysmlV2()), (String) expGraph.get("sysmlV2Sha256"));
        assertEq("traceJsonSha256", GenerationHashes.sha256(proj.traceJson()), (String) expGraph.get("traceJsonSha256"));

        var diagramBundle = EngineeringDiagramBundle.build(
                "golden-project",
                "golden-org",
                "saved",
                "2026-10-19T00:00:00.000Z",
                List.of(new EngineeringDiagramBundle.ModelSource("Ecre.mncspec", "mncspec", "ControlNode Root {}")),
                List.of(new EngineeringDiagramBundle.NamedGraph("Ecre.mncspec", graph)));
        Files.write(outDir.resolve(diagramBundle.filename()), diagramBundle.bytes());

        // Fail-closed checks: traversal, NUL byte, tampered fingerprint
        for (String targetId : CanonicalCodegenRenderer.SUPPORTED_TARGETS) {
            var target = GenerationTargetRegistry.defaults().require(targetId);
            String ext = switch (targetId) {
                case "java" -> ".java";
                case "ros2-python" -> ".py";
                case "iec61131-st" -> ".st";
                default -> ".js";
            };
            expectFailure(() -> target.generate("T", "Tpl", "../escape" + ext, "FUNCTION_BLOCK A\nEND_FUNCTION_BLOCK\n"));
            expectFailure(() -> target.generate("T", "Tpl", "safe/out" + ext, "bad\0byte"));
        }
        expectFailure(() -> new CanonicalCodegenIr(
                ir.format(), ir.version(), ir.candidateId(), ir.candidateName(),
                ir.candidateFingerprint(), ir.nodes(), "0".repeat(64)));

        System.out.println("KIDE CANONICAL IR PARITY OK: " + ir.fingerprint());
    }

    private static void assertEq(String label, String actual, String expected) {
        if (!actual.equals(expected)) {
            throw new AssertionError(label + " mismatch: actual=" + actual + " expected=" + expected);
        }
    }

    private static void expectFailure(Runnable action) {
        try {
            action.run();
        } catch (GenerationException expected) {
            return;
        }
        throw new AssertionError("Expected GenerationException");
    }
}
"""


def validate_schemas() -> None:
    codegen_schema = json.loads((SCHEMAS_DIR / "kide.codegen-ir.v1.schema.json").read_text(encoding="utf-8"))
    graph_schema = json.loads((SCHEMAS_DIR / "kide.engineering-graph.v1.schema.json").read_text(encoding="utf-8"))
    if codegen_schema.get("properties", {}).get("format", {}).get("const") != "kide.codegen-ir/1":
        raise SystemExit("Invalid kide.codegen-ir/1 schema")
    if graph_schema.get("properties", {}).get("format", {}).get("const") != "kide.engineering-graph/1":
        raise SystemExit("Invalid kide.engineering-graph/1 schema")


def main() -> int:
    validate_schemas()
    with tempfile.TemporaryDirectory(prefix="kide-canonical-ir-") as tmp_str:
        tmp = Path(tmp_str)
        classes = tmp / "classes"
        out_dir = tmp / "out"
        classes.mkdir()
        driver = tmp / "CanonicalIrParityRunner.java"
        driver.write_text(DRIVER_SOURCE, encoding="utf-8")

        subprocess.run(
            ["javac", "-encoding", "UTF-8", "-d", str(classes), *[str(p) for p in JAVA_SOURCES], str(driver)],
            check=True,
        )
        subprocess.run(
            ["java", "-cp", str(classes), "CanonicalIrParityRunner", str(GOLDEN_DIR), str(out_dir)],
            check=True,
        )

        # Validate generated artifacts with real toolchains
        deploy = out_dir / "deploy"
        java_files = sorted(deploy.glob("java/**/*.java"))
        if not java_files:
            raise SystemExit("No generated .java files")
        compiled_java = tmp / "generated-java-classes"
        compiled_java.mkdir()
        subprocess.run(
            ["javac", "-encoding", "UTF-8", "-d", str(compiled_java), *[str(p) for p in java_files]],
            check=True,
        )

        py_files = sorted(deploy.glob("ros2/**/*.py"))
        if not py_files:
            raise SystemExit("No generated .py files")
        subprocess.run([sys.executable, "-m", "py_compile", *[str(p) for p in py_files]], check=True)

        st_files = sorted(deploy.glob("plc/**/*.st"))
        if not st_files:
            raise SystemExit("No generated .st files")
        st_text = st_files[0].read_text(encoding="utf-8")
        if st_text.count("FUNCTION_BLOCK ") == 0 or st_text.count("FUNCTION_BLOCK ") != st_text.count("END_FUNCTION_BLOCK"):
            raise SystemExit("Unbalanced Structured Text FUNCTION_BLOCK markers")

        zetta_pkg = deploy / "zetta" / "package.json"
        json.loads(zetta_pkg.read_text(encoding="utf-8"))

        # Validate kide.engineering-diagrams/1 ZIP bundle
        zips = list(out_dir.glob("kide-engineering-diagrams-*.zip"))
        if len(zips) != 1:
            raise SystemExit(f"Expected one diagram ZIP bundle, found {len(zips)}")
        with zipfile.ZipFile(zips[0], "r") as zf:
            names = set(zf.namelist())
            for required in (
                "manifest.json",
                "modelset.json",
                "diagrams/00-system-architecture.svg",
                "uml/00-system-architecture.uml.xmi",
                "sysml-v2/00-system-architecture.sysml",
                "interchange/00-system-architecture.trace.json",
            ):
                if required not in names:
                    raise SystemExit(f"Diagram ZIP missing required entry: {required}")
            manifest = json.loads(zf.read("manifest.json").decode("utf-8"))
            if manifest.get("format") != "kide.engineering-diagrams/1":
                raise SystemExit("Unexpected diagram manifest format")
            if manifest.get("status") != "snapshot-not-release-approved":
                raise SystemExit("Unexpected diagram manifest status")

    print("KIDE CANONICAL IR & STANDARDS PARITY VERIFIED (java, ros2-python, iec61131-st, zetta-node, diagrams/1)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
