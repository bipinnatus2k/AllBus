# :core:component 章程(工单 16)

**不含业务的通用结构件。** 判定标准(新组件拿到手,依次问):

1. 它引用了公交领域类型吗(`Route*`/`Stop*`/`Site*`)?引用了 → 去 `:core:designsystem`。
2. 它是 mochi 库已有组件的 AllBus 参数化吗?是 → 去 `:core:designsystem`(语义层)。
3. 两个都否——纯布局/图标/列表/工具(AppScaffold、AppListItem、AppIcon、AllBusDockBar)→ 放这里。

**依赖规则**:本 module 不依赖任何 `:feature:*`;对 mochi 经 `:core:designsystem` 的 `api` 传递可见,
但新代码**不直接 import mochi**——统一走 designsystem 的语义层,液态玻璃材质决策只在一处。

2026-12 清理(工单 15):删除零调用的 FloatingTabBar 一族(966 行,被 AllBusDockBar 替代)、
QuarkTextField(被 MochiSearchBar 替代);源码目录从 `src/main/java` 统一为 `src/main/kotlin`。
