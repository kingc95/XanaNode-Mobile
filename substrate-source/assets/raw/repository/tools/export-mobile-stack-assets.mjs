import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { initWorkspace } from "../../XanaNode-Workspace/src/index.js";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const mobileRoot = path.resolve(scriptDir, "..");
const outRoot = path.resolve(process.argv[2] || "../app/build/generated/xananode-assets");
const protocolRoot = path.resolve(mobileRoot, "../XanaNode-Protocol");
const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "xananode-mobile-bootstrap-"));
const bootstrapWorkspaceDir = path.join(tmpRoot, "workspace");

try {
  await initWorkspace(bootstrapWorkspaceDir, {
    name: "Bootstrap Mobile Substrate",
    namespace: "mobile.bootstrap",
    author: "Bootstrap Author",
    authorId: "bootstrap-author",
    authorEmail: "bootstrap@example.com",
    git: false,
    withHugo: false
  });

  fs.rmSync(outRoot, { recursive: true, force: true });
  fs.mkdirSync(outRoot, { recursive: true });

  const copies = [
    {
      from: path.join(bootstrapWorkspaceDir, "substrate.json"),
      to: path.join(outRoot, "bootstrap", "substrate.json")
    },
    {
      from: path.join(bootstrapWorkspaceDir, ".xananode", "workspace.json"),
      to: path.join(outRoot, "bootstrap", "workspace.json")
    },
    {
      from: path.join(bootstrapWorkspaceDir, ".xananode", "authors.json"),
      to: path.join(outRoot, "bootstrap", "authors.json")
    },
    {
      from: path.join(protocolRoot, "schemas", "xananode-node-types.v0.3.0.json"),
      to: path.join(outRoot, "protocol", "xananode-node-types.v0.3.0.json")
    },
    {
      from: path.join(protocolRoot, "schemas", "xananode-relationship-types.v0.5.0.json"),
      to: path.join(outRoot, "protocol", "xananode-relationship-types.v0.5.0.json")
    },
    {
      from: path.join(protocolRoot, "schemas", "author-profile.schema.json"),
      to: path.join(outRoot, "protocol", "author-profile.schema.json")
    },
    {
      from: path.join(protocolRoot, "schemas", "substrate-manifest.schema.json"),
      to: path.join(outRoot, "protocol", "substrate-manifest.schema.json")
    },
    {
      from: path.join(protocolRoot, "registry", "canonical-schemas.json"),
      to: path.join(outRoot, "protocol", "canonical-schemas.json")
    },
    {
      from: path.join(protocolRoot, "registry", "namespaces.json"),
      to: path.join(outRoot, "protocol", "namespaces.json")
    },
    {
      from: path.join(protocolRoot, "media", "images", "xananode-icon.svg"),
      to: path.join(outRoot, "branding", "xananode-icon.svg")
    }
  ];

  for (const copy of copies) {
    fs.mkdirSync(path.dirname(copy.to), { recursive: true });
    fs.copyFileSync(copy.from, copy.to);
  }
} finally {
  fs.rmSync(tmpRoot, { recursive: true, force: true });
}
