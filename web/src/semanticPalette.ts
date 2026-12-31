import type { IRawGrammar } from "vscode-textmate";
import type { LanguageAsset } from "./languageAssets";

export type SemanticKeywordCategory = "capability" | "activity" | "data" | "structure";

export const CANONICAL_KIDE_HEX = {
  capability: "#5284E2",
  activity: "#E2982E",
  data: "#3EA676",
  structureLight: "#606E85",
  structureDark: "#8A95A8"
} as const;

const CAPABILITY_KEYWORDS = new Set([
  "Capability",
  "InterfaceDescription",
  "compatible",
  "component",
  "interface",
  "implements",
  "providesControlCapabilities",
  "commands",
  "Command",
  "Commands",
  "events",
  "Event",
  "alarms",
  "Alarm",
  "responses",
  "Response",
  "Responses",
  "ResponseAggregation",
  "fireable",
  "receivable",
  "raised",
  "subscribable",
  "subscribe",
  "fire",
  "raise",
  "requireCapability",
  "Publish",
  "SubscribableItemList",
  "CommandResponseBlock",
  "EventBlock",
  "AlarmBlock",
  "expectedResponse",
  "received"
]);

const ACTIVITY_KEYWORDS = new Set([
  "Activity",
  "ActivityDiagram",
  "activities",
  "Action",
  "Operation",
  "Operations",
  "operation",
  "operations",
  "execute",
  "nextActivity",
  "nextActivityDiagram",
  "childActivityDiagram",
  "requireOperation",
  "conditions",
  "interruptedBy",
  "interrupts",
  "entryAction",
  "exitAction",
  "transition",
  "trigger",
  "time",
  "secs",
  "mins",
  "hrs",
  "days",
  "async",
  "onFail",
  "onSuccess",
  "Validate",
  "query",
  "select",
  "match",
  "bind"
]);

const DATA_KEYWORDS = new Set([
  "DataModel",
  "DataPoint",
  "DataPoints",
  "DataPointBlock",
  "data",
  "dataPoints",
  "primitives",
  "composites",
  "inputData",
  "inputParameters",
  "parameters",
  "parameterTranslations",
  "translatedParameters",
  "providesOutcomes",
  "outcome",
  "produces",
  "result",
  "results",
  "final",
  "return",
  "output",
  "boolean",
  "int",
  "integer",
  "float",
  "decimal",
  "string",
  "date",
  "object",
  "literal",
  "iri",
  "fact",
  "true",
  "false",
  "Value",
  "Values",
  "Min",
  "Max",
  "Possible",
  "subscribedDataPoints",
  "subscribedEvents",
  "subscribedAlarms",
  "operatingStates",
  "states",
  "startStates",
  "endStates",
  "currentState",
  "nextState"
]);

export function semanticNodeClass(type: string): string {
  const normalized = type.toLowerCase();
  if (
    normalized.includes("capability") ||
    normalized.includes("interface") ||
    normalized.includes("component")
  ) {
    return "diagram-node-capability";
  }
  if (
    normalized.includes("activity") ||
    normalized.includes("action") ||
    normalized.includes("operation") ||
    normalized.includes("workflow")
  ) {
    return "diagram-node-activity";
  }
  if (
    normalized.includes("data") ||
    normalized.includes("outcome") ||
    normalized.includes("operating-state") ||
    normalized.includes("state") ||
    normalized.includes("dml")
  ) {
    return "diagram-node-data";
  }
  return "diagram-node-structure";
}

export function classifyKeyword(keyword: string): SemanticKeywordCategory {
  if (CAPABILITY_KEYWORDS.has(keyword)) return "capability";
  if (ACTIVITY_KEYWORDS.has(keyword)) return "activity";
  if (DATA_KEYWORDS.has(keyword)) return "data";
  return "structure";
}

function escapeKeywords(keywords: string[]): string {
  return keywords
    .map((keyword) => keyword.replace(/[.*+?^$()|[\]{}\\]/g, "\\$&"))
    .join("|");
}

export function grammarFor(asset: LanguageAsset): IRawGrammar {
  const buckets: Record<SemanticKeywordCategory, string[]> = {
    capability: [],
    activity: [],
    data: [],
    structure: []
  };
  for (const keyword of asset.keywords) {
    buckets[classifyKeyword(keyword)].push(keyword);
  }

  const keywordPatterns: { name: string; match: string }[] = [];
  const categories: SemanticKeywordCategory[] = [
    "capability",
    "activity",
    "data",
    "structure"
  ];
  for (const category of categories) {
    const escaped = escapeKeywords(buckets[category]);
    if (escaped) {
      keywordPatterns.push({
        name: `keyword.${category}.kide`,
        match: "\\b(?:" + escaped + ")\\b"
      });
    }
  }

  const raw = {
    scopeName: asset.scope_name,
    patterns: [
      { include: "#comments" },
      { include: "#strings" },
      { include: "#numbers" },
      { include: "#keywords" }
    ],
    repository: {
      comments: {
        patterns: [
          { name: "comment.line.double-slash.kide", match: "//.*$" },
          {
            name: "comment.block.kide",
            begin: "/\\*",
            end: "\\*/"
          }
        ]
      },
      strings: {
        patterns: [
          {
            name: "string.quoted.double.kide",
            begin: "\"",
            end: "\"",
            patterns: [{ name: "constant.character.escape.kide", match: "\\\\." }]
          },
          {
            name: "string.quoted.single.kide",
            begin: "'",
            end: "'",
            patterns: [{ name: "constant.character.escape.kide", match: "\\\\." }]
          }
        ]
      },
      numbers: {
        patterns: [
          {
            name: "constant.numeric.kide",
            match: "(?<![A-Za-z0-9_])-?\\b(?:\\d+(?:\\.\\d+)?(?:[Ee]-?\\d+)?)\\b"
          }
        ]
      },
      keywords: {
        patterns: keywordPatterns
      }
    }
  };
  return raw as unknown as IRawGrammar;
}

export function tokenClass(scopes: string[]): string {
  for (let index = scopes.length - 1; index >= 0; index -= 1) {
    const scope = scopes[index];
    if (scope.startsWith("comment")) return "comment";
    if (scope.startsWith("string")) return "string";
    if (scope.startsWith("constant.numeric")) return "number";
    if (scope.startsWith("keyword.capability")) return "keyword.capability";
    if (scope.startsWith("keyword.activity")) return "keyword.activity";
    if (scope.startsWith("keyword.data")) return "keyword.data";
    if (scope.startsWith("keyword.structure")) return "keyword.structure";
    if (scope.startsWith("keyword")) return "keyword.structure";
  }
  return "";
}
