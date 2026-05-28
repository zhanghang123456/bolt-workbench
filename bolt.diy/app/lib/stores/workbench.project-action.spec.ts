import { beforeEach, describe, expect, it, vi } from 'vitest';
import { WORK_DIR } from '~/utils/constants';

const webcontainerMocks = vi.hoisted(() => ({
  webcontainer: {
    workdir: '/home/project',
    fs: {
      mkdir: vi.fn().mockResolvedValue(undefined),
      writeFile: vi.fn().mockResolvedValue(undefined),
      readdir: vi.fn().mockResolvedValue([]),
      rm: vi.fn().mockResolvedValue(undefined),
    },
    internal: {
      watchPaths: vi.fn(),
    },
    on: vi.fn(),
  },
}));

vi.mock('~/lib/webcontainer', () => ({
  webcontainer: Promise.resolve(webcontainerMocks.webcontainer),
}));

import { workbenchStore } from './workbench';

describe('WorkbenchStore project.action streaming writes', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    workbenchStore.artifacts.set({});
    workbenchStore.artifactIdList = [];
    workbenchStore.files.set({});
    workbenchStore.currentView.set('code');
    workbenchStore.setSelectedFile(undefined);
  });

  it('does not switch the selected editor file for file.delta streaming updates', async () => {
    const selectedFile = `${WORK_DIR}/src/Selected.ts`;
    const streamedFile = `${WORK_DIR}/src/App.ts`;
    const data = {
      messageId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'file-a',
      action: {
        type: 'file' as const,
        filePath: streamedFile,
        content: 'export const value = 1;',
      },
    };

    workbenchStore.setDocuments({
      [selectedFile]: { type: 'file', content: 'selected', isBinary: false },
      [streamedFile]: { type: 'file', content: '', isBinary: false },
    });
    workbenchStore.files.set({
      [selectedFile]: { type: 'file', content: 'selected', isBinary: false },
      [streamedFile]: { type: 'file', content: '', isBinary: false },
    });
    workbenchStore.setSelectedFile(selectedFile);
    workbenchStore.addArtifact({ messageId: 'run-1', id: 'artifact-1', artifactId: 'artifact-1', title: 'Create files' });
    await workbenchStore._addAction(data);

    const setSelectedFileSpy = vi.spyOn(workbenchStore, 'setSelectedFile');

    await workbenchStore._runAction(data, true);

    expect(setSelectedFileSpy).not.toHaveBeenCalledWith(streamedFile);
    expect(workbenchStore.selectedFile.get()).toBe(selectedFile);
    expect(workbenchStore.currentView.get()).toBe('code');
  });

  it('records old and new content as a diff baseline for existing full writes', async () => {
    const filePath = `${WORK_DIR}/src/App.ts`;
    const data = {
      messageId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'file-a',
      action: {
        type: 'file' as const,
        filePath,
        content: 'export const value = 2;',
      },
    };

    workbenchStore.setDocuments({
      [filePath]: { type: 'file', content: 'export const value = 1;', isBinary: false },
    });
    workbenchStore.files.set({
      [filePath]: { type: 'file', content: 'export const value = 1;', isBinary: false },
    });
    workbenchStore.addArtifact({ messageId: 'run-1', id: 'artifact-1', artifactId: 'artifact-1', title: 'Update files' });
    await workbenchStore._addAction(data);
    await workbenchStore._runAction(data);

    const artifact = workbenchStore.artifacts.get()['artifact-1'];
    expect(artifact.runner.actions.get()[data.actionId].diffBaseline).toEqual({
      filePath,
      oldContent: 'export const value = 1;',
      newContent: 'export const value = 2;',
    });
  });

  it('marks pending and running actions failed for the matching failed run only', async () => {
    const running = {
      messageId: 'run-1',
      artifactId: 'artifact-1',
      actionId: 'file-a',
      action: {
        type: 'file' as const,
        filePath: `${WORK_DIR}/src/App.ts`,
        content: 'A',
      },
    };
    const otherRunAction = {
      messageId: 'run-2',
      artifactId: 'artifact-2',
      actionId: 'file-b',
      action: {
        type: 'file' as const,
        filePath: `${WORK_DIR}/src/Other.ts`,
        content: 'B',
      },
    };

    workbenchStore.setDocuments({
      [running.action.filePath]: { type: 'file', content: '', isBinary: false },
      [otherRunAction.action.filePath]: { type: 'file', content: '', isBinary: false },
    });
    workbenchStore.files.set({
      [running.action.filePath]: { type: 'file', content: '', isBinary: false },
      [otherRunAction.action.filePath]: { type: 'file', content: '', isBinary: false },
    });
    workbenchStore.addArtifact({ messageId: 'run-1', id: 'artifact-1', artifactId: 'artifact-1', title: 'Run 1' });
    workbenchStore.addArtifact({ messageId: 'run-2', id: 'artifact-2', artifactId: 'artifact-2', title: 'Run 2' });
    await workbenchStore._addAction(running);
    await workbenchStore._addAction(otherRunAction);
    await workbenchStore._runAction(running, true);

    workbenchStore.failActionsForRun('run-1', 'Provider stream failed');

    expect(workbenchStore.artifacts.get()['artifact-1'].runner.actions.get()[running.actionId]).toMatchObject({
      status: 'failed',
      error: 'Provider stream failed',
    });
    expect(workbenchStore.artifacts.get()['artifact-2'].runner.actions.get()[otherRunAction.actionId].status).toBe(
      'pending',
    );
  });
});
