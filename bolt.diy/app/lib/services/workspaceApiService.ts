import type { FileMap } from '~/lib/stores/files';

export type WorkspaceRevision = string | number;

export interface WorkspaceFileTreeEntry {
  path: string;
  type: 'file' | 'folder' | string;
  isBinary?: boolean;
  content?: string;
}

export interface WorkspaceSnapshot {
  workspaceId: string;
  currentRevision?: WorkspaceRevision;
  savedFiles: FileMap;
}

export interface WorkspaceMetadata {
  workspaceId: string;
  currentRevision?: WorkspaceRevision;
  fileTree?: WorkspaceFileTreeEntry[] | FileMap;
  savedFiles?: FileMap;
}

export interface WorkspaceFileResponse {
  workspaceId?: string;
  path?: string;
  content: string;
  currentRevision?: WorkspaceRevision;
  isBinary?: boolean;
}

export interface SaveWorkspaceFileResponse {
  workspaceId?: string;
  path?: string;
  content?: string;
  currentRevision?: WorkspaceRevision;
  revision?: WorkspaceRevision;
}

function encodePath(path: string): string {
  return encodeURIComponent(path);
}

async function parseJson<T>(response: Response): Promise<T> {
  if (!response.ok) {
    const message = await response.text().catch(() => '');
    throw new Error(message || `Workspace request failed: HTTP ${response.status}`);
  }

  return (await response.json()) as T;
}

function normalizeWorkspaceId(workspaceId: string | number): string {
  const normalized = String(workspaceId).trim();

  if (!normalized) {
    throw new Error('workspaceId is required');
  }

  return normalized;
}

function normalizeWorkspaceMetadata(workspaceId: string, data: any): WorkspaceMetadata {
  return {
    workspaceId: String(data.workspaceId ?? workspaceId),
    currentRevision: data.currentRevision ?? data.revision ?? data.currentRevisionNo,
    fileTree: data.fileTree ?? data.files ?? data.savedFiles,
    savedFiles: data.savedFiles,
  };
}

export const workspaceApiService = {
  async getWorkspace(workspaceId: string | number): Promise<WorkspaceMetadata> {
    const normalizedWorkspaceId = normalizeWorkspaceId(workspaceId);
    const data = await parseJson<any>(await fetch(`/api/workspaces/${encodeURIComponent(normalizedWorkspaceId)}`));

    return normalizeWorkspaceMetadata(normalizedWorkspaceId, data);
  },

  async getWorkspaceFile(workspaceId: string | number, path: string): Promise<WorkspaceFileResponse> {
    const normalizedWorkspaceId = normalizeWorkspaceId(workspaceId);

    return parseJson<WorkspaceFileResponse>(
      await fetch(`/api/workspaces/${encodeURIComponent(normalizedWorkspaceId)}/files?path=${encodePath(path)}`),
    );
  },

  async saveWorkspaceFile(
    workspaceId: string | number,
    path: string,
    content: string,
    revision?: WorkspaceRevision,
  ): Promise<SaveWorkspaceFileResponse> {
    const normalizedWorkspaceId = normalizeWorkspaceId(workspaceId);

    return parseJson<SaveWorkspaceFileResponse>(
      await fetch(`/api/workspaces/${encodeURIComponent(normalizedWorkspaceId)}/files`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          path,
          content,
          revision,
          currentRevision: revision,
        }),
      }),
    );
  },

  async syncWorkspaceToWebContainer(workspaceId: string | number): Promise<WorkspaceSnapshot> {
    const normalizedWorkspaceId = normalizeWorkspaceId(workspaceId);
    const data = await parseJson<any>(
      await fetch(`/api/workspaces/${encodeURIComponent(normalizedWorkspaceId)}/snapshot`),
    );

    return {
      workspaceId: String(data.workspaceId ?? normalizedWorkspaceId),
      currentRevision: data.currentRevision ?? data.revision ?? data.currentRevisionNo,
      savedFiles: data.savedFiles ?? data.files ?? data.fileTree ?? {},
    };
  },
};
