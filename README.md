# XanaNode Mobile

Created by [Christian Siefen](https://xananode.com/) for the [XanaNode project](https://xananode.com/).

XanaNode Mobile is the Android companion app for the XanaNode stack.

Canonical protocol statement:

XanaNode is a protocol for independently authored knowledge substrates that preserve relationships, provenance, lineage, disagreement, and addressable fragments, so knowledge can move across tools and media without losing its structure.

This repo is no longer just a shell. The app now creates and edits real local substrate folders, opens portable `.substrate` archives plus Core bundle files, preserves whether a substrate is JSON-authored or Markdown-authored when saving nodes, and exports portable `.substrate` archives alongside bundle JSON variants using the same protocol shapes used across the stack.

## Repository substrate source

This repository now also emits its own explicit `substrate-source/` folder. That generated substrate treats Mobile itself as a first-class XanaNode substrate so higher layers can federate with the Mobile repo instead of re-deriving Mobile facts ad hoc.

From `XanaNode-Master/`:

```bash
npm run mobile:build-substrate-source
```

From this repository directly:

```bash
node tools/build-substrate-source.mjs
```

That writes:

- `substrate-source/substrate.json`
- `substrate-source/nodes.json`
- `substrate-source/relationships.json`
- `substrate-source/nodes/*.json`
- preserved raw repository artifacts under `substrate-source/assets/raw/repository/`

## What the app does now

- creates local-first substrate workspaces inside app storage
- writes `substrate.json` plus node files in the substrate's chosen representation
- starts every new node as a provenance-aware mobile draft
- can optionally seed a `start-here` trail, but does not require one
- imports portable `.substrate` archives, `substrate-bundle.json`, and `substrate-bundle.jsonl` into local mobile storage
- exports the active workspace back out as a portable `.substrate`
- writes sibling mobile export files:
  - `<namespace>-main-mobile.bundle.json`
  - `<namespace>-main-mobile.bundle.jsonl`
- exposes lightweight local health checks without treating a starter trail as a protocol requirement
- includes in-app help links back to [XanaNode.com](https://xananode.com) and the public stack repositories

## Compliance model

There is one practical constraint we should be explicit about:

- `@xananode/core` and `@xananode/workspace` are currently Node-first packages
- Android cannot directly run those filesystem-heavy modules in the app runtime as-is

So the current mobile strategy is:

1. Write the exact substrate folder layout and archive format the stack already expects.
2. Keep the mobile authoring rules aligned with Core semantics and accepted substrate transport shapes:
   - stable slugs
   - typed protocol ids
   - draft-first authoring
   - format-preserving save behavior for JSON and Markdown substrates
   - portable `.substrate` packaging
   - Core-compatible bundle JSON and JSONL intake/export
3. Use repo-side verification against the real Core and Workspace packages.

That means Mobile stays honest to the stack now, while we work toward a future shared environment-neutral substrate layer.

## Repo-side verification

The `tools/` folder is the bridge back to the existing stack:

```text
XanaNode-Mobile/tools/
  package.json
  validate-mobile-workspace.mjs
```

After installing the local tool dependencies, you can point the validator at a mobile-generated workspace:

```bash
cd XanaNode-Mobile/tools
npm install
npm run validate-workspace -- ../some-mobile-workspace
```

That script opens the workspace with `@xananode/workspace`, builds artifacts, and exports a portable `.substrate` using the same stack the desktop tools use.

On Windows, the validator now prefers the packaged `xananode-workspace.exe` plus its sibling `app/` runtime folder when that portable runtime is present, and falls back to the in-repo Node path during ordinary development.

## Near-term direction

The next good move is to extract more pure substrate logic out of the Node-only parts of Core and Workspace so Mobile can reuse more of that code directly instead of mirroring portions of it in Kotlin.
