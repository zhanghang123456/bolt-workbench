# Spec Selection Table

| Task Type | Read Specs |
|---|---|
| 改 `modules/llm` 边界 | `00-spec-index.md`, `01-llm-module-boundary.md` |
| 改 `/api/llmcall` | `00-spec-index.md`, `02-legacy-llm-api-compat.md`, `05-llm-error-handling.md` |
| 改 `/api/enhancer` | `00-spec-index.md`, `02-legacy-llm-api-compat.md`, `03-webflux-raw-streaming.md`, `05-llm-error-handling.md` |
| 改 raw stream writer / streaming controller | `00-spec-index.md`, `03-webflux-raw-streaming.md`, `02-legacy-llm-api-compat.md` |
| 改 bridge / policy / executor | `00-spec-index.md`, `04-llm-execution-pipeline.md`, `01-llm-module-boundary.md` |
| 改 LangChain4j mapper / request / callback | `00-spec-index.md`, `06-langchain4j-project-usage.md` |
| 改 `modules/model` runtime / credential / capability / dynamic discovery / `/api/models` | `00-spec-index.md`, `14-model-runtime-capability-contract.md` |
| 改 `/api/chat` / chat stream 兼容 | `00-spec-index.md`, `10-chat-api-persistence-contract.md`, `07-context-preparation-contract.md`（仅涉及 context 时） |
| 改 Chat 持久化事实链路 / run lifecycle | `00-spec-index.md`, `10-chat-api-persistence-contract.md`, `08-persistence-repository-boundary.md`, `09-runtime-cache-and-run-state.md`（仅涉及 lock/cancel 时） |

## Default Rule

如果不确定读哪份：

1. 先读 `00-spec-index.md`
2. 只补读与当前任务直接相关的 1-2 份
3. 仍有缺口时再去源码查实现细节
