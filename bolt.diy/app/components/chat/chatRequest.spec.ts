import { describe, expect, it } from 'vitest';
import { buildChatRequestPayload, buildUserMessageContent } from './chatRequest';

describe('chatRequest', () => {
  it('buildChatRequestPayload 只保留共享契约允许的字段', () => {
    const payload = buildChatRequestPayload({
      messages: [{ id: '1', role: 'user', content: 'hello' }],
      model: 'gpt-4.1',
      providerName: 'OpenAI',
      designScheme: { theme: 'clean' } as never,
      supabase: {
        isConnected: true,
        hasSelectedProject: false,
        credentials: {
          supabaseUrl: 'https://demo.supabase.co',
        },
      },
    });

    expect(payload).toEqual({
      messages: [{ id: '1', role: 'user', content: 'hello' }],
      model: 'gpt-4.1',
      provider: { name: 'OpenAI' },
      designScheme: { theme: 'clean' },
      supabase: {
        isConnected: true,
        hasSelectedProject: false,
        credentials: {
          supabaseUrl: 'https://demo.supabase.co',
        },
      },
    });
    expect(payload).not.toHaveProperty('apiKeys');
    expect(payload).not.toHaveProperty('files');
    expect(payload).not.toHaveProperty('promptId');
    expect(payload).not.toHaveProperty('contextOptimization');
    expect(payload).not.toHaveProperty('maxLLMSteps');
  });

  it('buildUserMessageContent 不再注入 model/provider marker', () => {
    expect(buildUserMessageContent('Build a todo app')).toBe('Build a todo app');
    expect(buildUserMessageContent('Build a todo app', '<artifact/>')).toBe('<artifact/>Build a todo app');
    expect(buildUserMessageContent('Build a todo app')).not.toContain('[Model:');
    expect(buildUserMessageContent('Build a todo app')).not.toContain('[Provider:');
  });
});
