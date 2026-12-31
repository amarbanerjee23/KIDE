import { describe, expect, it } from "vitest";
import { LANGUAGE_ASSETS } from "../src/languageAssets";
import {
  classifyKeyword,
  grammarFor,
  semanticNodeClass,
  tokenClass
} from "../src/semanticPalette";

describe("KIDE/web canonical semantic palette parity", () => {
  it("maps GLSP diagram node.type values to the four canonical semantic classes", () => {
    expect(semanticNodeClass("kide:mnc-interface")).toBe("diagram-node-capability");
    expect(semanticNodeClass("kide:capability")).toBe("diagram-node-capability");
    expect(semanticNodeClass("kide:activity")).toBe("diagram-node-activity");
    expect(semanticNodeClass("kide:mnc-operating-state")).toBe("diagram-node-data");
    expect(semanticNodeClass("kide:data-model")).toBe("diagram-node-data");
    expect(semanticNodeClass("kide:mnc-control-node")).toBe("diagram-node-structure");
  });

  it("emits semantic TextMate keyword scopes across all six KIDE DSLs", () => {
    expect(LANGUAGE_ASSETS).toHaveLength(6);

    for (const asset of LANGUAGE_ASSETS) {
      const grammar = grammarFor(asset) as unknown as {
        repository: { keywords: { patterns: { name: string; match: string }[] } };
      };
      const scopes = grammar.repository.keywords.patterns.map((p) => p.name);
      expect(scopes.length).toBeGreaterThanOrEqual(2);
      for (const scope of scopes) {
        expect(scope).toMatch(/^keyword\.(capability|activity|data|structure)\.kide$/);
      }
    }

    expect(classifyKeyword("Capability")).toBe("capability");
    expect(classifyKeyword("Activity")).toBe("activity");
    expect(classifyKeyword("DataModel")).toBe("data");
    expect(classifyKeyword("Package")).toBe("structure");

    expect(tokenClass(["source.kide-cap", "keyword.capability.kide"])).toBe(
      "keyword.capability"
    );
    expect(tokenClass(["source.kide-activity", "keyword.activity.kide"])).toBe(
      "keyword.activity"
    );
    expect(tokenClass(["source.kide-dml", "keyword.data.kide"])).toBe(
      "keyword.data"
    );
    expect(tokenClass(["source.kide-krl", "keyword.structure.kide"])).toBe(
      "keyword.structure"
    );
  });
});
