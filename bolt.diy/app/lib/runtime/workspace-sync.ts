import type { WebContainer } from '@webcontainer/api';
import { workspaceApiService, type WorkspaceRevision } from '~/lib/services/workspaceApiService';
import { path } from '~/utils/path';
import { WORK_DIR } from '~/utils/constants';
import type { FileMap } from '~/lib/stores/files';

export interface SavedWorkspaceSyncResult {
  workspaceId: string;
  currentRevision?: WorkspaceRevision;
  savedFiles: FileMap;
}

export async function syncSavedWorkspaceToWebContainer(
  webcontainer: WebContainer,
  workspaceId: string | number,
): Promise<SavedWorkspaceSyncResult> {
  const snapshot = await workspaceApiService.syncWorkspaceToWebContainer(workspaceId);
  const savedFiles = normalizeWorkspaceFiles(snapshot.savedFiles);

  for (const [filePath, dirent] of Object.entries(savedFiles)) {
    if (!dirent) {
      continue;
    }

    const relativePath = toRelativeWebContainerPath(webcontainer.workdir, filePath);

    if (!relativePath) {
      continue;
    }

    if (dirent.type === 'folder') {
      await webcontainer.fs.mkdir(relativePath, { recursive: true });
      continue;
    }

    const dirPath = path.dirname(relativePath);

    if (dirPath !== '.') {
      await webcontainer.fs.mkdir(dirPath, { recursive: true });
    }

    await webcontainer.fs.writeFile(relativePath, dirent.content, {
      encoding: dirent.isBinary ? undefined : 'utf8',
    });
  }

  return {
    workspaceId: snapshot.workspaceId,
    currentRevision: snapshot.currentRevision,
    savedFiles,
  };
}

function normalizeWorkspaceFiles(input: FileMap | undefined): FileMap {
  if (!input) {
    return {};
  }

  return Object.fromEntries(
    Object.entries(input).map(([filePath, dirent]) => [
      filePath.startsWith(WORK_DIR) ? filePath : `${WORK_DIR}/${filePath.replace(/^\/+/, '')}`,
      dirent?.type === 'file' ? { ...dirent, isContentLoaded: true } : dirent,
    ]),
  ) as FileMap;
}

function toRelativeWebContainerPath(workdir: string, filePath: string): string {
  const normalized = filePath.startsWith(WORK_DIR) ? filePath : `${WORK_DIR}/${filePath.replace(/^\/+/, '')}`;
  return path.relative(workdir, normalized);
}
