# 贡献约定

本仓是 naiwa-player 与 naiwa-pili 共用的源码，任何改动都会经 git subtree 进入两个宿主，因此全部走 PR。

## 规则

1. **全流程 PR 制，禁止直接向 `main` 提交或推送**：Issue → 分支（`feat/<n>-slug`、`fix/<n>-slug`、`docs/<n>-slug` …）→ 本地验证 → PR（正文关联 `Closes #N` / `Refs #N`）→ Review → Squash Merge。
2. **本地门禁**：`./scripts/ci.sh`（OpenJDK 21）必须 0 失败、0 警告。
3. **模块边界**：`*-logic` 保持纯 Kotlin/JVM，零 `android.*`、零 Regex；单文件 ≤ 800 行；只用 Kotlin 2.1 兼容语法、JVM target 11；不写死 Compose 动效，宿主耦合一律参数 / 接口注入，默认值保持两宿主现有行为。改对外 API 时在 PR 中写明两宿主各自要改什么。
4. **零凭据、零二进制**：不提交账号凭据、密钥、本机路径、内网地址、第三方片源名称或域名；不提交 `.so` / `.aar` / `.jar` 等构建产物（Gradle wrapper 除外），FFmpeg 等由宿主声明。
5. **真机相关改动**：涉及声场、渲染或交互的改动，需在至少一个宿主中经 PICO 模拟器或授权真机核验，截图贴在 PR 中，不入库。
