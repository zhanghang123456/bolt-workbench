import type { Message } from 'ai';
import type { DesignScheme } from '~/types/design-scheme';

interface ChatRequestSupabasePayload {
  isConnected: boolean;
  hasSelectedProject: boolean;
  credentials: {
    supabaseUrl?: string;
    anonKey?: string;
  };
}

interface BuildChatRequestBodyOptions {
  messages: Message[];
  model: string;
  providerName: string;
  designScheme: DesignScheme;
  supabase: ChatRequestSupabasePayload;
  maxLLMSteps: number;
}

/**
 * `/api/chat` 新请求体只保留共享契约允许的字段，避免 retired 字段继续回流主链路。
 */
export function buildChatRequestPayload(options: BuildChatRequestBodyOptions) {
  const { messages, model, providerName, designScheme, supabase, maxLLMSteps } = options;
  return {
    messages,
    model,
    provider: { name: providerName },
    designScheme,
    supabase,
    maxLLMSteps,
  };
}

/**
 * 用户消息正文不再注入 `[Model]`/`[Provider]` marker，只保留真实输入和可选 artifact 前缀。
 */
export function buildUserMessageContent(message: string, prefix = '') {
  return `${prefix}${message}`;
}
