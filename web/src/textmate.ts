import * as monaco from "monaco-editor";
import {
  INITIAL,
  Registry,
  parseRawGrammar,
  type StateStack
} from "vscode-textmate";
import {
  OnigScanner,
  OnigString,
  loadWASM
} from "vscode-oniguruma";
import onigWasmUrl from "vscode-oniguruma/release/onig.wasm?url";
import { LANGUAGE_ASSETS } from "./languageAssets";
import { classifyKeyword, grammarFor, tokenClass } from "./semanticPalette";

let registration: Promise<void> | undefined;
let themesDefined = false;

export function defineKideMonacoThemes(): void {
  if (themesDefined) return;
  themesDefined = true;

  monaco.editor.defineTheme("kide-light", {
    base: "vs",
    inherit: true,
    rules: [
      { token: "keyword.capability", foreground: "2B61C7", fontStyle: "bold" },
      { token: "keyword.activity", foreground: "A46200", fontStyle: "bold" },
      { token: "keyword.data", foreground: "1F7A52", fontStyle: "bold" },
      { token: "keyword.structure", foreground: "606E85", fontStyle: "bold" },
      { token: "keyword", foreground: "606E85", fontStyle: "bold" },
      { token: "string", foreground: "1F7A52" },
      { token: "number", foreground: "A46200" },
      { token: "comment", foreground: "606E85", fontStyle: "italic" }
    ],
    colors: {
      "editor.background": "#FFFFFF",
      "editor.foreground": "#1F2430",
      "editorLineNumber.foreground": "#606E85",
      "editorLineNumber.activeForeground": "#5284E2",
      "editorCursor.foreground": "#5284E2"
    }
  });

  monaco.editor.defineTheme("kide-dark", {
    base: "vs-dark",
    inherit: true,
    rules: [
      { token: "keyword.capability", foreground: "5284E2", fontStyle: "bold" },
      { token: "keyword.activity", foreground: "E2982E", fontStyle: "bold" },
      { token: "keyword.data", foreground: "3EA676", fontStyle: "bold" },
      { token: "keyword.structure", foreground: "8A95A8", fontStyle: "bold" },
      { token: "keyword", foreground: "8A95A8", fontStyle: "bold" },
      { token: "string", foreground: "3EA676" },
      { token: "number", foreground: "E2982E" },
      { token: "comment", foreground: "8A95A8", fontStyle: "italic" }
    ],
    colors: {
      "editor.background": "#141822",
      "editor.foreground": "#E6EAF2",
      "editorLineNumber.foreground": "#8A95A8",
      "editorLineNumber.activeForeground": "#5284E2",
      "editorCursor.foreground": "#5284E2"
    }
  });
}

export function ensureTextMateLanguageSupport(): Promise<void> {
  defineKideMonacoThemes();
  if (!registration) registration = register();
  return registration;
}

async function register(): Promise<void> {
  for (const asset of LANGUAGE_ASSETS) {
    monaco.languages.register({
      id: asset.language_id,
      extensions: ["." + asset.extension],
      aliases: [asset.display_name, asset.id]
    });
  }

  const wasm = await fetch(onigWasmUrl).then((response) => {
    if (!response.ok) throw new Error("Oniguruma WASM could not be loaded.");
    return response.arrayBuffer();
  });
  await loadWASM(wasm);

  const grammars = new Map(
    LANGUAGE_ASSETS.map((asset) => [asset.scope_name, grammarFor(asset)])
  );
  const registry = new Registry({
    onigLib: Promise.resolve({
      createOnigScanner: (sources) => new OnigScanner(sources),
      createOnigString: (value) => new OnigString(value)
    }),
    loadGrammar: async (scopeName) => {
      const raw = grammars.get(scopeName);
      if (!raw) return null;
      return parseRawGrammar(JSON.stringify(raw), scopeName + ".json");
    }
  });

  for (const asset of LANGUAGE_ASSETS) {
    const grammar = await registry.loadGrammar(asset.scope_name);
    if (!grammar) throw new Error("TextMate grammar is unavailable for " + asset.id);
    monaco.languages.setTokensProvider(asset.language_id, {
      getInitialState: () => new TextMateState(INITIAL),
      tokenize(line, state) {
        const previous = state instanceof TextMateState ? state.stack : INITIAL;
        const result = grammar.tokenizeLine(line, previous);
        return {
          endState: new TextMateState(result.ruleStack),
          tokens: result.tokens.map((token) => ({
            startIndex: token.startIndex,
            scopes: tokenClass(token.scopes)
          }))
        };
      }
    });
  }
}

class TextMateState implements monaco.languages.IState {
  constructor(readonly stack: StateStack) {}

  clone(): monaco.languages.IState {
    return new TextMateState(this.stack);
  }

  equals(other: monaco.languages.IState): boolean {
    return other instanceof TextMateState && this.stack.equals(other.stack);
  }
}

export const __test = { classifyKeyword, grammarFor, tokenClass };
