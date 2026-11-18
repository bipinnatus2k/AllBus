# 代码质量门禁:Detekt + ktlint

> 配套文档:[architecture.md](architecture.md)、[transit-api-v1.md](transit-api-v1.md)。
> 引入时间:2026-11-19。

## 1. 工具与版本

| 工具 | 版本 | 职责 |
| --- | --- | --- |
| [Detekt](https://detekt.dev) | 2.0.0-alpha.6(`dev.detekt` 插件) | 正确性 / 复杂度 / 异常处理 / 命名 / Compose 语义 |
| [Compose Rules](https://mrmans0n.github.io/compose-rules/) | 0.6.8(`io.nlopez.compose.rules:detekt`) | Compose 专用规则集 |
| [ktlint](https://pinterest.github.io/ktlint/) | 1.8.0(通过 `org.jlleitschuh.gradle.ktlint` 14.2.0) | 格式与代码风格 |

版本选型依据:Detekt 2.0.0-alpha.6 官方兼容矩阵为 Gradle 9.6.1 / Kotlin 2.4.10 / AGP 9.3.1,
与本工程 Gradle 9.7.1 / Kotlin 2.4.20 / AGP 9.4.1 对齐;Compose Rules 0.6.3+ 明确要求该 Detekt 版本。

## 2. 接入方式

所有模块不再逐一声明插件,统一由 `build-logic` 的约定插件 `allbus.quality` 注入:

- `allbus.kotlin.jvm`(纯 JVM 模块)
- `allbus.android.library`(库模块,含 feature 的基类)
- `:app` 在 `plugins {}` 中显式应用 `id("allbus.quality")`

版本与依赖别名集中在 `gradle/libs.versions.toml`;规则文件集中于仓库根:

- `config/detekt/detekt.yml` —— Detekt 覆盖项(`buildUponDefaultConfig = true`,只写与官方默认的差异)
- `.editorconfig` —— ktlint 代码风格(Android Studio 风格,行宽 140)

`./gradlew check` 会自动包含 `detekt` 与 `ktlintCheck`(Android 模块为各 source set / variant 子任务)。

## 3. 常用命令

```bash
# 全项目静态检查(CI 门禁)
./gradlew detekt ktlintCheck

# 自动修复格式(安全,仅改空白/换行/导入顺序/尾随逗号等)
./gradlew ktlintFormat

# 仅检查某个模块
./gradlew :core:gtfs:detekt :core:gtfs:ktlintCheck

# 可选:类型解析版 Detekt(JVM: detektMain/detektTest;Android: detektDebug 等,较慢)。
# 类型解析会额外启用一批规则(如 UseRequire/RedundantSuspendModifier),默认门禁不包含;
# 需要更严格审查时再运行。
./gradlew detektMain detektDebug

# 截图金标准回归(已接入 allbus.screenshots 的模块;screenshotTest 源集的 detekt
# 子任务已含在上面的 detekt 里。用法详见 docs/screenshot-testing.md)
./gradlew verifyPaparazziDebug verifyRoborazziDebug validateDebugScreenshotTest
```

报告位置:各模块 `build/reports/detekt/`(xml/html/md/sarif)与 `build/reports/ktlint/`(txt)。

## 4. 规则取舍

原则:**格式交给 ktlint,Detekt 专注语义**。为此显式关闭了少量与既有风格冲突或双份覆盖的规则:

| 规则 | 处理 | 原因 |
| --- | --- | --- |
| `style.MagicNumber` | 关闭 | GTFS / 交通协议字段常量密集,噪音大;命名常量由 review 与测试保证 |
| `style.MaxLineLength` | 关闭 | 行宽由 ktlint `max_line_length = 140` 统一检查 |
| `style.ReturnCount` | 关闭 | Kotlin 卫语句(early return)是刻意风格 |
| `style.ThrowsCount` | 关闭 | 校验函数对每种非法输入抛出不同异常 |
| `style.LoopWithTooManyJumpStatements` | 关闭 | 逐行解析器(CSV/GTFS/Protobuf)常见多出口 |
| `exceptions.TooGenericExceptionCaught` | 关闭 | 网络 / 插件沙箱边界需捕获宽泛异常 |
| `naming.MatchingDeclarationName` | 关闭 | 单类文件命名由 ktlint `standard:filename` 负责 |
| ktlint `class-signature` / `function-signature` | 关闭 | 保留多行签名的可读性,不强制折叠单行 |
| ktlint `blank-line-between-when-conditions` | 关闭 | 现有代码按语义分组 when 分支 |

同时放宽:`LongMethod.allowedLines = 100`、`CyclomaticComplexMethod.allowedComplexity = 20`、
`LongParameterList.ignoreDefaultParameters = true`(Compose 默认参数)、`TooManyFunctions` 20。
超限的协议解析器 / 摄入管线用 `@Suppress("...")` 就地豁免并注明原因。

Compose 规则集保持默认启用;`ModifierMissing` 等已按 API Guidelines 修正。
内联的上游 `floatingtabbar` 代码在 Gradle 任务层整体排除(见 `QualityConventionPlugin`)。

## 5. 约定

- 新增 Compose 组件遵循 `Modifier` 参数、参数顺序与命名规则;预览函数用 `private`。
- 新增公开 Composable 若发射内容,提供 `modifier: Modifier = Modifier` 并应用到根布局。
- 格式变化请只运行 `ktlintFormat`,不要手工重排,避免无意义 diff。