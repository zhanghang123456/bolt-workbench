# Chat continuation 删除决策

## 决策

- 删除 `/api/chat` 后端自动 continuation 机制。
- 保留 `finishReason` 作为 provider 返回的完成事实，继续参与 stream 终态输出与 ChatRun 持久化。

## 原因

- 当前 continuation 是服务端默认硬编码策略，不是前端显式能力。
- `finishReason=length` 的语义是“本次生成因长度限制结束”，不是“后端必须继续再生成一段”。
- 继续自动续写会抵消输出上限控制，而且命中段数上限时还会把请求改写成失败态，终态语义偏重。

## 结果

- 普通 chat 与 ReAct/tool-calling 分支都不再因为 `finishReason=length` 自动发起下一轮 LLM 调用。
- 后续如果需要“用户可感知的继续生成”能力，应作为显式产品能力单独设计，而不是复用隐式后端续写。
