# Persistence Repository Boundary

## Purpose

固定之后的 PostgreSQL / MyBatis-Flex 持久化接入边界、ID 生成与 JSONB 绑定规则，避免后续阶段在 `chat/context/llm/model` 中各自长出一套 mapper 直连、业务 JSON 拼装、阻塞调用或 PO 泄漏模式。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/infrastructure/persistence/**`
- `src/main/java/com/bolt/workbench/backend/modules/*/domain/repository/**`
- `src/main/java/com/bolt/workbench/backend/modules/*/infrastructure/persistence/**`
- 在 WebFlux / streaming 编排中接入数据库访问的任务

不适用于：

- 纯内存实现
- 前端 DTO 设计
- 数据库字段级 schema 细节本身

## Authoritative Rules

- 持久化调用链固定为：

```text
ApplicationService
  -> Repository interface
  -> MyBatis repository implementation
  -> Mapper
  -> PO
```

- `ApplicationService`、`Controller`、`PromptTemplateApplicationService`、`ModelCatalogApplicationService` 等业务入口不得直接注入 Mapper。
- domain 对象、API DTO、stream event DTO 不是持久化对象；不得为适配 MyBatis-Flex 在 domain 上补数据库注解。
- 新的持久化实现优先复用统一基础设施：
  - `IdGenerator`
  - `DbTimeProvider`
  - `JsonColumnMapper`
  - `PostgresJsonbStringTypeHandler`（PO 字段仍是预序列化 `String` 时）
  - `JacksonJsonTypeHandler`（PO 字段重构为 `Map` / `JsonNode` / Java 对象时）
  - `ReactivePersistenceExecutor`
  - `PersistenceInfrastructureException`
- Repository 对外只暴露业务语义方法，不暴露 `QueryWrapper`、Mapper、PO 或 SQL 细节。
- Repository 返回 domain record / value object / `Optional` / `void`，不得把 PO 继续向上层透出。
- Repository 不负责拼业务 JSON；Domain/Record 与 PO/JSON column 的结构映射必须放在 Converter、专门 Mapper 或共享 JSON column mapper 中。
- Query application service 返回 view/read model；不得把 PO、Mapper 查询结果或数据库 JSON 原样暴露给 controller/consumer。
- 在 reactive / stream 场景中，token 流开始后的阻塞 repository 调用必须通过 `ReactivePersistenceExecutor` 或等价 offload 边界执行。
- 首 token 前允许的同步持久化仅限必要初始化，例如：
  - create run
  - mark running
  - 必要 request metadata 持久化
- `PromptTemplateRepository` 是 prompt 读取唯一业务接口；默认运行路径使用项目内置 prompt，显式启用 DB-backed prompt 时由组合仓储负责 DB 覆盖与内置 fallback，业务层不得直接感知 MyBatis 实现。

### MyBatis-Flex ID and JSONB binding

- 当前 `agent_*` 持久化表使用应用层 `IdGenerator` 生成 `Long` 主键；对应 PO 使用 `@Id(keyType = KeyType.None)`。
- 当前 PO 若把 JSONB 列建模为预序列化 `String`，使用 `PostgresJsonbStringTypeHandler` 以 PostgreSQL `jsonb` 类型绑定。
- `JacksonJsonTypeHandler` 仅作为对象型 JSON 字段的映射器使用，例如 `Map` / `JsonNode` / Java 对象字段。

## Required Patterns

- 统一的阻塞 offload：

```java
reactivePersistenceExecutor.execute(() -> repository.save(...))
```

- 统一的 prompt fallback / override：

```text
PromptTemplateApplicationService
  -> PromptTemplateRepository
  -> InMemory repository by default
  -> CompositePromptTemplateRepository only when DB primary is configured
```

## Forbidden Patterns

- `ApplicationService -> Mapper`
- `Controller -> Repository -> PO -> DTO`
- 在 token event loop 中直接执行 JDBC / MyBatis 调用
- 为了省事在 domain 类上增加 `@Table`、`@Column` 等注解
- 让业务层直接注入 `MyBatisPromptTemplateRepository`
- 在 Repository 中手写 context snapshot / trace / usage 等业务 JSON 结构
- 从查询服务向上层返回 PO 或未脱敏 metadata/trace JSON

## Regression Checks

- application 层无 Mapper 直接依赖
- domain 目录无持久化注解
- Repository 不向上层返回 PO
- Repository 不拼业务 JSON
- query service 返回 view/read model 而不是 PO
- prompt fallback 仍覆盖“项目内置默认 / DB 命中 / DB 缺失 / DB 异常”路径
- token 流开始后的数据库访问存在 offload 或后置执行证据
- 应用层生成 ID 的 PO 使用 `KeyType.None`
- 预序列化 `String` JSONB 字段使用 `PostgresJsonbStringTypeHandler`
