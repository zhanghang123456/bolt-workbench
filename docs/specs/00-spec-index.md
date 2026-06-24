# Spec Index

## Purpose

集中维护本仓库中值得后续 agent 快速了解的当前项目信息。

这些 spec 主要记录当前代码库的模块职责、调用链路、legacy 兼容行为、第三方库接入方式、容易误读的实现背景，以及做错代价较高的现有行为。它们的默认作用是帮助接手项目，而不是冻结未来设计。

除非某条内容明确标注为用户要求、legacy 兼容、安全边界或数据一致性约束，否则 spec 不应被理解为长期不可改变的契约。未来实现发生合理演进时，应同步更新对应 spec。

## Reading Rule

1. 先读本索引。
2. 按任务类型只读必要 spec，不要默认全读。
3. 若 spec 已能说明当前项目情况，不要回头大范围重复扫源码。
4. 涉及实际修改、实现细节、冲突或过时风险时，再按需核对局部源码。
5. 若实现与 spec 不一致，先确认是 spec 过期、代码已演进，还是当前任务正在改变原有行为。

## Current Base Specs

当前先恢复“基础价值最高、且仍有明确代码锚点”的 spec。

| Spec | Purpose | Read When | Minimum Regression Checks |
|---|---|---|---|
| [01-llm-module-boundary.md](./01-llm-module-boundary.md) | `modules/llm` 的分层、边界、依赖方向和禁止事项 | 改 `modules/llm`、`modules/model` 交界处；新增 LLM 相关能力 | 无反向依赖；无 provider adapter 复制；不直接解析 cookie |
| [06-langchain4j-project-usage.md](./06-langchain4j-project-usage.md) | 当前项目确认采用的 LangChain4j 接法 | 改 LangChain4j message mapper / response mapper / executor | `ChatRequest` / `ChatResponse` / `StreamingChatResponseHandler` 用法不跑偏 |
| [08-persistence-repository-boundary.md](./08-persistence-repository-boundary.md) | MyBatis-Flex 持久化边界、业务 JSON 转换边界、共享持久化支撑与 reactive offload 规则 | 改 `infrastructure/persistence`、新增 DB-backed repository、把持久化接入 chat/context/llm/model | application 不直依赖 mapper；domain 无持久化注解；repository 不拼业务 JSON；阻塞 repo 调用不落在事件循环 |
| [12-web-error-contract.md](./12-web-error-contract.md) | Web 层通用错误 envelope、transport/binding 错误状态码与 trace 关联基线 | 改 `infrastructure/web`、`GlobalExceptionHandler`、Controller transport/binding/validation 错误处理 | transport 错误不落 500；unsupported media type 返回 415；保留 traceId；不覆盖 LLM legacy error |
| [13-exception-handling-contract.md](./13-exception-handling-contract.md) | 后端可预期业务/输入错误、`BizException`、`BizGuards` 与 nullable details 的表达规则 | 改应用层/controller preflight 请求校验、业务错误、异常 details 构造 | 可预期错误走明确错误码；nullable details 不用 `Map.of`；未知 bug 不被映射成 400 |
| [14-model-runtime-capability-contract.md](./14-model-runtime-capability-contract.md) | 模型能力目录、Provider Profile、credential 编排、runtime profile 消费与 `/api/models` additive 扩展规则 | 改 `modules/model`；改 LLM/Context/Chat 的 provider/model/credential/runtime 接入；改 LangChain4j factory router；改 `/api/models` 能力输出 | runtime resolver 是唯一入口；`UNKNOWN` 语义保留；legacy models API 不破坏；stream metadata 无明文 credential |

## Deferred Specs

以下主题仍然有价值，但更容易混入阶段性实现细节，后续应按“记录当前事实，不写成绝对要求”的原则重写后再恢复：

- legacy `/api/llmcall` / `/api/enhancer` 兼容
- raw streaming 写法
- llm error handling
- llm execution pipeline
- context preparation
- runtime cache / run state
- chat API persistence
- prompt versioning

## What Belongs In Specs

- 当前项目独有、后续接手时不容易快速猜到的信息
- 当前模块职责、调用链路、数据流和关键边界
- 已存在的 legacy 兼容行为和外部接口形态
- 容易被默认经验误判的第三方库接入方式
- 用户明确要求长期保留的约束
- 安全、数据一致性、序列化、错误格式等做错代价高的当前行为

## What Usually Does Not Belong In Specs

- 通用工程常识，例如 Java / Spring / Lombok 常识
- 单纯复述代码
- 只在少数任务中出现且不会复用的信息
- 没有确认的不确定猜测
- 临时排查过程、一次性错误日志、短期命令或环境细节

## Open Questions Handling

未确认、可能演进或只是当前阶段暂未处理的内容，放入对应 spec 的 `Open Questions` 或 `Known Limits`。不要把它们写成 `Authoritative Rules` 或长期契约。
