# 从源码构建

Paper API 的目标映射见[构建脚本](../scripts/build.sh)。

安装 Maven，并使用能读取目标 Paper API 的 JDK。在仓库根目录运行：

```bash
bash scripts/build.sh                     # Paper 26.3，默认目标
PAPER_API_VERSION=1.21.11 bash scripts/build.sh
PAPER_API_VERSION=26.1.2 bash scripts/build.sh
```

脚本把 JAR 写入 `dist/`。选择与服务器对应的产物，不要混用不同 Paper 目标。项目依赖和字节码目标见 [pom.xml](../pom.xml)。仅运行测试可用 `mvn test`。
