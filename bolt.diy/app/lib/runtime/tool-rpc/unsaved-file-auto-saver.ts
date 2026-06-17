import { webcontainerContext } from '~/lib/webcontainer';
import { workbenchStore } from '~/lib/stores/workbench';
import { AutoSaveError } from './types';
import { workspaceFsMutex } from './workspace-fs-mutex';

interface AutoSaveOptions {
  reason: 'before-run' | 'before-tool';
}

async function verifySavedFile(filePath: string): Promise<boolean> {
  const currentFile = workbenchStore.files.get()[filePath];
  if (!currentFile || currentFile.type !== 'file') {
    return false;
  }

  const documentValue = workbenchStore.getDocumentValue(filePath);
  if (typeof documentValue !== 'string') {
    return false;
  }

  return currentFile.content === documentValue;
}

export async function saveAllFilesWithChecks(_options: AutoSaveOptions): Promise<void> {
  return workspaceFsMutex.runExclusive(async () => {
    if (!webcontainerContext.loaded) {
      throw new AutoSaveError('Auto save failed before tool execution', {
        reason: 'webcontainer_not_ready',
      });
    }

    const unsavedFiles = Array.from(workbenchStore.unsavedFiles.get());

    for (const filePath of unsavedFiles) {
      const currentDocument = workbenchStore.currentDocument.get();
      const documentValue =
        currentDocument?.filePath === filePath
          ? currentDocument.value
          : workbenchStore.getDocumentValue(filePath);

      if (typeof documentValue !== 'string') {
        throw new AutoSaveError('Auto save failed before tool execution', {
          failedFiles: [filePath],
          reason: 'editor_content_missing',
        });
      }

      try {
        await workbenchStore.saveFile(filePath);
      } catch {
        throw new AutoSaveError('Auto save failed before tool execution', {
          failedFiles: [filePath],
          reason: 'webcontainer_write_failed',
        });
      }

      const verified = await verifySavedFile(filePath);
      if (!verified) {
        throw new AutoSaveError('Auto save failed before tool execution', {
          failedFiles: [filePath],
          reason: 'read_back_mismatch',
        });
      }
    }
  });
}
