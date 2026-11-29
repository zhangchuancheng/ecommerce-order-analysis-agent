# 电商订单分析助手

用中文查询 MySQL 订单、商品和销售数据。聊天页默认展示执行过程、实际 SQL 和查询结果。演示问题「2025 年 6 月已完成的订单有几笔，订单总金额是多少？」的参考答案为 **6 笔，11,142.00**。

![聊天页展示六月已完成订单的查询语句和结果](order-demo/results/order-chat.png)

本项目基于 [Spring AI Alibaba DataAgent](https://github.com/spring-ai-alibaba/DataAgent/tree/27e7baa85db868a7364a977031f8f705d5988f1c)。上游提供工作流编排、表结构检索、SQL 生成与错误重试、流式接口和 Nuxt 聊天界面。本仓库补充了订单演示环境、只读业务数据源、可供模型检索的[订单业务规则](order-demo/business-rules.json)、中文问题集和 Java 结果比对工具。原项目说明见 [上游中文 README](README-upstream-zh.md)，代码采用 [Apache 2.0](LICENSE) 许可证。

## 实测结果

2026 年 11 月 29 日，在同一份 MySQL 演示数据上，用本地 `qwen3:4b-instruct` 逐题回答 10 个中文问题。最终一次完整运行通过 **10/10**，每题的实际结果与独立执行的参考 SQL 一致。这一成绩限于仓库内的固定测试集。[逐题 SQL 和结果](order-demo/results/verified-run.json)

| 版本 | 通过题数 | 本轮观察 |
| --- | --- | --- |
| [初始版本](order-demo/results/baseline.json) | 7/10 | 商品销量、订单去重和空月份金额各有一题失败 |
| [加入订单业务规则](order-demo/results/business-rules.json) | 8/10 | 羽绒服销量题通过 |
| [保留原始提问并调整聚合提示](order-demo/results/prompt-review.json) | 9/10 | 空月份正确返回 0 笔、0 元，重复明细仍影响金额 |
| [加入订单金额结构检查](order-demo/results/structural-review.json) | 8/10 | 单日问题达到重试上限，去重题漏掉日期下界 |
| [由 Java 计算日期边界](order-demo/results/verified-run.json) | 10/10 | 6 月 5 日成交额为 5,927 元，7 月重复明细样本为 2 笔、200 元 |

后端打包时运行了 80 项与查询工作流相关的测试，前端 17 项单元测试通过。浏览器也实际提交过六月成交额和七月订单去重两个问题，截图中保留了 SQL 与结果表。

## 运行演示

以下命令在 Windows PowerShell 7 中执行。准备 JDK 17、Docker Compose、Node.js 22+、Corepack 和 Ollama。将 `JAVA_HOME` 指向 JDK 17，可以通过 `.\mvnw.cmd -v` 查看 Maven 实际使用的 Java 版本。后端与 Ollama 运行在宿主机，MySQL 使用独立的 Docker 卷。命令默认从仓库根目录运行。

**1. 准备模型与数据库。** 启动 Ollama 后下载对话和嵌入模型，然后初始化数据库。两个数据库账户的本机密码保存在 Git 忽略的 `order-demo/.env` 中。

```powershell
ollama pull qwen3:4b-instruct
ollama pull qwen3-embedding:0.6b
.\order-demo\New-DemoEnv.ps1
docker compose -f order-demo/compose.yaml up -d --wait
```

本次实测使用 Qwen 官方的 `Qwen3-Embedding-0.6B-Q8_0.gguf` 权重。已有 GGUF 文件时，可在同一目录创建仅含 `FROM ./Qwen3-Embedding-0.6B-Q8_0.gguf` 的 `Modelfile`，运行 `ollama create qwen3-embedding:0.6b -f Modelfile` 完成本地导入。[Qwen 官方模型文件](https://huggingface.co/Qwen/Qwen3-Embedding-0.6B-GGUF)

**2. 启动 Java 后端。** 保持此窗口运行。管理库保存智能体和模型配置。用于分析的账户只有 `order_demo` 库的查询权限。

```powershell
. .\order-demo\Use-DemoEnv.ps1
.\mvnw.cmd -pl data-agent-management spring-boot:run
```

**3. 在第二个窗口注册模型和数据源，启动前端。** 初始化脚本为六张业务表和三项业务规则建立索引，并输出该智能体的聊天页地址。

```powershell
.\order-demo\Initialize-Agent.ps1
cd data-agent-frontend-nuxt
corepack pnpm@11.9.0 install --frozen-lockfile
corepack pnpm@11.9.0 build
$env:NITRO_HOST = '127.0.0.1'
$env:NITRO_PORT = '3000'
node .output/server/index.mjs
```

打开脚本给出的聊天页，选择预设问题或直接输入中文。「SQL 执行」步骤默认展示结果表。下次使用时，启动同一数据库卷和前后端服务即可。如果清空了本地向量索引，可以再次运行初始化脚本。

## 验证订单结果

在第三个 PowerShell 窗口，从仓库根目录运行：

```powershell
.\order-demo\Test-Orders.ps1
```

[Java 评测工具](order-demo/evaluation/src/main/java/io/github/zhangchuancheng/orders/OrderEvaluation.java) 对 [10 道中文问题](order-demo/evaluation/src/main/resources/order-cases.json) 逐题新开会话，调用与聊天页相同的 `GET /api/stream/search` 接口。人工编写的参考 SQL 通过独立的 JDBC 连接执行。模型只收到问题。工具读取工作流实际执行的 SQL 与结果表，按列顺序比对数值和文本。普通结果保留重复行，排名题额外检查行顺序。任一题出现错误时，命令返回失败状态。

报告保存在 `order-demo/evaluation/target/order-evaluation.json`，包含模型名称、每题的生成 SQL、实际结果、参考结果及耗时。只复测单题可运行 `.\order-demo\Test-Orders.ps1 -CaseId distinct-orders`。

**为什么要测重复计数？** 七月样本中，两笔已完成订单各为 100 元，其中一笔含两行 T恤衫。问「购买过 T恤衫的已完成订单有多少笔，这些订单的整单金额是多少？」时，答案为 **2 笔、200 元**。直接连接明细累加会得到 300 元，按金额去重又会得到 100 元。参考 SQL 按订单筛选，再合计整单金额。[边界数据](order-demo/mysql/boundary-orders.sql)

执行前，后端用 Druid 解析 SQL。在演示库中，如果一个未分组的查询直接关联订单明细并汇总整单金额，[订单金额检查](data-agent-management/src/main/java/com/alibaba/cloud/ai/dataagent/util/OrderAmountValidation.java) 会指出重复累计的风险，触发模型重写。本机浏览器演示中，第二次生成的 SQL 先取唯一订单号，再回到订单表汇总，得到 2 笔、200 元。[查看重试过程与查询结果](order-demo/results/order-dedup.png)

对于「2025 年 6 月 5 日当天」这样的提问，Java 按日历算出 6 月 5 日零点到 6 月 6 日零点的区间，后者作为排他上限，用同一组时间约束生成和复核 SQL。这样能覆盖当天最后一秒和小数秒。跨期比较等复杂问法继续由工作流解析。[日期处理源码](data-agent-management/src/main/java/com/alibaba/cloud/ai/dataagent/util/OrderCalendarWindow.java)

如需停止演示，在前后端窗口按 Ctrl+C，再运行 `docker compose -f order-demo/compose.yaml stop`。数据卷会保留。
