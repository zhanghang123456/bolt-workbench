// @vitest-environment jsdom
import { act, renderHook } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ProviderInfo } from '~/types/model';
import { usePromptEnhancer } from './usePromptEnhancer';

const provider = {
  name: 'OpenAI',
  staticModels: [],
} as ProviderInfo;

describe('usePromptEnhancer', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('改调新增强路由，并持续写回 raw text chunk', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      body: {
        getReader: () => {
          const chunks = [new TextEncoder().encode('Better '), new TextEncoder().encode('prompt')];
          let index = 0;

          return {
            read: async () =>
              index < chunks.length
                ? { done: false, value: chunks[index++] }
                : { done: true, value: undefined },
          };
        },
      },
    });
    vi.stubGlobal('fetch', fetchMock);

    const { result } = renderHook(() => usePromptEnhancer());
    let inputValue = '';

    await act(async () => {
      await result.current.enhancePrompt(
        'Draft prompt',
        (value) => {
          inputValue = value;
        },
        'gpt-4.1',
        provider,
      );
    });

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/prompt/enhance',
      expect.objectContaining({
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          prompt: 'Draft prompt',
          model: 'gpt-4.1',
          provider: { name: 'OpenAI' },
        }),
      }),
    );
    expect(inputValue).toBe('Better prompt');
    expect(result.current.enhancingPrompt).toBe(false);
    expect(result.current.promptEnhanced).toBe(true);
  });
});
