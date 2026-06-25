import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const mobileRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const defaultOutDir = path.join(mobileRoot, "substrate-source");
const generatedAt = new Date().toISOString();

const includeRoots = new Set(["app", "tools"]);
const includeRootFiles = new Set(["README.md", ".gitignore", "build.gradle.kts", "settings.gradle.kts", "gradle.properties"]);
const includeExtensions = new Set([".kt", ".xml", ".json", ".md", ".txt", ".kts", ".properties", ".mjs", ".png", ".webp", ".svg", ""]);

function gitValue(args) {
  const result = spawnSync("git", args, { cwd: mobileRoot, encoding: "utf8", shell: false });
  return result.status === 0 ? result.stdout.trim() : "";
}

function slug(value) {
  return String(value || "")
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

function writeJson(filePath, value) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, `${JSON.stringify(value, null, 2)}\n`);
}

function writeText(filePath, value) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, value);
}

function cleanDir(dir) {
  if (!fs.existsSync(dir)) return;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    fs.rmSync(path.join(dir, entry.name), { recursive: true, force: true, maxRetries: 5, retryDelay: 50 });
  }
}

function sha256File(filePath) {
  const hash = crypto.createHash("sha256");
  hash.update(fs.readFileSync(filePath));
  return `sha256:${hash.digest("hex")}`;
}

function safeAssetRelativePath(relativePath) {
  return String(relativePath || "").replace(/\\/g, "/").replace(/^\.\//, "").replace(/\.\./g, "_");
}

function sourceUrl(relativePath) {
  return `https://github.com/kingc95/XanaNode-Mobile/blob/main/${safeAssetRelativePath(relativePath)}`;
}

function guessMimeType(relativePath) {
  const ext = path.extname(relativePath).toLowerCase();
  if (ext === ".kt") return "text/x-kotlin";
  if (ext === ".xml") return "application/xml";
  if (ext === ".json") return "application/json";
  if (ext === ".kts") return "text/plain";
  if (ext === ".properties") return "text/plain";
  if (ext === ".svg") return "image/svg+xml";
  if (ext === ".png") return "image/png";
  if (ext === ".webp") return "image/webp";
  return "text/plain";
}

function nodeKindFor(relativePath) {
  const clean = safeAssetRelativePath(relativePath);
  const ext = path.extname(clean).toLowerCase();
  if (clean.startsWith("app/src/main/res/") && [".png", ".webp", ".svg", ".xml"].includes(ext)) {
    return {
      type: "media",
      subtype: "mobile_app_asset",
      media_type: [".png", ".webp", ".svg"].includes(ext) ? "image" : "document",
      mime_type: guessMimeType(clean)
    };
  }
  if (clean.startsWith("app/src/") || clean.startsWith("tools/")) {
    return {
      type: "source",
      subtype: "reference_code",
      media_type: "document",
      mime_type: guessMimeType(clean)
    };
  }
  return {
    type: "source",
    subtype: "project_document",
    media_type: "document",
    mime_type: guessMimeType(clean)
  };
}

function titleFor(relativePath) {
  const clean = safeAssetRelativePath(relativePath);
  if (clean === "README.md") return "XanaNode Mobile README";
  if (clean === "app/build.gradle.kts") return "XanaNode Mobile App Build Script";
  if (clean === "build.gradle.kts") return "XanaNode Mobile Root Build Script";
  if (clean === "settings.gradle.kts") return "XanaNode Mobile Settings Script";
  return clean
    .replace(/\.[^.]+$/, "")
    .split("/")
    .filter(Boolean)
    .map((part) => part.replace(/[-_]+/g, " ").replace(/\b\w/g, (c) => c.toUpperCase()))
    .join(" / ");
}

function summaryFor(relativePath, kind) {
  const clean = safeAssetRelativePath(relativePath);
  if (kind.type === "media") return `${clean} is preserved as a mobile application asset in the XanaNode Mobile substrate.`;
  return `${clean} is preserved as a raw Mobile source artifact in the XanaNode Mobile substrate.`;
}

function listRepositoryFiles() {
  const files = [];
  function visit(current) {
    for (const entry of fs.readdirSync(current, { withFileTypes: true })) {
      if (entry.name === ".git" || entry.name === ".gradle" || entry.name === "build" || entry.name === "substrate-source") continue;
      const fullPath = path.join(current, entry.name);
      const relativePath = path.relative(mobileRoot, fullPath).replace(/\\/g, "/");
      const top = relativePath.split("/")[0];
      if (entry.isDirectory()) {
        if (includeRoots.has(top)) visit(fullPath);
        continue;
      }
      if (!entry.isFile()) continue;
      const ext = path.extname(entry.name).toLowerCase();
      if (!includeRootFiles.has(relativePath) && !includeRoots.has(top)) continue;
      if (!includeExtensions.has(ext) && !includeRootFiles.has(relativePath)) continue;
      files.push(relativePath);
    }
  }
  visit(mobileRoot);
  return files.sort((a, b) => a.localeCompare(b));
}

function readTextIfPossible(filePath) {
  const ext = path.extname(filePath).toLowerCase();
  if (![".kt", ".xml", ".json", ".md", ".txt", ".kts", ".properties", ".mjs", ""].includes(ext)) return "";
  try {
    return fs.readFileSync(filePath, "utf8");
  } catch {
    return "";
  }
}

export function buildMobileSubstrateSource(outDir = defaultOutDir) {
  cleanDir(outDir);

  const manifest = {
    id: "xananode.mobile",
    name: "XanaNode Mobile Substrate",
    version: "0.1.0",
    namespace: "xananode.mobile",
    description: "A substrate source built directly from the XanaNode Mobile repository, preserving the Android companion app, Compose screens, intake flows, mobile assets, verifier bridge scripts, and raw project documents as first-class XanaNode records.",
    schema_version: "xananode-core@0.5.0",
    repository: {
      type: "git",
      url: "https://github.com/kingc95/XanaNode-Mobile.git",
      default_branch: "main"
    },
    imports: ["xananode.workspace"],
    build_metadata: {
      built_at: generatedAt,
      git_commit: gitValue(["rev-parse", "HEAD"]),
      git_branch: gitValue(["rev-parse", "--abbrev-ref", "HEAD"]),
      built_by: "xananode-mobile/tools/build-substrate-source.mjs"
    },
    sharing: {
      default_shareable: true,
      rules: [
        {
          selector: { namespace: "xananode.mobile" },
          shareable: true,
          scope: "public",
          reason: "The Mobile substrate is intended to be federated as a public implementation source."
        }
      ]
    }
  };

  const nodes = [
    {
      id: "xananode.mobile:project/xananode-mobile",
      title: "XanaNode Mobile",
      type: "project",
      subtype: "mobile_companion_app",
      importance: 5,
      summary: "The Android companion app for capturing, editing, opening, exporting, and carrying XanaNode substrates on a phone.",
      source_url: "https://github.com/kingc95/XanaNode-Mobile",
      repository: "kingc95/XanaNode-Mobile",
      software_version: "0.1.0",
      relationships: []
    },
    {
      id: "xananode.mobile:source/repository-xananode-mobile",
      title: "XanaNode Mobile Repository",
      type: "source",
      subtype: "git_repository",
      importance: 5,
      summary: "Public Git repository for the XanaNode Mobile reference implementation.",
      source_url: "https://github.com/kingc95/XanaNode-Mobile",
      repository: "kingc95/XanaNode-Mobile",
      rights_status: "external",
      relationships: []
    },
    {
      id: "xananode.mobile:technology/xananode-mobile-android-app",
      title: "XanaNode Mobile Android App",
      type: "technology",
      subtype: "mobile_application",
      importance: 4,
      summary: "The Android application surface used for capture, quick metadata, local substrate editing, and portable export.",
      software_version: "0.1.0",
      relationships: []
    }
  ];

  const relationships = [
    {
      id: "xananode.mobile:rel/repository-documents-mobile-project",
      source: "xananode.mobile:source/repository-xananode-mobile",
      target: "xananode.mobile:project/xananode-mobile",
      type: "documents",
      summary: "The repository documents and carries the Mobile project.",
      asserted_at: generatedAt
    },
    {
      id: "xananode.mobile:rel/mobile-project-implements-workspace",
      source: "xananode.mobile:project/xananode-mobile",
      target: "xananode.workspace:project/xananode-workspace",
      type: "implements",
      summary: "Mobile follows the Workspace/Core substrate contract so captured knowledge can federate cleanly back into the wider stack.",
      asserted_at: generatedAt
    },
    {
      id: "xananode.mobile:rel/mobile-app-supports-mobile-project",
      source: "xananode.mobile:technology/xananode-mobile-android-app",
      target: "xananode.mobile:project/xananode-mobile",
      type: "supports",
      summary: "The Android app is the human-facing capture and intake surface of XanaNode Mobile.",
      asserted_at: generatedAt
    }
  ];

  for (const relativePath of listRepositoryFiles()) {
    const sourcePath = path.join(mobileRoot, relativePath);
    const kind = nodeKindFor(relativePath);
    const localSlug = slug(relativePath.replace(/\.[^.]+$/, "")) || "artifact";
    const nodeId = `xananode.mobile:${kind.type}/artifact-${localSlug}`;
    const assetPath = `assets/raw/repository/${safeAssetRelativePath(relativePath)}`;
    const assetTarget = path.join(outDir, assetPath);
    fs.mkdirSync(path.dirname(assetTarget), { recursive: true });
    fs.copyFileSync(sourcePath, assetTarget);
    const content = readTextIfPossible(sourcePath);
    const contentId = sha256File(sourcePath);

    nodes.push({
      id: nodeId,
      title: titleFor(relativePath),
      type: kind.type,
      subtype: kind.subtype,
      importance:
        relativePath === "README.md" ||
        relativePath === "app/build.gradle.kts" ||
        relativePath.startsWith("app/src/") ||
        relativePath.startsWith("tools/")
          ? 4
          : 3,
      summary: summaryFor(relativePath, kind),
      source_url: sourceUrl(relativePath),
      artifact_path: relativePath,
      asset_path: assetPath,
      asset_role: "repository_source",
      media_type: kind.media_type,
      mime_type: kind.mime_type,
      rights_status: "Apache-2.0",
      content_id: contentId,
      ...(content ? { content } : {}),
      source_snapshot: {
        captured_at: generatedAt,
        source_url: sourceUrl(relativePath),
        method: "archive",
        content_id: contentId,
        rights_status: "Apache-2.0",
        tool: "xananode-mobile/tools/build-substrate-source.mjs"
      },
      relationships: []
    });

    relationships.push({
      id: `xananode.mobile:rel/repository-contains-${localSlug}`,
      source: "xananode.mobile:source/repository-xananode-mobile",
      target: nodeId,
      type: "contains",
      summary: `The Mobile repository contains ${relativePath}.`,
      asserted_at: generatedAt
    });

    if (relativePath.startsWith("app/src/") || relativePath.startsWith("tools/")) {
      relationships.push({
        id: `xananode.mobile:rel/${localSlug}-supports-mobile-project`,
        source: nodeId,
        target: "xananode.mobile:project/xananode-mobile",
        type: "supports",
        summary: `${titleFor(relativePath)} supports the Mobile implementation.`,
        asserted_at: generatedAt
      });
    }
  }

  writeJson(path.join(outDir, "substrate.json"), manifest);
  writeJson(path.join(outDir, "nodes.json"), { nodes });
  writeJson(path.join(outDir, "relationships.json"), { relationships });
  for (const node of nodes) {
    writeJson(path.join(outDir, "nodes", `${node.type}_${slug(node.title)}.json`), node);
  }
  writeText(path.join(outDir, "README.md"), `# XanaNode Mobile Substrate

This folder is the explicit substrate source generated from the XanaNode Mobile repository.

It exists so higher layers can federate with Mobile as a normal substrate instead of inferring Mobile facts ad hoc.

Regenerate it from the repository root with:

\`\`\`powershell
node tools/build-substrate-source.mjs
\`\`\`

Or from \`XanaNode-Master\`:

\`\`\`powershell
npm run mobile:build-substrate-source
\`\`\`
`);

  return {
    outDir,
    manifest,
    nodeCount: nodes.length,
    relationshipCount: relationships.length
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const result = buildMobileSubstrateSource();
  console.log(`Mobile substrate source: ${result.outDir}`);
  console.log(`  Nodes: ${result.nodeCount}`);
  console.log(`  Relationships: ${result.relationshipCount}`);
}
