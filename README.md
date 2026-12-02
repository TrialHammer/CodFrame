# CodFrame

给物品展示框上锁。其他玩家可以看到谁锁了展示框，也能预览装备或阅读成书，不必把展品取出来。

## 用法

| 操作 | 结果 | 权限 |
| --- | --- | --- |
| 对准展示框输入 `/codframe`，或潜行并用主手右键 | 锁定或解开自己的锁 | `codframe.use`，默认所有玩家 |
| 普通右键已锁的展示框 | 查看所有者和展品 | 无需管理权限 |
| 用相同操作移除他人的锁 | 管理员解除保护 | `codframe.use` 和 `codframe.admin`，管理节点默认给 OP |

## 安装

使用 Paper 或 Folia，不支持 Spigot。为服务端选择 26.3、26.1.2、1.21.11 或 1.21.1 的构建，把 JAR 放到 `plugins/` 后重启。LastLoginAPI 可协助显示名称，没装也能上锁、解锁和预览。[从源码构建](docs/building.md)

Modrinth 上是原作者已归档的旧版，不能作为此分支 26.x 或 1.21.x 的下载入口。[原版归档](https://modrinth.com/plugin/codframe)

## 原来用 HammerCore 锁框？

保留世界数据。CodFrame 会在展示框加载或被访问时接管旧锁，并保留能读取的所有者。关闭 `migration.hammercore` 只停止转换，已有标记仍受保护。遇到所有者不可读的旧锁，核实后由管理员解除。

提示文字在 `plugins/CodFrame/config.yml`，格式为 MiniMessage。升级会补齐新字段并备份旧文件。损坏或版本过新的配置不会被覆盖，插件先用内置设置，修复后重启。[默认配置](src/main/resources/config.yml)
