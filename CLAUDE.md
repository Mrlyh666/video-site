# CLAUDE.md

本项目的交付前自检规则统一写在 [AGENTS.md](AGENTS.md)，请先阅读并遵守。

最短路径（仓库根目录）：

```powershell
pwsh scripts/verify.ps1
```

前端单独验收：`cd frontend && npm run verify`（= `npm run test && npm run build`）。