# Stage 1.2 Handoff

## Direct Dependencies For Stage 1.3
- `com.bolt.workbench.backend.modules.model.domain.ModelSelection`
- `com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext`
- `com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry`
- `com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jModelFactory`
- `com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jStreamingModelFactory`

## Module Scope
- Provider registration is centralized in `modules/model/infrastructure/provider`.
- Credential resolution is centralized in `modules/model/infrastructure/credential`.
- `/api/models` and `/api/models/{provider}` are exposed through `modules/model/api`.
- Dynamic model caching is handled by `modules/model/infrastructure/cache`.

## Provider Set
- `Anthropic`
- `Google`
- `Ollama`
- `OpenAI`
- `OpenRouter`
- `OpenAILike`
- `LMStudio`

## Contract Notes
- Provider names remain bolt.diy-compatible and case-sensitive at the API contract level.
- `GET /api/models` remains static aggregation only.
- `GET /api/models/{provider}` performs dynamic fetch with cache and static fallback.
- Dynamic model failures degrade to static models and do not bubble to controller 500s.
