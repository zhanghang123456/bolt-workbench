import { beforeEach, describe, expect, it, vi } from 'vitest';

const workbenchMocks = vi.hoisted(() => ({
  addAction: vi.fn(),
  runAction: vi.fn(),
  addArtifact: vi.fn(),
  updateArtifact: vi.fn(),
  failActionsForRun: vi.fn(),
  showWorkbenchSet: vi.fn(),
}));

const registryMocks = vi.hoisted(() => ({
  markStructuredFileExecuted: vi.fn(),
  markStructuredShellExecuted: vi.fn(),
  markStructuredStartExecuted: vi.fn(),
}));

vi.mock('~/lib/stores/workbench', () => ({
  workbenchStore: {
    addAction: workbenchMocks.addAction,
    runAction: workbenchMocks.runAction,
    addArtifact: workbenchMocks.addArtifact,
    updateArtifact: workbenchMocks.updateArtifact,
    failActionsForRun: workbenchMocks.failActionsForRun,
    showWorkbench: {
      set: workbenchMocks.showWorkbenchSet,
    },
  },
}));

vi.mock('~/lib/runtime/project-action-execution-registry', () => ({
  markStructuredFileExecuted: registryMocks.markStructuredFileExecuted,
  markStructuredShellExecuted: registryMocks.markStructuredShellExecuted,
  markStructuredStartExecuted: registryMocks.markStructuredStartExecuted,
}));

import { applyProjectActionEffect, failProjectActionsForRun } from './project-action-effects';

describe('applyProjectActionEffect', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('fileOpen 只有 active 状态会进入 running，pending 只登记 action', () => {
    applyProjectActionEffect({
      kind: 'fileOpen',
      runId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'file-a',
      filePath: 'src/A.ts',
      status: 'pending',
    });
    applyProjectActionEffect({
      kind: 'fileOpen',
      runId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'file-b',
      filePath: 'src/B.ts',
      status: 'running',
    });

    expect(workbenchMocks.addAction).toHaveBeenCalledTimes(2);
    expect(workbenchMocks.runAction).toHaveBeenCalledTimes(1);
    expect(workbenchMocks.runAction).toHaveBeenCalledWith(
      {
        messageId: 'run-1',
        artifactId: 'artifact-1',
        actionId: 'file-b',
        action: { type: 'file', filePath: 'src/B.ts', content: '' },
      },
      true,
    );
  });

  it('shellAction 进入现有 shell UI 后直接执行命令', () => {
    applyProjectActionEffect({
      kind: 'shellAction',
      runId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'action-1',
      command: 'npm install',
      requiresApproval: false,
    });

    const expectedData = {
      messageId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'action-1',
      action: {
        type: 'shell',
        content: 'npm install',
      },
    };

    expect(workbenchMocks.addAction).toHaveBeenCalledWith(expectedData);
    expect(workbenchMocks.runAction).toHaveBeenCalledWith(expectedData);
    expect(registryMocks.markStructuredShellExecuted).toHaveBeenCalledWith('npm install');
  });

  it('run.failed 终态信号按 runId 收口未完成结构化动作', () => {
    failProjectActionsForRun('run-1', 'Provider stream failed');

    expect(workbenchMocks.failActionsForRun).toHaveBeenCalledWith('run-1', 'Provider stream failed');
  });
});
