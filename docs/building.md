# 构建 CodFrame

在仓库根目录运行。构建需要 Maven，26.x 目标用 JDK 25。选择与你部署的服务端一致的一行。

| 构建目标 | 命令 |
| --- | --- |
| 26.3 | `bash scripts/build.sh` |
| 26.1.2 | `PAPER_API_VERSION=26.1.2 bash scripts/build.sh` |
| 1.21.11 | `PAPER_API_VERSION=1.21.11 bash scripts/build.sh` |
| 1.21.1 | `PAPER_API_VERSION=1.21.1 bash scripts/build.sh` |

输出为 `dist/CodFrame-1.3.0-<目标>.jar`。这些是构建目标，不是对所有中间版本或 Paper 衍生端的兼容承诺。LastLoginAPI 的接口是编译依赖，不打进 JAR，服务端也可不装。

需要核对 Paper API 坐标或产物名时，查看 [构建脚本](../scripts/build.sh) 和 [pom.xml](../pom.xml)。
