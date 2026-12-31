import { describe, expect, it } from "vitest";
import { strToU8, zipSync } from "fflate";
import {
  bytesFromBase64,
  bytesToBase64,
  editableText,
  exportProjectArchive,
  importModelSetArchive,
  importProjectArchive,
  MODEL_SET_FORMAT,
  normalizeProjectPath,
  sha256Hex
} from "../src/archive";

describe("project archive boundary", () => {
  it("preserves canonical project files including .krl, .kide/knowledge, and .notation across import/export", () => {
    const tracesJson = JSON.stringify({ revision: 1, links: [] }, null, 2);
    const notationBytes = new Uint8Array([0x7b, 0x22, 0x62, 0x6f, 0x75, 0x6e, 0x64, 0x73, 0x22, 0x3a, 0x5b, 0x5d, 0x7d]);
    const original = zipSync({
      ".kide/schema.properties": strToU8("schema.version=1\n"),
      ".kide/knowledge/traces.json": strToU8(tracesJson),
      "golden.krl": strToU8("knowledge GoldenKrl {}\n"),
      "workflow.activity.notation": notationBytes,
      "model.dml": strToU8("domain Golden")
    });
    const imported = importProjectArchive(original);
    expect(imported.map((entry) => entry.path)).toEqual([
      ".kide/knowledge/traces.json",
      ".kide/schema.properties",
      "golden.krl",
      "model.dml",
      "workflow.activity.notation"
    ]);
    expect(editableText(imported[3])).toBe("domain Golden");

    const roundTrip = importProjectArchive(exportProjectArchive(imported));
    expect(roundTrip.map((entry) => entry.path)).toEqual(
      imported.map((entry) => entry.path)
    );
    expect(roundTrip[0].bytes).toEqual(strToU8(tracesJson));
    expect(roundTrip[2].bytes).toEqual(strToU8("knowledge GoldenKrl {}\n"));
    expect(roundTrip[4].bytes).toEqual(notationBytes);
  });

  it("round-trips arbitrary binary project bytes through promotion encoding", () => {
    const bytes = new Uint8Array([0, 1, 2, 3, 255]);
    expect(bytesFromBase64(bytesToBase64(bytes))).toEqual(bytes);
  });

  it("rejects path traversal and Eclipse workspace metadata", () => {
    expect(() => normalizeProjectPath("../escape.dml")).toThrow(/traversal/i);
    expect(() =>
      normalizeProjectPath(".metadata/workspace.properties")
    ).toThrow(/workspace metadata/i);
    expect(() => normalizeProjectPath("C:/escape.dml")).toThrow(/absolute/i);
  });

  it("imports kide.modelset/1 JSON files via automatic fallback in importProjectArchive", () => {
    const dmlSource = "Package Golden\nDataModel Payload {\n  primitives { int value }\n}\n";
    const mncSource = "Model Golden\nInterfaceDescription Device {\n}\n";
    const payload = JSON.stringify({
      format: MODEL_SET_FORMAT,
      exportedAt: "2026-10-10T00:00:00Z",
      files: [
        { path: "nested/Golden.mncspec", kind: "mncspec", source: mncSource, sha256: sha256Hex(mncSource) },
        { path: "Golden.dml", kind: "dml", source: dmlSource, sha256: sha256Hex(dmlSource) }
      ]
    });

    const imported = importProjectArchive(strToU8(payload));
    expect(imported.map((entry) => entry.path)).toEqual([
      "Golden.dml",
      "nested/Golden.mncspec"
    ]);
    expect(imported[0].mediaType).toBe("text/x-kide-dml");
    expect(imported[1].mediaType).toBe("text/x-kide-mnc");
    expect(editableText(imported[0])).toBe(dmlSource);
    expect(editableText(imported[1])).toBe(mncSource);
  });

  it("rejects invalid, tampered, or unsafe kide.modelset/1 JSON documents", () => {
    const source = "DataModel Demo {}\n";
    const validEntry = {
      path: "Demo.dml",
      kind: "dml",
      source,
      sha256: sha256Hex(source)
    };

    // Tampered checksum
    expect(() =>
      importModelSetArchive(
        strToU8(JSON.stringify({
          format: MODEL_SET_FORMAT,
          files: [{ ...validEntry, source: source + "tampered" }]
        }))
      )
    ).toThrow(/SHA-256/i);

    // Unsupported format
    expect(() =>
      importModelSetArchive(
        strToU8(JSON.stringify({ format: "other/1", files: [validEntry] }))
      )
    ).toThrow(/Unsupported model set format/i);

    // Path traversal
    expect(() =>
      importModelSetArchive(
        strToU8(JSON.stringify({
          format: MODEL_SET_FORMAT,
          files: [{ ...validEntry, path: "../escape.dml" }]
        }))
      )
    ).toThrow(/traversal/i);

    // Case-insensitive duplicate
    expect(() =>
      importModelSetArchive(
        strToU8(JSON.stringify({
          format: MODEL_SET_FORMAT,
          files: [validEntry, { ...validEntry, path: "demo.dml" }]
        }))
      )
    ).toThrow(/duplicate path/i);
  });
});
