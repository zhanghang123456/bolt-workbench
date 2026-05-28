import { beforeEach, describe, expect, it, vi } from 'vitest';

const workbenchMocks = vi.hoisted(() => ({
  showWorkbenchSet: vi.fn(),
  addArtifact: vi.fn(),
  addAction: vi.fn(),
  runAction: vi.fn(),
}));

vi.mock('~/lib/stores/workbench', () => ({
  workbenchStore: {
    showWorkbench: {
      set: workbenchMocks.showWorkbenchSet,
    },
    addArtifact: workbenchMocks.addArtifact,
    addAction: workbenchMocks.addAction,
    runAction: workbenchMocks.runAction,
  },
}));

import {
  buildArtifactPlaceholderMessage,
  buildStarterTemplateFileMap,
  buildStarterTemplatePlaceholder,
  importStarterTemplate,
} from './starter-template-importer';

describe('starter-template-importer', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('buildStarterTemplateFileMap 生成文件与父级目录快照', () => {
    const fileMap = buildStarterTemplateFileMap([
      {
        path: 'src/components/App.tsx',
        content: 'export const App = () => null;',
      },
    ]);

    expect(fileMap.src).toEqual({ type: 'folder' });
    expect(fileMap['src/components']).toEqual({ type: 'folder' });
    expect(fileMap['src/components/App.tsx']).toEqual({
      type: 'file',
      content: 'export const App = () => null;',
      isBinary: false,
    });
  });

  it('importStarterTemplate 复用 bundled artifact 并返回不可见源码的占位消息', () => {
    const templateImport = {
      artifact: {
        id: 'artifact-1',
        title: 'Create initial files',
        type: 'bundled' as const,
      },
      files: [
        { path: 'package.json', content: '{"name":"demo"}' },
        { path: 'src/main.tsx', content: 'console.log("hello");' },
      ],
      hiddenContext: 'template import is done',
    };

    const result = importStarterTemplate({
      messageId: 'message-1',
      templateImport,
    });

    expect(workbenchMocks.showWorkbenchSet).toHaveBeenCalledWith(true);
    expect(workbenchMocks.addArtifact).toHaveBeenCalledWith({
      messageId: 'message-1',
      id: 'artifact-1',
      artifactId: 'artifact-1',
      title: 'Create initial files',
      type: 'bundled',
    });
    expect(workbenchMocks.addAction).toHaveBeenCalledTimes(2);
    expect(workbenchMocks.runAction).toHaveBeenCalledTimes(2);
    expect(result.assistantMessage).toBe(buildStarterTemplatePlaceholder('message-1', 'artifact-1'));
    expect(result.assistantMessage).not.toContain('console.log("hello");');
    expect(result.hiddenContext).toBe('template import is done');
    expect(result.files['package.json']).toEqual({
      type: 'file',
      content: '{"name":"demo"}',
      isBinary: false,
    });
    expect(result.files['src/main.tsx']).toEqual({
      type: 'file',
      content: 'console.log("hello");',
      isBinary: false,
    });
  });

  it('buildArtifactPlaceholderMessage 为 native project.action 生成聊天区 assistant 占位', () => {
    const message = buildArtifactPlaceholderMessage({
      id: 'project-action-artifact-run-1-artifact-1',
      messageId: 'run-1',
      artifactId: 'artifact-1',
    });

    expect(message).toEqual({
      id: 'project-action-artifact-run-1-artifact-1',
      role: 'assistant',
      content: buildStarterTemplatePlaceholder('run-1', 'artifact-1'),
    });
    expect(message.content).toContain('__boltArtifact__');
  });
});
