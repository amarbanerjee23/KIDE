import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]


class CanonicalIrParityContractTest(unittest.TestCase):
    def test_schemas_and_golden_fixtures_exist_and_are_valid_json(self):
        codegen_schema = json.loads(
            (ROOT / "schemas" / "kide.codegen-ir.v1.schema.json").read_text(encoding="utf-8")
        )
        self.assertEqual(
            codegen_schema["properties"]["format"]["const"], "kide.codegen-ir/1"
        )

        graph_schema = json.loads(
            (ROOT / "schemas" / "kide.engineering-graph.v1.schema.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(
            graph_schema["properties"]["format"]["const"], "kide.engineering-graph/1"
        )

        golden_ir = json.loads(
            (ROOT / "schemas" / "fixtures" / "golden-codegen-ir.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(golden_ir["format"], "kide.codegen-ir/1")
        self.assertEqual(len(golden_ir["fingerprint"]), 64)

        golden_graph = json.loads(
            (ROOT / "schemas" / "fixtures" / "golden-engineering-graph.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(golden_graph["format"], "kide.engineering-graph/1")
        self.assertGreater(len(golden_graph["nodes"]), 0)

        checksums = json.loads(
            (ROOT / "schemas" / "fixtures" / "golden-checksums.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(
            set(checksums["codegen"].keys()),
            {"java", "ros2-python", "iec61131-st", "zetta-node"},
        )
        self.assertEqual(checksums["codegenIrFingerprint"], golden_ir["fingerprint"])
        for key in ("umlXmiSha256", "sysmlV2Sha256", "traceSha256", "svgSha256"):
            self.assertEqual(len(checksums["standards"][key]), 64)

    def test_default_target_registry_declares_all_four_targets(self):
        registry = (
            ROOT
            / "com.kide.codegen"
            / "src"
            / "com"
            / "kide"
            / "codegen"
            / "GenerationTargetRegistry.java"
        ).read_text(encoding="utf-8")
        for target_class in (
            "JavaGenerationTarget",
            "Ros2PythonGenerationTarget",
            "Iec61131StGenerationTarget",
            "ZettaNodeGenerationTarget",
        ):
            self.assertIn(target_class, registry)


if __name__ == "__main__":
    unittest.main()
