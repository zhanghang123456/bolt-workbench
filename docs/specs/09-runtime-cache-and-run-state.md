# Runtime Cache And Run State

## Purpose

固定后 Redis 运行态能力的最小稳定规则，覆盖 dynamic model cache、ChatRun lock、cancellation 与 Redis 故障降级，避免后续阶段重复发明 key、把密钥写进缓存或让 Redis 故障拖垮主链路。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/infrastructure/cache/**`
- `src/main/java/com/bolt/workbench/backend/modules/model/infrastructure/cache/**`
- `src/main/java/com/bolt/workbench/backend/modules/chat/application/state/**`
- `src/main/java/com/bolt/workbench/backend/modules/chat/infrastructure/state/**`

不适用于：

- 数据库长期事实存储
- provider 管理后台
- chat 历史完整持久化

## Authoritative Rules

- 所有 Redis runtime key 统一通过 `CacheKeyPolicy` 或等价统一 builder 构造；前缀固定为 `bolt:`。
- `DynamicModelCache` 是动态模型缓存唯一业务接口，允许的运行模式只有：
  - `memory`
  - `redis`
  - `composite`
- `redis` 模式失败时必须可降级；允许通过 `FailSafeDynamicModelCache`、内存 fallback 或直连 provider fetch 兜底，但不得改变 `/api/models` 与 `/api/models/{provider}` 的响应结构。
- dynamic model cache key 形态固定为：

```text
bolt:model:list:{provider}:{credentialHash}:{baseUrlHash}
```

- dynamic model cache 的 Redis value 只允许保存 model list JSON；credential 与 baseUrl 只允许以单向 hash 参与 key 区分，不得在 key 或 value 中出现明文。
- `ChatRunStateGateway` 是 run lock / cancellation 唯一业务入口；业务层不得直接在 chat application 中拼 Redis key。
- ChatRun lock key 固定为：

```text
bolt:chat:run:{runId}:lock
```

- ChatRun cancellation key 固定为：

```text
bolt:chat:run:{runId}:cancelled
```

- lock 与 cancellation 都必须带 TTL；禁止无限 TTL。
- lock 在 success / failed / cancelled / error 路径上都必须尽力释放。
- cancellation 轮询不得把阻塞 Redis 调用塞进 token event loop；如在 stream 中查询，应采用非阻塞客户端或显式 offload。
- cancellation 轮询在 stream 中应避免可堆积的并发 interval；当前 Chat 主链路使用顺序 poll + empty-repeat 形成单次取消信号。
- Redis 不是长期事实存储；不得保存完整请求体、完整消息内容、完整文件内容、明文 API key 或其他明文 credential。

## Required Patterns

- 动态模型缓存装配：

```text
DynamicModelCache
  -> InMemoryDynamicModelCache
  -> RedisDynamicModelCache
  -> Composite / FailSafe wrapper
```

- run 状态装配：

```text
ChatRunStateGateway
  -> InMemoryChatRunStateGateway
  -> RedisChatRunStateGateway
  -> FailSafeChatRunStateGateway
```

## Forbidden Patterns

- 在 `/api/models` controller 内自己拼 cache key
- 在 Redis key / value 中写明文 credential
- 把 run lock 当作长期状态
- cancellation key 使用非契约后缀（例如 `:cancel`）
- Redis 故障直接导致普通 chat/model 查询整体不可用

## Regression Checks

- `DynamicModelCache` 至少验证 memory 与 Redis/failsafe 路径
- `ChatRunStateGateway` 验证重复加锁失败、释放后可重入、cancel 可读
- cache key 与 cancel key 形态测试存在
- `/api/models` 响应结构未因缓存实现切换而变化
- 敏感信息不会出现在 Redis key 或缓存 value 中
