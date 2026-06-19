# Model Runtime Capability Contract


## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/modules/model/**`
- `modules/llm`、`modules/context`、`modules/chat` 接入 provider / model / credential / runtime profile 的任务
- `/api/models`、`/api/models/{provider}` 的兼容扩展
- LangChain4j model factory / router 的模型创建入口

不适用于：

- 完整 credential 加密/轮换/secret manager
- 跨 provider 自动 fallback 执行策略
- 前端展示策略或管理后台页面

## Authoritative Rules

### Capability catalog

- `DefaultModelCapabilityApplicationService` 是模型能力查询唯一业务入口。
- 能力解析优先级固定为：

```text
DB Override
> Dynamic Discovery
> Static Builtin
> Provider Heuristic
> Unknown Default
```

- `DB Override` 一旦把 `lifecycleStatus` 设为 `DISABLED`，最终结果必须保持 `DISABLED`。
- 未知能力必须显式使用 `CapabilitySupport.UNKNOWN`；不得用 `null` 或 `UNSUPPORTED` 代替未知语义。
- `toolCalling` 只作为 native tool calling 诊断字段；`UNKNOWN` 不阻断 build native ProjectAction 主路径。
- `strictToolCalling=SUPPORTED` 才表示可下发 strict schema；`UNKNOWN` / `UNSUPPORTED` 下发普通 schema，并继续依赖 validator。
- `toolCallStreaming` 仅用于评估后续 streaming tool-call delta 能力，不作为第一阶段 native tool 启用条件。
- `jsonSchemaResponse` 不参与项目文件写入路径选择，不得把 assistant content JSON schema 当作项目文件主协议。
- provider adapter 可以提供启发式或静态能力事实，但不得让业务模块在 adapter 外散落 capability 分支判断。

### Model catalog API compatibility

- `ProviderCatalogApplicationService` 是后端 provider 注册事实源的唯一业务入口；`/api/models` provider 输出应从 registry/catalog 事实派生，不得在 API mapper 或 controller 中另写 provider 能力分支。
- `/api/models` 与 `/api/models/{provider}` 继续保持 legacy 顶层结构：
  - `modelList`
  - `providers`
  - `defaultProvider`
- `modelList` 继续是扁平数组，旧字段 `name`、`label`、`provider`、`maxTokenAllowed`、`maxCompletionTokens` 不得删除或改名。
- 能力相关输出只能以 additive 字段追加到模型项：
  - `capability`
  - `validation`
- native ProjectAction 迁移后，`capability` 内新增字段只能 additive 输出：
  - `strictToolCalling`
  - `toolCallStreaming`
  - `jsonSchemaResponse`
- 当模型只存在于 capability catalog / override 中时，目录层可以合成最小兼容 `ModelInfo`，但仍必须输出 legacy 字段。
- 目录接口不得因为动态模型发现缺少 credential 而整体失败；应退化为静态模型与 capability catalog 已知模型。
- `/api/models/{provider}` 遇到旧前端可能传入但后端未实现的 provider 时，返回兼容空目录，不返回 400。
- 只有 provider 运行时事实明确声明 `publicModelDiscovery=true` 时，目录场景才允许无 credential 发起动态模型发现。
- 动态模型发现状态只能输出安全摘要字段，例如 attempted/succeeded/usedCredential/mode/failureCode；不得输出明文 credential、secret hint 或 provider 原始响应。
- 动态模型发现成功结果应刷新进 Model Catalog；失败发现不得删除或清空已有 catalog 事实。

### Runtime resolution entrypoints

- `ProviderProfileQueryService` 是 Provider Profile 候选查询唯一业务入口。
- `ProviderCredentialResolutionService` 是 credential 编排唯一业务入口。
- `ProviderRuntimeResolutionService` 是 provider / profile / credential / capability 统一解析唯一业务入口。
- `modules/llm`、`modules/context`、`modules/chat` 不得直接解析 provider、baseUrl、apiKey，也不得直接调用具体 `*CredentialResolver`。
- `ProviderRuntimeProfile` 是后续模型创建阶段唯一允许消费的运行时配置对象。

### Profile and credential resolution defaults

- 当前主链路 credential 解析顺序固定为“先后端 YAML 绑定配置，后 provider 默认值”，即：

```text
server-config
> provider-default
```

- 后端静态配置统一绑定在：

```text
bolt.provider.credential.providers.<Provider>.*
```

- `application*.yml` 中的值允许继续使用环境变量占位；运行时 credential 输入只来自统一解析流程中的 `server-config` 与 `provider-default`。
- capability validation 默认值固定为：

```text
validation-mode=warn
```

- `warn` 只能产生 warning，不得中断 legacy 可用链路。
- `strict` 才允许因 capability 不满足而失败，并走统一错误结构。

### Runtime profile consumption

- `ProviderModelFactoryRouter`、`LangChain4jModelFactory`、`LangChain4jStreamingModelFactory` 统一消费 `ProviderRuntimeProfile`。
- `PreparedExecution` 必须携带 `ProviderRuntimeProfile`；executor 不得再次做 provider / credential 解析。
- `LlmCallApplicationService.prepareExecution(...)` 是短链路 runtime preflight 共用入口。
- `/api/chat` 主链路必须在首个 stream event 前完成 runtime preflight；started 后不得重新解析 provider 并自动 fallback。

### Safe runtime metadata

- `ProviderResolutionTrace`、异常 details、日志、stream annotation 中不得出现明文 credential。
- 允许出现在安全 metadata 中的 runtime 字段仅限：
  - `provider`
  - `model`
  - `profileId`
  - `credentialSource`
  - `legacyUsed`
- `secretHint` 只能留在安全引用或 trace 域对象中；不得透传到 `/api/chat` stream annotation。

### Local no-auth providers

- 只有 provider 运行时事实明确声明 `credentialOptional=true` 时，才允许无 credential 成功解析。
- 当前已确认允许 local no-auth 的 provider：
  - `LMStudio`
  - `Ollama`

## Required Regression Checks

- `/api/models` 旧字段仍存在，且 `modelList` 仍是扁平数组。
- `/api/models` provider 元信息来自 provider catalog，新增 provider 能力字段不破坏旧字段。
- 动态模型发现缺 credential 或远端失败时，models API 仍返回兼容目录。
- 动态模型发现状态不包含明文 credential、secret hint 或 provider 原始响应。
- Unknown capability 不会被当作 `UNSUPPORTED` 或 `null`。
- `ProviderRuntimeResolutionService` 可返回完整 `ProviderRuntimeProfile`，且 trace 不含明文。
- `modules/llm`、`modules/context`、`modules/chat` 不直接调用具体 credential resolver。
- LangChain4j factory/router 从 `ProviderRuntimeProfile` 读取 provider/model/baseUrl/credential。
- `/api/chat` 的 `chatRun` metadata 不包含明文 credential 或 `secretHint`。

## Forbidden Patterns

- 在业务模块直接 new 或直接注入具体 credential resolver。
- 在 Chat / LLM / Context 模块里自己拼 provider fallback 逻辑。
- 用 `null` 表示未知能力。
- 在 stream event、error details、trace metadata 中写入明文 key。
- 为了接入 runtime profile 修改 `/api/models`、`/api/llmcall`、`/api/enhancer`、`/api/chat` 的 legacy 外部契约。
