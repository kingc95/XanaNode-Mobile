import fs from "node:fs";
import path from "node:path";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { openWorkspace, buildWorkspace, exportWorkspacePack } from "@xananode/workspace";

const target = path.resolve(process.argv[2] || "../app-sample-workspace");
const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

function resolveWorkspaceExecutable() {
  if (process.platform !== "win32") return null;
  const root = path.resolve(__dirname, "..", "..");
  const executable = path.join(root, "XanaNode-Workspace", "dist", "win-x64", "xananode-workspace.exe");
  const runtimeDir = path.join(root, "XanaNode-Workspace", "dist", "win-x64", "app");
  return fs.existsSync(executable) && fs.existsSync(runtimeDir) ? { executable, runtimeDir } : null;
}

function runWorkspaceExecutable(args) {
  const tool = resolveWorkspaceExecutable();
  if (!tool) return null;
  return new Promise((resolve, reject) => {
    const child = spawn(tool.executable, [...args, "--json"], {
      cwd: path.dirname(tool.executable),
      shell: false
    });
    let stdout = "";
    let stderr = "";
    child.stdout.on("data", (chunk) => {
      stdout += chunk.toString();
    });
    child.stderr.on("data", (chunk) => {
      stderr += chunk.toString();
    });
    child.once("error", reject);
    child.once("close", (code) => {
      if (code === 0) {
        resolve(JSON.parse(stdout));
        return;
      }
      try {
        const payload = JSON.parse(stderr || stdout);
        reject(new Error(payload.error || payload.message || `Workspace executable exited with code ${code}`));
      } catch {
        reject(new Error(stderr.trim() || stdout.trim() || `Workspace executable exited with code ${code}`));
      }
    });
  });
}

const cliOpen = await (runWorkspaceExecutable(["open", target])?.catch(() => null) ?? Promise.resolve(null));
const cliBuild = await (runWorkspaceExecutable(["build", target])?.catch(() => null) ?? Promise.resolve(null));
const cliExport = await (runWorkspaceExecutable(["export", target])?.catch(() => null) ?? Promise.resolve(null));

const workspace = cliOpen?.data ? { rootDir: cliOpen.data.root_dir, nodes: Array.from({ length: cliOpen.data.counts?.nodes || 0 }) } : await openWorkspace(target);
const built = cliBuild?.data ? { outputDir: cliBuild.data.output_dir } : await buildWorkspace(target);
const exported = cliExport?.data ? { outputDir: cliExport.data.output_dir, archivePath: cliExport.data.archive_path } : await exportWorkspacePack(target, { includePrivate: true });

console.log(JSON.stringify({
  workspace: workspace.rootDir,
  nodes: workspace.nodes.length,
  outputDir: built.outputDir,
  packDir: exported.outputDir,
  archivePath: exported.archivePath
}, null, 2));
