# 内置 GTFS 示例：埃乌克公交（MZK Ełk）

一个**只有 `plugin.json`、零 JS** 的后端插件（`allbus.gtfs/1`），用于演示
「声明即用」：宿主原生下载/摄入 GTFS 静态包、解码 GTFS-RT 并映射为六种领域查询。

- 城市/机构：波兰埃乌克（Ełk），MZK Ełk
- 静态 GTFS：<https://mkuran.pl/gtfs/elk.zip>
- GTFS-RT（车辆位置 + 行程更新合并 feed）：<https://mkuran.pl/gtfs/elk.pb>
- 数据发布：<https://mkuran.pl/gtfs/>，许可 **CC0 1.0**
- 能力（宿主派生）：线路目录 / 线路详情 / 站点到站 / 站点搜索 / 线路实时 / 公告

## 在应用内使用

1. 打开设置 → 后端列表，启用并激活「埃乌克公交（波兰）」。
2. 等待准备卡片 `Ready(... 线路 · ... 站 · feed 版本)`。
3. 搜索线路号或站名（波兰语），进入线路/站点详情。

默认后端仍是离线 demo；本示例只在被激活后参与查询（静态包会随应用启动在后台机会式准备）。

## 作为可安装 zip 分发

```powershell
# Windows PowerShell(已验证)
cd plugins/gtfs-elk/src/main/resources/plugin/gtfs-elk
Compress-Archive -Path plugin.json -DestinationPath ..\..\..\..\build\gtfs-elk.zip -Force
```

```bash
# macOS / Linux
cd plugins/gtfs-elk/src/main/resources/plugin/gtfs-elk
zip ../../../../build/gtfs-elk.zip plugin.json
```

zip 根只能有 `plugin.json`（安装器只接受 js/json/txt；`jar` 生成的 META-INF 会被拒）。
然后在设置页「安装插件(.zip)」选择该 zip。

## 相关文档

- 协议与错误矩阵：[docs/gtfs-native.md](../../../docs/gtfs-native.md)
- 作者指南：[docs/plugin-authoring.md](../../../docs/plugin-authoring.md) §1.1
- 他机验收：[docs/manual-e2e-checklist.md](../../../docs/manual-e2e-checklist.md) §6.1