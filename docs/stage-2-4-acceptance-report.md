# Stage 2.4 Prompt 模板版本化封版验收报告

## 结论

2.4 Prompt 模板版本化任务包 T01-T12 已完成封版回归。T10 与 T11 已分别提交，T12 本报告固化最终验收结论。

- 默认配置下旧接口无需前端改动即可运行。
- Prompt 可入库、发布、灰度、回滚，回滚通过 binding 指向旧 version 实现，不物理删除历史版本。
- Chat 主链路默认保留 InMemory/fallback 能力，不强制 DB-only。
- Prompt snapshot 默认不保存渲染明文，并对敏感变量脱敏。
- 管理 API 位于 `/api/internal/admin/prompts`，默认 feature flag 关闭，不暴露在默认配置中。

## 回查范围

已按 T12 要求回查：

- `docs/第二阶段后端/2.4/任务拆解/02-兼容契约索引.md`
- `docs/specs/04-llm-execution-pipeline.md`
- `docs/specs/10-chat-api-persistence-contract.md`
- T01-T11 产物与相关测试覆盖
- 当前后端 Prompt、LLM、Context、Chat 相关测试覆盖

## 验收清单

| 验收项 | 结果 | 覆盖说明 |
|---|---:|---|
| migration / schema / repository 边界 | 通过 | `PromptVersioningPersistenceBoundaryTest`、`MyBatisPromptRepositoryTest`、`RepositoryBoundaryArchitectureTest` |
| repository 测试 | 通过 | `MyBatisPromptRepositoryTest`、`CompositePromptTemplateRepositoryTest`、`InMemoryPromptTemplateRepositoryTest` |
| resolution 测试 | 通过 | `DefaultPromptResolutionServiceTest` 覆盖 binding 匹配、优先级、灰度、cache/fallback |
| render 测试 / Golden Prompt | 通过 | `DefaultPromptRenderServiceTest`、`PromptTemplateRendererTest` |
| snapshot 脱敏与按 runId 查询 | 通过 | `DefaultPromptSnapshotApplicationServiceTest`、`DefaultPromptPublicationApplicationServiceTest` |
| 低风险链路兼容 | 通过 | `EnhancePromptApplicationServiceTest`、`LlmUtilityControllerTest`、`PromptTemplateApplicationServiceTest` |
| Chat 主链路兼容 | 通过 | `ChatMainPromptAdapterTest`、`DefaultChatApplicationServiceTest` |
| fallback：DB 异常 / Redis 异常 / Prompt 缺失 | 通过 | `CompositePromptTemplateRepositoryTest`、`DynamicModelCacheTest`、`DefaultPromptResolutionServiceTest` |
| 发布、灰度、回滚 | 通过 | `DefaultPromptPublicationApplicationServiceTest`、`DefaultPromptResolutionServiceTest` |
| 默认配置不改变旧行为 | 通过 | `PromptPropertiesTest`、`FeatureRoutePolicyTest`、`PromptAdminControllerTest` |
| SSE event shape 回归 | 通过 | `BoltContractStreamSerializerTest`、`ChatFakeStreamSerializerTest`、`ChatControllerTest` |
| boltArtifact / boltAction parser 兼容 | 通过 | `DefaultChatApplicationServiceTest`、`MyBatisChatMessageRepositoryTest`、`BoltArtifactContextRendererTest`、`MessageSanitizationPolicyTest` |
| 管理 API feature flag | 通过 | `PromptAdminControllerTest`、`FeatureRoutePolicyTest` |

## 执行命令与结果

### T11 针对性回归

```text
mvn -Dtest=DefaultPromptPublicationApplicationServiceTest,PromptAdminControllerTest,PromptPropertiesTest,FeatureRoutePolicyTest test
```

结果：15 tests，0 failures，0 errors，0 skipped。

### 全量后端测试

```text
mvn test
```

结果：285 tests，0 failures，0 errors，0 skipped。

### Diff 检查

```text
git diff --check
```

结果：通过，无 whitespace error。

## 封版约束核对

- 未修改旧 `/api/chat`、`/api/llmcall`、`/api/enhancer` 的路径与协议。
- 未新增旧客户端必填 header/cookie/body 字段。
- 未改变 AI SDK data stream/SSE 事件 envelope。
- 未将 Prompt resolution 改成默认 DB-only。
- 未删除 PromptTemplates / InMemory fallback。
- 未保存敏感变量明文。
- 未在 Controller / Application 中直接依赖 MyBatis Mapper。
- 未把 2.5 Provider 治理或 2.7 Tool 治理合并进 2.4。

## 相关提交

- T10：`0e32107 feat: wire chat main prompt snapshots`
- T11：`c28a155 feat: add prompt publication admin API`
