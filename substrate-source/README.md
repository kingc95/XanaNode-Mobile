# XanaNode Mobile Substrate

This folder is the explicit substrate source generated from the XanaNode Mobile repository.

It exists so higher layers can federate with Mobile as a normal substrate instead of inferring Mobile facts ad hoc.

Regenerate it from the repository root with:

```powershell
node tools/build-substrate-source.mjs
```

Or from `XanaNode-Master`:

```powershell
npm run mobile:build-substrate-source
```
