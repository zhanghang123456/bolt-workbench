# Stage 1.2 Model Module Boundary

## 模块边界
- 1.2 新增 provider/model 业务代码统一进入 `com.bolt.workbench.backend.modules.model`。
- 模块内固定五层：`api`、`application`、`domain`、`infrastructure`、`contract`。
- `contract` 仅承接 provider/model 专属契约解析，不承接整体 Bolt 请求协议解析。

## 冻结目录
- `common/dto`
- `contract`
- `infrastructure/provider`

以上目录在 1.2 阶段冻结，不再新增 provider/model 业务类；仅允许后续任务按既定迁移计划搬迁到 `modules/model`。

## 保留目录
- `backend/contract/dto/stream`
- `backend/contract/serializer`
- `backend/contract/parser` 中与整体 Bolt 请求映射相关的非 provider 专属类

以上目录保留在原位置，本阶段不迁移、不改造协议边界。

## 迁移边界
- `ModelSelectionDto`、`ProviderConfigRefDto` 后续迁入 `modules/model` 或由 1.3 直接消费新对象。
- `ProviderCredentialContext`、`ProviderRuntimeConfig` 后续迁入 `modules/model/infrastructure/credential/`。
- 模块内 `contract/parser/*` 仅保留 provider/model 专属契约解析。
- 顶层 `infrastructure/provider/*` 后续仅作为迁移来源，不再承接新实现。

## 禁止事项
- 禁止在顶层 `common`、`contract`、`infrastructure` 新增 1.2 provider/model 业务类。
- 禁止修改前端协议、流式 DTO、序列化器、`/api/chat` 相关链路。
- 禁止在缓存键、日志或异常信息中暴露明文 api key、完整 Cookie 或完整 Authorization Header。
- 禁止引入数据库或与 1.2 无关的配置页、页面协议改造。
