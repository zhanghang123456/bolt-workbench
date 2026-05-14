# Exception Handling Contract

## Purpose

固定后端可预期业务/输入错误的表达方式，避免重复 try-catch、过宽 400 映射和 nullable `Map.of` NPE。

## Scope

适用于：

- `common/exception/**`
- 应用层、mapper、controller preflight 中的请求/输入校验
- `BizException` details 构造

LLM legacy 错误形态仍以 `05-llm-error-handling.md` 为准；通用 Web envelope 仍以 `12-web-error-contract.md` 为准。

## Authoritative Rules

- 可预期请求/输入错误使用 `InvalidRequestException` 或明确错误码的 `BizException`。
- 高频校验使用 `BizGuards.requireNonNull` / `requireText`；不要为每个 service 方法包一层 `try-catch` 转换 `IllegalArgumentException`。
- `details` 中 value 可能为 null 时使用 `BizGuards.details(...)`；不要用 `Map.of(...)` 承载 nullable 值。
- 不要全局把所有 `RuntimeException` / `IllegalArgumentException` 映射成 400。
- 未知 bug 保持 500；可预期业务错误才进入 4xx。
- 不自动改 repository 异常包装、cache 降级、prompt fallback、stream started 后错误处理和 tolerant parse catch。

## Regression Checks

- `mvn -DskipTests compile`
- 涉及 Guard 时补充或运行对应单元测试
- LLM legacy error/stream 契约不被通用异常处理覆盖
