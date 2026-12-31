import { strFromU8, strToU8, unzipSync, zipSync } from "fflate";
import type { WorkspaceEntry } from "./types";

export const MAX_ARCHIVE_BYTES = 10 * 1024 * 1024;
export const MAX_EXPANDED_BYTES = 20 * 1024 * 1024;
export const MAX_FILE_BYTES = 2 * 1024 * 1024;
export const MAX_FILES = 1000;
export const MODEL_SET_FORMAT = "kide.modelset/1";

const MODEL_SET_EXTENSIONS: Record<string, string> = {
  dml: "dml",
  op: "op",
  mncspec: "mncspec",
  cap: "cap",
  activity: "activity"
};

const TEXT_EXTENSIONS = new Set([
  "activity", "cap", "dml", "json", "krl", "md", "mncspec", "op",
  "properties", "txt", "xml", "yaml", "yml"
]);

function isJsonModelSetPayload(bytes: Uint8Array): boolean {
  let offset = 0;
  // Skip UTF-8 BOM if present.
  if (
    bytes.byteLength >= 3 &&
    bytes[0] === 0xef &&
    bytes[1] === 0xbb &&
    bytes[2] === 0xbf
  ) {
    offset = 3;
  }
  while (offset < bytes.byteLength) {
    const byte = bytes[offset];
    if (byte === 0x20 || byte === 0x09 || byte === 0x0a || byte === 0x0d) {
      offset += 1;
      continue;
    }
    return byte === 0x7b; // '{'
  }
  return false;
}

export function importModelSetArchive(bytes: Uint8Array): WorkspaceEntry[] {
  if (bytes.byteLength > MAX_EXPANDED_BYTES) {
    throw new Error("Model set JSON exceeds the 20 MiB workspace limit.");
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(strFromU8(bytes));
  } catch {
    throw new Error("Archive is not a valid ZIP or kide.modelset/1 JSON document.");
  }

  const doc = parsed as {
    format?: unknown;
    files?: unknown;
  };
  if (doc?.format !== MODEL_SET_FORMAT) {
    throw new Error(
      `Unsupported model set format. Expected ${MODEL_SET_FORMAT}, found ${String(doc?.format ?? "nothing")}.`
    );
  }
  if (!Array.isArray(doc.files) || doc.files.length === 0) {
    throw new Error("Model set contains no files.");
  }
  if (doc.files.length > MAX_FILES) {
    throw new Error("Archive contains too many files.");
  }

  const seenPaths = new Set<string>();
  const entries: WorkspaceEntry[] = [];
  let expanded = 0;

  for (const item of doc.files) {
    const file = item as {
      path?: unknown;
      kind?: unknown;
      source?: unknown;
      sha256?: unknown;
    };
    if (
      !file ||
      typeof file.path !== "string" ||
      typeof file.kind !== "string" ||
      typeof file.source !== "string"
    ) {
      throw new Error("Model set entry is missing path, kind, or source.");
    }

    const path = normalizeProjectPath(file.path);
    const identity = path.toLowerCase();
    if (seenPaths.has(identity)) {
      throw new Error(`Model set contains duplicate path: ${path}`);
    }
    seenPaths.add(identity);

    const expectedKind = MODEL_SET_EXTENSIONS[extensionOf(path)];
    if (!expectedKind || expectedKind !== file.kind) {
      throw new Error(`Model set entry "${path}" has an unknown or mismatched language kind.`);
    }

    if (typeof file.sha256 !== "string" || !/^[0-9a-f]{64}$/.test(file.sha256)) {
      throw new Error(`Model set entry "${path}" is missing a valid SHA-256 checksum.`);
    }
    if (file.sha256 !== sha256Hex(file.source)) {
      throw new Error(`Model set entry "${path}" failed SHA-256 verification.`);
    }

    const encoded = strToU8(file.source);
    if (encoded.byteLength > MAX_FILE_BYTES) {
      throw new Error(`Archive file is too large: ${path}`);
    }
    expanded += encoded.byteLength;
    if (expanded > MAX_EXPANDED_BYTES) {
      throw new Error("Archive expands beyond the 20 MiB workspace limit.");
    }

    entries.push({
      path,
      bytes: encoded,
      mediaType: mediaTypeFor(path),
      source: "archive" as const,
      dirty: false
    });
  }

  return entries.sort((a, b) => a.path.localeCompare(b.path));
}

export function importProjectArchive(bytes: Uint8Array): WorkspaceEntry[] {
  if (isJsonModelSetPayload(bytes)) {
    return importModelSetArchive(bytes);
  }
  if (bytes.byteLength > MAX_ARCHIVE_BYTES) {
    throw new Error("Archive exceeds the 10 MiB compressed upload limit.");
  }

  let expanded = 0;
  let count = 0;
  const unpacked = unzipSync(bytes, {
    filter(file) {
      if (file.name.endsWith("/")) return false;
      count += 1;
      if (count > MAX_FILES) throw new Error("Archive contains too many files.");
      if (file.originalSize > MAX_FILE_BYTES) {
        throw new Error(`Archive file is too large: ${file.name}`);
      }
      expanded += file.originalSize;
      if (expanded > MAX_EXPANDED_BYTES) {
        throw new Error("Archive expands beyond the 20 MiB workspace limit.");
      }
      return true;
    }
  });

  return Object.entries(unpacked)
    .map(([rawPath, value]) => {
      const path = normalizeProjectPath(rawPath);
      return {
        path,
        bytes: value,
        mediaType: mediaTypeFor(path),
        source: "archive" as const,
        dirty: false
      };
    })
    .sort((a, b) => a.path.localeCompare(b.path));
}

export function exportProjectArchive(entries: WorkspaceEntry[]): Uint8Array {
  const archive: Record<string, Uint8Array> = {};
  for (const entry of [...entries].sort((a, b) => a.path.localeCompare(b.path))) {
    archive[normalizeProjectPath(entry.path)] = entry.bytes;
  }
  return zipSync(archive, { level: 6 });
}

export function normalizeProjectPath(raw: string): string {
  if (!raw || raw.length > 512 || raw.includes("\0") || raw.includes("\\")) {
    throw new Error("Archive contains an invalid project path.");
  }
  if (raw.startsWith("/") || /^[A-Za-z]:/.test(raw)) {
    throw new Error("Archive contains an absolute path.");
  }
  const parts = raw.split("/");
  if (parts.some((part) => !part || part === "." || part === "..")) {
    throw new Error("Archive contains a path traversal or empty path segment.");
  }
  if (parts[0] === ".metadata") {
    throw new Error("Eclipse workspace metadata must not be imported as project content.");
  }
  return parts.join("/");
}

export function editableText(entry: WorkspaceEntry): string | null {
  if (!TEXT_EXTENSIONS.has(extensionOf(entry.path))) return null;
  try {
    return strFromU8(entry.bytes);
  } catch {
    return null;
  }
}

export function withText(entry: WorkspaceEntry, text: string): WorkspaceEntry {
  return { ...entry, bytes: strToU8(text), dirty: true };
}

export function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunk = 0x8000;
  for (let offset = 0; offset < bytes.length; offset += chunk) {
    binary += String.fromCharCode(...bytes.subarray(offset, offset + chunk));
  }
  return btoa(binary);
}

export function bytesFromBase64(value: string): Uint8Array {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) {
    bytes[index] = binary.charCodeAt(index);
  }
  return bytes;
}

export function mediaTypeFor(path: string): string {
  switch (extensionOf(path)) {
    case "dml": return "text/x-kide-dml";
    case "cap": return "text/x-kide-capability";
    case "mncspec": return "text/x-kide-mnc";
    case "op": return "text/x-kide-operation";
    case "activity": return "text/x-kide-activity";
    case "krl": return "text/x-kide-krl";
    case "json": return "application/json";
    default: return "text/plain";
  }
}

function extensionOf(path: string): string {
  const name = path.slice(path.lastIndexOf("/") + 1);
  const dot = name.lastIndexOf(".");
  return dot < 0 ? "" : name.slice(dot + 1).toLowerCase();
}

const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
]);

function rotr(value: number, bits: number): number {
  return (value >>> bits) | (value << (32 - bits));
}

export function sha256Hex(text: string): string {
  const bytes = strToU8(text);
  const bitLength = bytes.length * 8;
  const padded = new Uint8Array((((bytes.length + 8) >> 6) + 1) * 64);
  padded.set(bytes);
  padded[bytes.length] = 0x80;
  const view = new DataView(padded.buffer);
  view.setUint32(padded.length - 4, bitLength >>> 0, false);
  view.setUint32(padded.length - 8, Math.floor(bitLength / 2 ** 32), false);

  const h = new Uint32Array([
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
    0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
  ]);
  const w = new Uint32Array(64);

  for (let offset = 0; offset < padded.length; offset += 64) {
    for (let i = 0; i < 16; i += 1) {
      w[i] = view.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 64; i += 1) {
      const a = w[i - 15];
      const b = w[i - 2];
      const s0 = rotr(a, 7) ^ rotr(a, 18) ^ (a >>> 3);
      const s1 = rotr(b, 17) ^ rotr(b, 19) ^ (b >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }

    let [a, b, c, d, e, f, g, hh] = [h[0], h[1], h[2], h[3], h[4], h[5], h[6], h[7]];
    for (let i = 0; i < 64; i += 1) {
      const s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      const ch = (e & f) ^ (~e & g);
      const t1 = (hh + s1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (s0 + maj) >>> 0;
      hh = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h[0] = (h[0] + a) >>> 0;
    h[1] = (h[1] + b) >>> 0;
    h[2] = (h[2] + c) >>> 0;
    h[3] = (h[3] + d) >>> 0;
    h[4] = (h[4] + e) >>> 0;
    h[5] = (h[5] + f) >>> 0;
    h[6] = (h[6] + g) >>> 0;
    h[7] = (h[7] + hh) >>> 0;
  }

  return Array.from(h, (part) => part.toString(16).padStart(8, "0")).join("");
}
