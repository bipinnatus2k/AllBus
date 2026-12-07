# :core:designsystem 章程(工单 16)

**建在 mochi 之上的、AllBus 自己的语义组件。** 判定标准(新组件拿到手,依次问):

1. 它表达 AllBus 的领域语义吗(到站/线路/站点/方向/满载度/实时状态)?是 → 放这里。
2. 它只是布局结构件(无领域含义)?是 → 去 `:core:component`。

**依赖规则**:mochi 由本 module 以 `api` 暴露——这是全仓库唯一允许(且必须)import mochi 的 core 层;
feature 经本 module 间接获得 mochi,若 feature 需要新语义组件,加在这里而不是直接 import mochi。

**既有收敛裁定**:
- 空态/错误态:`EmptyState`/`ErrorState`(本 module)是唯一入口,经 `RealtimeStateView` 消费;
  主页一族用的 `MochiEmptyState` 允许保留(等价封装,迁移不做强制)。
- 「线路行」「站点行」当前三套/两套实现(工单 16 遗留):收敛方向是
  `:feature:home` 的 `RouteRowItem`/`StopRowItem` 为主干(携带实时槽),
  搜索结果行保留(展示形态不同,不强行合并)。
- `DirectionSwitcher` 已删(被 RouteMetaBar 的图标按钮替代,2026-12 工单 15)。
