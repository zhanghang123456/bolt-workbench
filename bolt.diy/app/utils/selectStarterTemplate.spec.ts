import { afterEach, describe, expect, it, vi } from 'vitest';
import { getTemplates, selectStarterTemplate } from './selectStarterTemplate';
import type { ProviderInfo } from '~/types/model';

const provider = {
  name: 'OpenAI',
  staticModels: [],
} as ProviderInfo;

describe('getTemplates', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('返回结构化模板导入对象，不再生成可见 assistant XML', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => [
          { name: 'config', path: '.git/config', content: 'ignored' },
          { name: 'prompt', path: '.bolt/prompt', content: 'Use React with Vite' },
          { name: 'ignore', path: '.bolt/ignore', content: 'README.md' },
          { name: 'package.json', path: 'package.json', content: '{"name":"demo"}' },
          { name: 'README.md', path: 'README.md', content: '# demo' },
          { name: 'main.tsx', path: 'src/main.tsx', content: 'console.log("hello");' },
        ],
      }),
    );

    const result = await getTemplates('Vite React', 'Demo App');

    expect(result).not.toBeNull();
    expect(result).not.toHaveProperty('assistantMessage');
    expect(result?.artifact.type).toBe('bundled');
    expect(result?.artifact.title).toBe('Demo App');
    expect(result?.files.map((file) => file.path)).toEqual(['package.json', 'README.md', 'src/main.tsx']);
    expect(result?.hiddenContext).toContain('TEMPLATE INSTRUCTIONS:');
    expect(result?.hiddenContext).toContain('- README.md');
    expect(result?.hiddenContext).toContain('Now that the Template is imported please continue with my original request');
  });

  it('selectStarterTemplate 改调新专用路由，且请求体不再携带 system/apiKeys', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ template: 'Vite React', title: 'Todo App' }),
    });
    vi.stubGlobal('fetch', fetchMock);

    const result = await selectStarterTemplate({
      message: 'Build a todo app',
      model: 'gpt-4.1',
      provider,
    });

    expect(result).toEqual({ template: 'Vite React', title: 'Todo App' });
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/starter-templates/select',
      expect.objectContaining({
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          message: 'Build a todo app',
          model: 'gpt-4.1',
          provider: { name: 'OpenAI' },
        }),
      }),
    );
  });
});
