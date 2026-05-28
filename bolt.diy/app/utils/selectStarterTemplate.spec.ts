import { afterEach, describe, expect, it, vi } from 'vitest';
import { getTemplates } from './selectStarterTemplate';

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
});
