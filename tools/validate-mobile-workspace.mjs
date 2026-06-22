import path from "node:path";
import { openWorkspace, buildWorkspace, exportWorkspacePack } from "@xananode/workspace";

const target = path.resolve(process.argv[2] || "../app-sample-workspace");

const workspace = await openWorkspace(target);
const built = await buildWorkspace(target);
const exported = await exportWorkspacePack(target, { includePrivate: true });

console.log(JSON.stringify({
  workspace: workspace.rootDir,
  nodes: workspace.nodes.length,
  outputDir: built.outputDir,
  packDir: exported.outputDir,
  archivePath: exported.archivePath
}, null, 2));
