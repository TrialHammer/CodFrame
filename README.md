# CodFrame

CodFrame 保护物品展示框里的物品。玩家仍可预览展示的装备或阅读展示的成书，无需先把物品取出。适用于 Paper 和 Folia，不适用于 Spigot。

## 使用展示框保护

安装插件后，对准展示框输入 `/codframe` 即可锁定或解锁。玩家需要 `codframe.use`，有 `codframe.admin` 的管理员也能移除他人的锁。

如果此前用过 HammerCore 的展示框保护，CodFrame 会在加载或访问展示框时接管旧锁，并保留所有者。若不需要迁移，在[配置](src/main/resources/config.yml)中关闭 `migration.hammercore`。

可在 [Modrinth](https://modrinth.com/plugin/codframe) 获取插件，也可参照[构建说明](docs/building.md)自行打包。
