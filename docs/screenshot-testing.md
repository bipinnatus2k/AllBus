# 截图测试三件套(Paparazzi / Roborazzi / Preview Screenshot Testing)

2026-11 接入三套互补的截图回归工具,统一由约定插件 **`allbus.screenshots`** 装配:
模块 `plugins {}` 加一行 `id("allbus.screenshots")` 即获得全部依赖、开关与任务,
按需选其一写测试即可(见 `ScreenshotTestingConventionPlugin.kt` 头注释)。

## 三套工具定位

| 工具 | 渲染方式 | 任务(record → verify) | 金标准位置 | 示范模块 |
|---|---|---|---|---|
| Paparazzi `2.0.0-alpha05.1` | JVM layoutlib | `recordPaparazziDebug` → `verifyPaparazziDebug` | `src/test/snapshots/images/` | `:core:designsystem` |
| Roborazzi `1.79.0` | JVM Robolectric RNG | `recordRoborazziDebug` → `verifyRoborazziDebug` | `src/test/screenshots/` | `:core:component` |
| Preview Screenshot Testing `0.0.1-alpha16` | host-side 渲染 `@PreviewTest @Preview` | `updateDebugScreenshotTest` → `validateDebugScreenshotTest` | `src/screenshotTestDebug/reference/` | `:feature:search` |

三者均无需设备/模拟器。运行 HTML 报告:Paparazzi 见 `build/reports/paparazzi/`;
Preview 工具见 `build/reports/screenshotTest/preview/{variant}/index.html`。

> 2026-11-19 起全部 11 个 Compose 模块(:app、:widget、:core:designsystem、:core:component、
> 7 个 :feature:*)均已接线;application 模块同样支持。上表的示范测试暂落在三个模块,
> 其余模块写测试时零额外配置。

> record 与 verify 不能在同一 Gradle 调用里同时执行(同一个 test 任务无法既录制又比对),分开跑。

## 接入示例

```kotlin
// core/designsystem/build.gradle.kts
plugins {
    id("allbus.android.library")
    alias(libs.plugins.kotlinCompose)
    id("allbus.screenshots")   // 三套工具全部装配
}
```

写测试时统一用 `AllBusTheme(isDarkTheme = …, isDynamicColor = false)`:
dynamic color 依赖 Android 12 动态取色,JVM 渲染必须禁用,金标准才确定。

## 更新金标准的原则

- **渲染意图变更**(改样式/布局)→ 跑对应 record 任务,金标准随代码同提交,review 时看图片 diff;
- **意外变更**(没动 UI 却红了)→ 先跑 HTML 报告找差异根因,禁止无脑 record;
- record 前先跑 `verify` 确认只有预期组件变红。

## Robolectric 与无模拟器约束

本机的真实约束是**无模拟器**(禁嵌套虚拟化的 VM):核心测试须 JVM 本地可跑,
androidTest 写好、他机执行。正因如此三套工具全部选 JVM 免设备方案,其中 Roborazzi
以 Robolectric(Robolectric Native Graphics)为底座——这是工具链的正常组成,不是策略例外。

- Robolectric 依赖由 `allbus.screenshots` 约定插件注入,仅存在于 test 范围;
- 早期设计文档里"禁 Robolectric"的表述并非用户要求(用户 2026-11-19 澄清),已从
  architecture.md §13 移除;用户随后裁定:**功能型测试同样可引入 Robolectric**,
  唯一边界是不涉及模拟器(JVM 本地可跑),androidTest 仍他机执行。
  功能测试要用 Robolectric 时按模块自行加 `testImplementation`,勿全量注入所有模块。

SDK 用 `src/test/resources/robolectric.properties` 钉住(sdk=35):Robolectric 4.18 支持
23..37,但 36+ 的测试 JVM 需要 JDK 21,本工程工具链锁 JDK 17,故取 35,保证金标准跨机稳定。

## 已知限制与坑

1. **Paparazzi × AGP 9.4.1**:官方 changelog 只验证到 AGP 9.0.0(#2114 修复 BaseExtension
   之后),本工程 9.4.1 实测 record/verify 通过(2026-11-19);升级 AGP 后需回归验证。
2. **Paparazzi × Gradle 9 HTML 报告崩溃**(cashapp/paparazzi#2111):约定插件已按官方方案
   禁用模块内 Test 任务 HTML 报告(只剩 XML 报告)。
3. **Preview 工具的 screenshotTest 源集走 JVM 桩变体**:编译类路径上 compose 以
   `org.gradle.jvm.environment=standard-jvm` 的 `*-jvmstubs` 产物解析(host-side 渲染所需),
   API 覆盖与 Android 产物不完全一致——本次踩到 `ExperimentalLayoutApi` 在桩中不存在
   (FlowRow 已稳定)。规则:**screenshotTest 源集内不写 RequiresOptIn 注解引用、
   不用桩未覆盖的 API**;编辑器报"未解析"时以 screenshotTest 编译为准。
4. **Preview 工具参考图里的资源文案跟随渲染器默认 locale**(如 `search_kind_stop` 渲染为
   "Stop"),内联中文字面量不受影响;资源文案变更不影响内联金标准,反之亦然。
5. 三个金标准目录全部入库(build/ 之外),不要 gitignore。

## 质量门禁

- `screenshotTest` 源集已被 detekt 自动覆盖(任务 `detekt{Variant}ScreenshotTestSourceSet`),
  `./gradlew detekt` 即含之;
- 建议纳入发布前自检:`gradlew verifyPaparazziDebug verifyRoborazziDebug validateDebugScreenshotTest`
  (对已接入模块)。
