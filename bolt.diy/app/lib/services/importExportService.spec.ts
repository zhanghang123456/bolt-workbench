// @vitest-environment jsdom
import Cookies from 'js-cookie';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ImportExportService } from './importExportService';

describe('ImportExportService', () => {
  beforeEach(() => {
    localStorage.clear();
    Object.keys(Cookies.get()).forEach((key) => Cookies.remove(key));
  });

  afterEach(() => {
    localStorage.clear();
    Object.keys(Cookies.get()).forEach((key) => Cookies.remove(key));
  });

  it('exportSettings 不再导出退役字段', async () => {
    localStorage.setItem('contextOptimizationEnabled', JSON.stringify(true));
    localStorage.setItem('promptId', JSON.stringify('optimized'));
    localStorage.setItem('autoSelectTemplate', JSON.stringify(true));
    Cookies.set('apiKeys', JSON.stringify({ OpenAI: 'secret' }));
    Cookies.set('selectedModel', 'gpt-4.1');

    const result = await ImportExportService.exportSettings();

    expect(result.features).not.toHaveProperty('contextOptimizationEnabled');
    expect(result.ui).not.toHaveProperty('promptId');
    expect(result.providers).not.toHaveProperty('apiKeys');
    expect(result._raw.localStorage).not.toHaveProperty('contextOptimizationEnabled');
    expect(result._raw.localStorage).not.toHaveProperty('promptId');
    expect(result._raw.cookies).not.toHaveProperty('apiKeys');
    expect(result.providers.selectedModel).toBe('gpt-4.1');
  });

  it('importSettings 会忽略退役字段回流', async () => {
    await ImportExportService.importSettings({
      _meta: { version: '2.0' },
      providers: {
        apiKeys: JSON.stringify({ OpenAI: 'secret' }),
        selectedModel: 'gpt-4.1',
      },
      features: {
        contextOptimizationEnabled: true,
        autoSelectTemplate: true,
      },
      ui: {
        promptId: 'optimized',
        cachedPrompt: 'remember this',
      },
    });

    expect(localStorage.getItem('contextOptimizationEnabled')).toBeNull();
    expect(localStorage.getItem('promptId')).toBeNull();
    expect(Cookies.get('apiKeys')).toBeUndefined();
    expect(JSON.parse(localStorage.getItem('autoSelectTemplate') ?? 'false')).toBe(true);
    expect(Cookies.get('selectedModel')).toBe('gpt-4.1');
    expect(Cookies.get('cachedPrompt')).toBe('remember this');
  });
});
