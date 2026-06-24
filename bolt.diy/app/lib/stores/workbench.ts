import { atom, map, type MapStore, type ReadableAtom, type WritableAtom } from 'nanostores';
import type { EditorDocument, ScrollPosition } from '~/components/editor/codemirror/CodeMirrorEditor';
import { ActionRunner, resolveFileActionPath } from '~/lib/runtime/action-runner';
import type { ActionCallbackData, ArtifactCallbackData } from '~/lib/runtime/message-parser';
import { workspaceApiService, type WorkspaceRevision } from '~/lib/services/workspaceApiService';
import { syncSavedWorkspaceToWebContainer } from '~/lib/runtime/workspace-sync';
import { webcontainer } from '~/lib/webcontainer';
import type { ITerminal } from '~/types/terminal';
import { unreachable } from '~/utils/unreachable';
import { EditorStore } from './editor';
import { FilesStore, type FileMap } from './files';
import { PreviewsStore } from './previews';
import { TerminalStore } from './terminal';
import JSZip from 'jszip';
import fileSaver from 'file-saver';
import { Octokit, type RestEndpointMethodTypes } from '@octokit/rest';
import { extractRelativePath } from '~/utils/diff';
import { description } from '~/lib/persistence';
import Cookies from 'js-cookie';
import { createSampler } from '~/utils/sampler';
import type { ActionAlert, DeployAlert, SupabaseAlert } from '~/types/actions';
import { WORK_DIR } from '~/utils/constants';
import type { ToolExecutionEvent } from '~/lib/runtime/react-step-state';

const { saveAs } = fileSaver;

export interface ArtifactState {
  id: string;
  messageId: string;
  title: string;
  type?: string;
  closed: boolean;
  runner: ActionRunner;
}

export type ArtifactUpdateState = Pick<ArtifactState, 'title' | 'closed'>;

type Artifacts = MapStore<Record<string, ArtifactState>>;

export type WorkbenchViewType = 'code' | 'diff' | 'preview';

export class WorkbenchStore {
  #previewsStore = new PreviewsStore(webcontainer);
  #filesStore = new FilesStore(webcontainer);
  #editorStore = new EditorStore(this.#filesStore);
  #terminalStore = new TerminalStore(webcontainer);

  #reloadedMessages = new Set<string>();

  artifacts: Artifacts = import.meta.hot?.data.artifacts ?? map({});

  showWorkbench: WritableAtom<boolean> = import.meta.hot?.data.showWorkbench ?? atom(false);
  currentView: WritableAtom<WorkbenchViewType> = import.meta.hot?.data.currentView ?? atom('code');
  dirtyFiles: WritableAtom<Set<string>> = import.meta.hot?.data.dirtyFiles ?? atom(new Set<string>());
  savedFiles: MapStore<FileMap> = import.meta.hot?.data.savedFiles ?? map({});
  workspaceId: WritableAtom<string | undefined> = import.meta.hot?.data.workspaceId ?? atom<string | undefined>();
  currentRevision: WritableAtom<WorkspaceRevision | undefined> =
    import.meta.hot?.data.currentRevision ?? atom<WorkspaceRevision | undefined>();
  unsavedFiles = this.dirtyFiles;
  actionAlert: WritableAtom<ActionAlert | undefined> =
    import.meta.hot?.data.actionAlert ?? atom<ActionAlert | undefined>(undefined);
  supabaseAlert: WritableAtom<SupabaseAlert | undefined> =
    import.meta.hot?.data.supabaseAlert ?? atom<SupabaseAlert | undefined>(undefined);
  deployAlert: WritableAtom<DeployAlert | undefined> =
    import.meta.hot?.data.deployAlert ?? atom<DeployAlert | undefined>(undefined);
  modifiedFiles = new Set<string>();
  artifactIdList: string[] = [];
  #globalExecutionQueue = Promise.resolve();
  #actionStreamSamplers = new Map<string, (data: ActionCallbackData, isStreaming?: boolean) => void>();
  #executionSubscribers = new Set<(event: ToolExecutionEvent) => void>();
  constructor() {
    if (import.meta.hot) {
      import.meta.hot.data.artifacts = this.artifacts;
      import.meta.hot.data.dirtyFiles = this.dirtyFiles;
      import.meta.hot.data.savedFiles = this.savedFiles;
      import.meta.hot.data.workspaceId = this.workspaceId;
      import.meta.hot.data.currentRevision = this.currentRevision;
      import.meta.hot.data.showWorkbench = this.showWorkbench;
      import.meta.hot.data.currentView = this.currentView;
      import.meta.hot.data.actionAlert = this.actionAlert;
      import.meta.hot.data.supabaseAlert = this.supabaseAlert;
      import.meta.hot.data.deployAlert = this.deployAlert;

      // Ensure binary files are properly preserved across hot reloads
      const filesMap = this.files.get();

      for (const [path, dirent] of Object.entries(filesMap)) {
        if (dirent?.type === 'file' && dirent.isBinary && dirent.content) {
          // Make sure binary content is preserved
          this.files.setKey(path, { ...dirent });
        }
      }
    }
  }

  addToExecutionQueue(callback: () => Promise<void>) {
    this.#globalExecutionQueue = this.#globalExecutionQueue.then(() => callback());
  }

  get previews() {
    return this.#previewsStore.previews;
  }

  get files() {
    return this.#filesStore.files;
  }

  get currentDocument(): ReadableAtom<EditorDocument | undefined> {
    return this.#editorStore.currentDocument;
  }

  get selectedFile(): ReadableAtom<string | undefined> {
    return this.#editorStore.selectedFile;
  }

  get firstArtifact(): ArtifactState | undefined {
    return this.#getArtifact(this.artifactIdList[0]);
  }

  get filesCount(): number {
    return this.#filesStore.filesCount;
  }

  get hasDirtyFiles() {
    return this.dirtyFiles.get().size > 0;
  }

  get dirtyFileCount() {
    return this.dirtyFiles.get().size;
  }

  get showTerminal() {
    return this.#terminalStore.showTerminal;
  }
  get boltTerminal() {
    return this.#terminalStore.boltTerminal;
  }
  get alert() {
    return this.actionAlert;
  }
  clearAlert() {
    this.actionAlert.set(undefined);
  }

  get SupabaseAlert() {
    return this.supabaseAlert;
  }

  clearSupabaseAlert() {
    this.supabaseAlert.set(undefined);
  }

  get DeployAlert() {
    return this.deployAlert;
  }

  clearDeployAlert() {
    this.deployAlert.set(undefined);
  }

  toggleTerminal(value?: boolean) {
    this.#terminalStore.toggleTerminal(value);
  }

  attachTerminal(terminal: ITerminal) {
    this.#terminalStore.attachTerminal(terminal);
  }
  attachBoltTerminal(terminal: ITerminal) {
    this.#terminalStore.attachBoltTerminal(terminal);
  }

  ensureBoltTerminalReady() {
    return this.#terminalStore.ensureBoltTerminalReady();
  }

  detachTerminal(terminal: ITerminal) {
    this.#terminalStore.detachTerminal(terminal);
  }

  onTerminalResize(cols: number, rows: number) {
    this.#terminalStore.onTerminalResize(cols, rows);
  }

  setDocuments(files: FileMap) {
    this.#editorStore.setDocuments(files);

    if (this.#filesStore.filesCount > 0 && this.currentDocument.get() === undefined) {
      // we find the first file and select it
      for (const [filePath, dirent] of Object.entries(files)) {
        if (dirent?.type === 'file') {
          this.setSelectedFile(filePath);
          break;
        }
      }
    }
  }

  setShowWorkbench(show: boolean) {
    this.showWorkbench.set(show);
  }

  setCurrentDocumentContent(newContent: string) {
    const filePath = this.currentDocument.get()?.filePath;

    if (!filePath) {
      return;
    }

    const savedFile = this.savedFiles.get()[filePath];
    const fileStoreFile = this.#filesStore.getFile(filePath);
    const originalContent = savedFile?.type === 'file' ? savedFile.content : fileStoreFile?.content;
    const unsavedChanges = originalContent !== undefined && originalContent !== newContent;

    this.#editorStore.updateFile(filePath, newContent);

    const currentDocument = this.currentDocument.get();

    if (currentDocument) {
      const previousUnsavedFiles = this.dirtyFiles.get();

      if (unsavedChanges && previousUnsavedFiles.has(currentDocument.filePath)) {
        return;
      }

      const newUnsavedFiles = new Set(previousUnsavedFiles);

      if (unsavedChanges) {
        newUnsavedFiles.add(currentDocument.filePath);
      } else {
        newUnsavedFiles.delete(currentDocument.filePath);
      }

      this.dirtyFiles.set(newUnsavedFiles);
    }
  }

  setCurrentDocumentScrollPosition(position: ScrollPosition) {
    const editorDocument = this.currentDocument.get();

    if (!editorDocument) {
      return;
    }

    const { filePath } = editorDocument;

    this.#editorStore.updateScrollPosition(filePath, position);
  }

  setSelectedFile(filePath: string | undefined) {
    this.#editorStore.setSelectedFile(filePath);
  }

  async openWorkspace(input: { workspaceId?: string | number; currentRevision?: WorkspaceRevision }) {
    if (!input.workspaceId) {
      return;
    }

    const workspace = await workspaceApiService.getWorkspace(input.workspaceId);
    const nextWorkspaceId = workspace.workspaceId;
    const nextRevision = workspace.currentRevision ?? input.currentRevision;
    const nextFiles = normalizeWorkspaceFiles(workspace.savedFiles ?? workspace.fileTree ?? {});

    this.workspaceId.set(nextWorkspaceId);
    this.currentRevision.set(nextRevision);
    this.savedFiles.set(nextFiles);
    this.dirtyFiles.set(new Set());
    this.#filesStore.replaceFiles(nextFiles);
    this.#editorStore.setDocuments(nextFiles);
    await this.selectFirstFileIfNeeded(nextFiles);
  }

  async ensureWorkspaceFile(filePath: string) {
    const workspaceId = this.workspaceId.get();

    if (!workspaceId) {
      return;
    }

    const savedFile = this.savedFiles.get()[filePath];

    if ((savedFile?.type === 'file' && savedFile.isContentLoaded) || this.dirtyFiles.get().has(filePath)) {
      return;
    }

    const response = await workspaceApiService.getWorkspaceFile(workspaceId, toWorkspaceRelativePath(filePath));
    const file = {
      type: 'file' as const,
      content: response.content,
      isBinary: !!response.isBinary,
      isContentLoaded: true,
    };

    this.savedFiles.setKey(filePath, file);
    this.#filesStore.files.setKey(filePath, file);
    this.#editorStore.setDocuments(this.#filesStore.files.get());
    this.currentRevision.set(response.currentRevision ?? this.currentRevision.get());
  }

  async setSelectedFileFromWorkspace(filePath: string | undefined) {
    if (!filePath) {
      this.setSelectedFile(undefined);
      return;
    }

    await this.ensureWorkspaceFile(filePath);
    this.setSelectedFile(filePath);
  }

  getDirtyFilePaths() {
    return Array.from(this.dirtyFiles.get());
  }

  getDocumentValue(filePath: string): string | undefined {
    return this.#editorStore.documents.get()[filePath]?.value;
  }

  async saveFile(filePath: string) {
    const documents = this.#editorStore.documents.get();
    const document = documents[filePath];

    if (document === undefined) {
      return;
    }

    /*
     * For scoped locks, we would need to implement diff checking here
     * to determine if the user is modifying existing code or just adding new code
     * This is a more complex feature that would be implemented in a future update
     */

    const workspaceId = this.workspaceId.get();

    if (workspaceId) {
      const response = await workspaceApiService.saveWorkspaceFile(
        workspaceId,
        toWorkspaceRelativePath(filePath),
        document.value,
        this.currentRevision.get(),
      );
      const nextRevision = response.currentRevision ?? response.revision ?? this.currentRevision.get();
      const nextFile = {
        type: 'file' as const,
        content: response.content ?? document.value,
        isBinary: false,
        isContentLoaded: true,
      };

      this.currentRevision.set(nextRevision);
      this.savedFiles.setKey(filePath, nextFile);
      this.#filesStore.files.setKey(filePath, nextFile);
      this.#editorStore.setDocuments(this.#filesStore.files.get());
    } else {
      await this.#filesStore.saveFile(filePath, document.value);
      this.savedFiles.setKey(filePath, {
        type: 'file',
        content: document.value,
        isBinary: false,
        isContentLoaded: true,
      });
    }

    const newUnsavedFiles = new Set(this.dirtyFiles.get());
    newUnsavedFiles.delete(filePath);

    this.dirtyFiles.set(newUnsavedFiles);
  }

  async saveCurrentDocument() {
    const currentDocument = this.currentDocument.get();

    if (currentDocument === undefined) {
      return;
    }

    await this.saveFile(currentDocument.filePath);
  }

  resetCurrentDocument() {
    const currentDocument = this.currentDocument.get();

    if (currentDocument === undefined) {
      return;
    }

    const { filePath } = currentDocument;
    const savedFile = this.savedFiles.get()[filePath];
    const file = savedFile?.type === 'file' ? savedFile : this.#filesStore.getFile(filePath);

    if (!file) {
      return;
    }

    this.#editorStore.updateFile(filePath, file.content);

    const nextDirtyFiles = new Set(this.dirtyFiles.get());
    nextDirtyFiles.delete(filePath);
    this.dirtyFiles.set(nextDirtyFiles);
  }

  async saveAllFiles() {
    for (const filePath of Array.from(this.dirtyFiles.get())) {
      await this.saveFile(filePath);
    }
  }

  async syncSavedWorkspaceToWebContainer() {
    const workspaceId = this.workspaceId.get();

    if (!workspaceId) {
      return;
    }

    const wc = await webcontainer;
    const snapshot = await syncSavedWorkspaceToWebContainer(wc, workspaceId);
    const savedFiles = normalizeWorkspaceFiles(snapshot.savedFiles);

    this.currentRevision.set(snapshot.currentRevision ?? this.currentRevision.get());
    this.savedFiles.set(savedFiles);
    this.#filesStore.replaceFiles(
      mergeDirtyFiles(savedFiles, this.#editorStore.documents.get(), this.dirtyFiles.get()),
    );
    this.#editorStore.setDocuments(this.#filesStore.files.get());
    await this.selectFirstFileIfNeeded(savedFiles);
  }

  async selectFirstFileIfNeeded(files: FileMap) {
    if (this.currentDocument.get() !== undefined) {
      return;
    }

    for (const [filePath, dirent] of Object.entries(files)) {
      if (dirent?.type === 'file') {
        await this.setSelectedFileFromWorkspace(filePath);
        break;
      }
    }
  }

  async writeFileFromTool(filePath: string, content: string) {
    const wc = await webcontainer;
    const { fullPath } = resolveFileActionPath(wc.workdir, filePath);
    this.#emitDisplayOnlyExecutionEvent({
      commandId: fullPath,
      toolCallId: fullPath,
      toolName: 'legacy.project_write_file',
      status: 'complete',
      filePath: fullPath,
      byteLength: content.length,
    });

    return fullPath;
  }

  getFileModifcations() {
    return this.#filesStore.getFileModifications();
  }

  getModifiedFiles() {
    return this.#filesStore.getModifiedFiles();
  }

  resetAllFileModifications() {
    this.#filesStore.resetFileModifications();
  }

  /**
   * Lock a file to prevent edits
   * @param filePath Path to the file to lock
   * @returns True if the file was successfully locked
   */
  lockFile(filePath: string) {
    return this.#filesStore.lockFile(filePath);
  }

  /**
   * Lock a folder and all its contents to prevent edits
   * @param folderPath Path to the folder to lock
   * @returns True if the folder was successfully locked
   */
  lockFolder(folderPath: string) {
    return this.#filesStore.lockFolder(folderPath);
  }

  /**
   * Unlock a file to allow edits
   * @param filePath Path to the file to unlock
   * @returns True if the file was successfully unlocked
   */
  unlockFile(filePath: string) {
    return this.#filesStore.unlockFile(filePath);
  }

  /**
   * Unlock a folder and all its contents to allow edits
   * @param folderPath Path to the folder to unlock
   * @returns True if the folder was successfully unlocked
   */
  unlockFolder(folderPath: string) {
    return this.#filesStore.unlockFolder(folderPath);
  }

  /**
   * Check if a file is locked
   * @param filePath Path to the file to check
   * @returns Object with locked status, lock mode, and what caused the lock
   */
  isFileLocked(filePath: string) {
    return this.#filesStore.isFileLocked(filePath);
  }

  /**
   * Check if a folder is locked
   * @param folderPath Path to the folder to check
   * @returns Object with locked status, lock mode, and what caused the lock
   */
  isFolderLocked(folderPath: string) {
    return this.#filesStore.isFolderLocked(folderPath);
  }

  async createFile(filePath: string, content: string | Uint8Array = '') {
    try {
      const success = await this.#filesStore.createFile(filePath, content);

      if (success) {
        this.setSelectedFile(filePath);

        /*
         * For empty files, we need to ensure they're not marked as unsaved
         * Only check for empty string, not empty Uint8Array
         */
        if (typeof content === 'string' && content === '') {
          const newUnsavedFiles = new Set(this.unsavedFiles.get());
          newUnsavedFiles.delete(filePath);
          this.unsavedFiles.set(newUnsavedFiles);
        }
      }

      return success;
    } catch (error) {
      console.error('Failed to create file:', error);
      throw error;
    }
  }

  async createFolder(folderPath: string) {
    try {
      return await this.#filesStore.createFolder(folderPath);
    } catch (error) {
      console.error('Failed to create folder:', error);
      throw error;
    }
  }

  async deleteFile(filePath: string) {
    try {
      const currentDocument = this.currentDocument.get();
      const isCurrentFile = currentDocument?.filePath === filePath;

      const success = await this.#filesStore.deleteFile(filePath);

      if (success) {
        const newUnsavedFiles = new Set(this.unsavedFiles.get());

        if (newUnsavedFiles.has(filePath)) {
          newUnsavedFiles.delete(filePath);
          this.unsavedFiles.set(newUnsavedFiles);
        }

        if (isCurrentFile) {
          const files = this.files.get();
          let nextFile: string | undefined = undefined;

          for (const [path, dirent] of Object.entries(files)) {
            if (dirent?.type === 'file') {
              nextFile = path;
              break;
            }
          }

          this.setSelectedFile(nextFile);
        }
      }

      return success;
    } catch (error) {
      console.error('Failed to delete file:', error);
      throw error;
    }
  }

  async deleteFolder(folderPath: string) {
    try {
      const currentDocument = this.currentDocument.get();
      const isInCurrentFolder = currentDocument?.filePath?.startsWith(folderPath + '/');

      const success = await this.#filesStore.deleteFolder(folderPath);

      if (success) {
        const unsavedFiles = this.unsavedFiles.get();
        const newUnsavedFiles = new Set<string>();

        for (const file of unsavedFiles) {
          if (!file.startsWith(folderPath + '/')) {
            newUnsavedFiles.add(file);
          }
        }

        if (newUnsavedFiles.size !== unsavedFiles.size) {
          this.unsavedFiles.set(newUnsavedFiles);
        }

        if (isInCurrentFolder) {
          const files = this.files.get();
          let nextFile: string | undefined = undefined;

          for (const [path, dirent] of Object.entries(files)) {
            if (dirent?.type === 'file') {
              nextFile = path;
              break;
            }
          }

          this.setSelectedFile(nextFile);
        }
      }

      return success;
    } catch (error) {
      console.error('Failed to delete folder:', error);
      throw error;
    }
  }

  abortAllActions() {
    for (const artifact of Object.values(this.artifacts.get())) {
      for (const action of Object.values(artifact.runner.actions.get())) {
        if (action.status === 'pending' || action.status === 'running') {
          action.abort();
        }
      }
    }
  }

  setReloadedMessages(messages: string[]) {
    this.#reloadedMessages = new Set(messages);
  }

  addArtifact({ messageId, title, id, type }: ArtifactCallbackData) {
    const artifact = this.#getArtifact(id);

    if (artifact) {
      return;
    }

    if (!this.artifactIdList.includes(id)) {
      this.artifactIdList.push(id);
    }

    this.artifacts.setKey(id, {
      id,
      messageId,
      title,
      closed: false,
      type,
      runner: new ActionRunner(
        webcontainer,
        () => this.boltTerminal,
        (alert) => {
          if (this.#reloadedMessages.has(messageId)) {
            return;
          }

          this.actionAlert.set(alert);
        },
        (alert) => {
          if (this.#reloadedMessages.has(messageId)) {
            return;
          }

          this.supabaseAlert.set(alert);
        },
        (alert) => {
          if (this.#reloadedMessages.has(messageId)) {
            return;
          }

          this.deployAlert.set(alert);
        },
      ),
    });
  }

  updateArtifact({ artifactId }: ArtifactCallbackData, state: Partial<ArtifactUpdateState>) {
    if (!artifactId) {
      return;
    }

    const artifact = this.#getArtifact(artifactId);

    if (!artifact) {
      return;
    }

    this.artifacts.setKey(artifactId, { ...artifact, ...state });
  }

  addAction(data: ActionCallbackData) {
    // this._addAction(data);

    this.addToExecutionQueue(() => this._addAction(data));
  }
  async _addAction(data: ActionCallbackData) {
    const { artifactId } = data;

    const artifact = this.#getArtifact(artifactId);

    if (!artifact) {
      unreachable('Artifact not found');
    }

    return artifact.runner.addAction(data);
  }

  runAction(data: ActionCallbackData, isStreaming: boolean = false) {
    if (isStreaming) {
      this.sampleStreamingAction(data, isStreaming);
    } else {
      this.#actionStreamSamplers.delete(data.actionId);
      this.addToExecutionQueue(() => this._runAction(data, isStreaming));
    }
  }
  async _runAction(data: ActionCallbackData, isStreaming: boolean = false) {
    const { artifactId } = data;

    const artifact = this.#getArtifact(artifactId);

    if (!artifact) {
      unreachable('Artifact not found');
    }

    const action = artifact.runner.actions.get()[data.actionId];

    if (!action || action.executed) {
      return;
    }

    if (data.action.type === 'file') {
      const wc = await webcontainer;
      let fullPath: string;

      try {
        fullPath = resolveFileActionPath(wc.workdir, data.action.filePath).fullPath;
      } catch {
        artifact.runner.markDisplayOnlyAction(data.actionId, data.action);
        return;
      }

      const normalizedData: ActionCallbackData = {
        ...data,
        action: {
          ...data.action,
          filePath: fullPath,
        },
      };

      /*
       * For scoped locks, we would need to implement diff checking here
       * to determine if the AI is modifying existing code or just adding new code
       * This is a more complex feature that would be implemented in a future update
       */

      if (!isStreaming && this.selectedFile.value !== fullPath) {
        this.setSelectedFile(fullPath);
      }

      if (!isStreaming && this.currentView.value !== 'code') {
        this.currentView.set('code');
      }

      const previousFile = this.#filesStore.getFile(fullPath);
      const previousContent = previousFile?.content;

      if (!isStreaming && previousContent !== undefined && previousContent !== normalizedData.action.content) {
        artifact.runner.setFileDiffBaseline(data.actionId, {
          filePath: fullPath,
          oldContent: previousContent,
          newContent: normalizedData.action.content,
        });
      }

      artifact.runner.markDisplayOnlyAction(data.actionId, normalizedData.action);
      this.#emitDisplayOnlyExecutionEvent({
        commandId: data.actionId,
        toolCallId: data.actionId,
        toolName: 'legacy.project_action.file',
        status: 'complete',
        filePath: fullPath,
        byteLength: normalizedData.action.content.length,
      });
    } else {
      await artifact.runner.runAction(data);
    }
  }

  sampleStreamingAction(data: ActionCallbackData, isStreaming: boolean = false) {
    let sampler = this.#actionStreamSamplers.get(data.actionId);

    if (!sampler) {
      sampler = createSampler(async (sampledData: ActionCallbackData, sampledIsStreaming: boolean = false) => {
        return await this._runAction(sampledData, sampledIsStreaming);
      }, 100);
      this.#actionStreamSamplers.set(data.actionId, sampler);
    }

    sampler(data, isStreaming);
  }

  #getArtifact(id: string) {
    const artifacts = this.artifacts.get();
    return artifacts[id];
  }

  subscribeExecution(callback: (event: ToolExecutionEvent) => void) {
    this.#executionSubscribers.add(callback);

    return () => {
      this.#executionSubscribers.delete(callback);
    };
  }

  #emitDisplayOnlyExecutionEvent(input: Omit<ToolExecutionEvent, 'runId' | 'stepIndex'>) {
    const event: ToolExecutionEvent = {
      runId: 'display-only',
      stepIndex: 0,
      ...input,
    };

    for (const subscriber of this.#executionSubscribers) {
      subscriber(event);
    }
  }

  async downloadZip() {
    const zip = new JSZip();
    const files = this.files.get();

    // Get the project name from the description input, or use a default name
    const projectName = (description.value ?? 'project').toLocaleLowerCase().split(' ').join('_');

    // Generate a simple 6-character hash based on the current timestamp
    const timestampHash = Date.now().toString(36).slice(-6);
    const uniqueProjectName = `${projectName}_${timestampHash}`;

    for (const [filePath, dirent] of Object.entries(files)) {
      if (dirent?.type === 'file' && !dirent.isBinary) {
        const relativePath = extractRelativePath(filePath);

        // split the path into segments
        const pathSegments = relativePath.split('/');

        // if there's more than one segment, we need to create folders
        if (pathSegments.length > 1) {
          let currentFolder = zip;

          for (let i = 0; i < pathSegments.length - 1; i++) {
            currentFolder = currentFolder.folder(pathSegments[i])!;
          }
          currentFolder.file(pathSegments[pathSegments.length - 1], dirent.content);
        } else {
          // if there's only one segment, it's a file in the root
          zip.file(relativePath, dirent.content);
        }
      }
    }

    // Generate the zip file and save it
    const content = await zip.generateAsync({ type: 'blob' });
    saveAs(content, `${uniqueProjectName}.zip`);
  }

  async syncFiles(targetHandle: FileSystemDirectoryHandle) {
    const files = this.files.get();
    const syncedFiles = [];

    for (const [filePath, dirent] of Object.entries(files)) {
      if (dirent?.type === 'file' && !dirent.isBinary) {
        const relativePath = extractRelativePath(filePath);
        const pathSegments = relativePath.split('/');
        let currentHandle = targetHandle;

        for (let i = 0; i < pathSegments.length - 1; i++) {
          currentHandle = await currentHandle.getDirectoryHandle(pathSegments[i], { create: true });
        }

        // create or get the file
        const fileHandle = await currentHandle.getFileHandle(pathSegments[pathSegments.length - 1], {
          create: true,
        });

        // write the file content
        const writable = await fileHandle.createWritable();
        await writable.write(dirent.content);
        await writable.close();

        syncedFiles.push(relativePath);
      }
    }

    return syncedFiles;
  }

  async pushToRepository(
    provider: 'github' | 'gitlab',
    repoName: string,
    commitMessage?: string,
    username?: string,
    token?: string,
    isPrivate: boolean = false,
    branchName: string = 'main',
  ) {
    try {
      const isGitHub = provider === 'github';
      const isGitLab = provider === 'gitlab';

      const authToken = token || Cookies.get(isGitHub ? 'githubToken' : 'gitlabToken');
      const owner = username || Cookies.get(isGitHub ? 'githubUsername' : 'gitlabUsername');

      if (!authToken || !owner) {
        throw new Error(`${provider} token or username is not set in cookies or provided.`);
      }

      const files = this.files.get();

      if (!files || Object.keys(files).length === 0) {
        throw new Error('No files found to push');
      }

      if (isGitHub) {
        // Initialize Octokit with the auth token
        const octokit = new Octokit({ auth: authToken });

        // Check if the repository already exists before creating it
        let repo: RestEndpointMethodTypes['repos']['get']['response']['data'];
        let visibilityJustChanged = false;

        try {
          const resp = await octokit.repos.get({ owner, repo: repoName });
          repo = resp.data;
          console.log('Repository already exists, using existing repo');

          // Check if we need to update visibility of existing repo
          if (repo.private !== isPrivate) {
            console.log(
              `Updating repository visibility from ${repo.private ? 'private' : 'public'} to ${isPrivate ? 'private' : 'public'}`,
            );

            try {
              // Update repository visibility using the update method
              const { data: updatedRepo } = await octokit.repos.update({
                owner,
                repo: repoName,
                private: isPrivate,
              });

              console.log('Repository visibility updated successfully');
              repo = updatedRepo;
              visibilityJustChanged = true;

              // Add a delay after changing visibility to allow GitHub to fully process the change
              console.log('Waiting for visibility change to propagate...');
              await new Promise((resolve) => setTimeout(resolve, 3000)); // 3 second delay
            } catch (visibilityError) {
              console.error('Failed to update repository visibility:', visibilityError);

              // Continue with push even if visibility update fails
            }
          }
        } catch (error) {
          if (error instanceof Error && 'status' in error && error.status === 404) {
            // Repository doesn't exist, so create a new one
            console.log(`Creating new repository with private=${isPrivate}`);

            // Create new repository with specified privacy setting
            const createRepoOptions = {
              name: repoName,
              private: isPrivate,
              auto_init: true,
            };

            console.log('Create repo options:', createRepoOptions);

            const { data: newRepo } = await octokit.repos.createForAuthenticatedUser(createRepoOptions);

            console.log('Repository created:', newRepo.html_url, 'Private:', newRepo.private);
            repo = newRepo;

            // Add a small delay after creating a repository to allow GitHub to fully initialize it
            console.log('Waiting for repository to initialize...');
            await new Promise((resolve) => setTimeout(resolve, 2000)); // 2 second delay
          } else {
            console.error('Cannot create repo:', error);
            throw error; // Some other error occurred
          }
        }

        // Get all files
        const files = this.files.get();

        if (!files || Object.keys(files).length === 0) {
          throw new Error('No files found to push');
        }

        // Function to push files with retry logic
        const pushFilesToRepo = async (attempt = 1): Promise<string> => {
          const maxAttempts = 3;

          try {
            console.log(`Pushing files to repository (attempt ${attempt}/${maxAttempts})...`);

            // Create blobs for each file
            const blobs = await Promise.all(
              Object.entries(files).map(async ([filePath, dirent]) => {
                if (dirent?.type === 'file' && dirent.content) {
                  const { data: blob } = await octokit.git.createBlob({
                    owner: repo.owner.login,
                    repo: repo.name,
                    content: Buffer.from(dirent.content).toString('base64'),
                    encoding: 'base64',
                  });
                  return { path: extractRelativePath(filePath), sha: blob.sha };
                }

                return null;
              }),
            );

            const validBlobs = blobs.filter(Boolean); // Filter out any undefined blobs

            if (validBlobs.length === 0) {
              throw new Error('No valid files to push');
            }

            // Refresh repository reference to ensure we have the latest data
            const repoRefresh = await octokit.repos.get({ owner, repo: repoName });
            repo = repoRefresh.data;

            // Get the latest commit SHA (assuming main branch, update dynamically if needed)
            const { data: ref } = await octokit.git.getRef({
              owner: repo.owner.login,
              repo: repo.name,
              ref: `heads/${repo.default_branch || 'main'}`, // Handle dynamic branch
            });
            const latestCommitSha = ref.object.sha;

            // Create a new tree
            const { data: newTree } = await octokit.git.createTree({
              owner: repo.owner.login,
              repo: repo.name,
              base_tree: latestCommitSha,
              tree: validBlobs.map((blob) => ({
                path: blob!.path,
                mode: '100644',
                type: 'blob',
                sha: blob!.sha,
              })),
            });

            // Create a new commit
            const { data: newCommit } = await octokit.git.createCommit({
              owner: repo.owner.login,
              repo: repo.name,
              message: commitMessage || 'Initial commit from your app',
              tree: newTree.sha,
              parents: [latestCommitSha],
            });

            // Update the reference
            await octokit.git.updateRef({
              owner: repo.owner.login,
              repo: repo.name,
              ref: `heads/${repo.default_branch || 'main'}`, // Handle dynamic branch
              sha: newCommit.sha,
            });

            console.log('Files successfully pushed to repository');

            return repo.html_url;
          } catch (error) {
            console.error(`Error during push attempt ${attempt}:`, error);

            // If we've just changed visibility and this is not our last attempt, wait and retry
            if ((visibilityJustChanged || attempt === 1) && attempt < maxAttempts) {
              const delayMs = attempt * 2000; // Increasing delay with each attempt
              console.log(`Waiting ${delayMs}ms before retry...`);
              await new Promise((resolve) => setTimeout(resolve, delayMs));

              return pushFilesToRepo(attempt + 1);
            }

            throw error; // Rethrow if we're out of attempts
          }
        };

        // Execute the push function with retry logic
        const repoUrl = await pushFilesToRepo();

        // Return the repository URL
        return repoUrl;
      }

      if (isGitLab) {
        const { GitLabApiService: gitLabApiServiceClass } = await import('~/lib/services/gitlabApiService');
        const gitLabApiService = new gitLabApiServiceClass(authToken, 'https://gitlab.com');

        // Check or create repo
        let repo = await gitLabApiService.getProject(owner, repoName);

        if (!repo) {
          repo = await gitLabApiService.createProject(repoName, isPrivate);
          await new Promise((r) => setTimeout(r, 2000)); // Wait for repo initialization
        }

        // Check if branch exists, create if not
        const branchRes = await gitLabApiService.getFile(repo.id, 'README.md', branchName).catch(() => null);

        if (!branchRes || !branchRes.ok) {
          // Create branch from default
          await gitLabApiService.createBranch(repo.id, branchName, repo.default_branch);
          await new Promise((r) => setTimeout(r, 1000));
        }

        const actions = Object.entries(files).reduce(
          (acc, [filePath, dirent]) => {
            if (dirent?.type === 'file' && dirent.content) {
              acc.push({
                action: 'create',
                file_path: extractRelativePath(filePath),
                content: dirent.content,
              });
            }

            return acc;
          },
          [] as { action: 'create' | 'update'; file_path: string; content: string }[],
        );

        // Check which files exist and update action accordingly
        for (const action of actions) {
          const fileCheck = await gitLabApiService.getFile(repo.id, action.file_path, branchName);

          if (fileCheck.ok) {
            action.action = 'update';
          }
        }

        // Commit all files
        await gitLabApiService.commitFiles(repo.id, {
          branch: branchName,
          commit_message: commitMessage || 'Commit multiple files',
          actions,
        });

        return repo.web_url;
      }

      // Should not reach here since we only handle GitHub and GitLab
      throw new Error(`Unsupported provider: ${provider}`);
    } catch (error) {
      console.error('Error pushing to repository:', error);
      throw error; // Rethrow the error for further handling
    }
  }
}

export const workbenchStore = new WorkbenchStore();

function toWorkspaceRelativePath(filePath: string): string {
  return filePath.startsWith(`${WORK_DIR}/`) ? filePath.slice(WORK_DIR.length + 1) : filePath.replace(/^\/+/, '');
}

function toWorkbenchPath(filePath: string): string {
  if (filePath.startsWith(WORK_DIR)) {
    return filePath;
  }

  return `${WORK_DIR}/${filePath.replace(/^\/+/, '')}`;
}

function normalizeWorkspaceFiles(input: FileMap | any[] | undefined): FileMap {
  if (!input) {
    return {};
  }

  if (!Array.isArray(input)) {
    return Object.fromEntries(
      Object.entries(input).map(([filePath, dirent]) => [toWorkbenchPath(filePath), dirent]),
    ) as FileMap;
  }

  const files: FileMap = {};

  for (const entry of input) {
    if (!entry || typeof entry.path !== 'string') {
      continue;
    }

    const filePath = toWorkbenchPath(entry.path);
    files[filePath] =
      entry.type === 'folder'
        ? { type: 'folder' }
        : {
            type: 'file',
            content: typeof entry.content === 'string' ? entry.content : '',
            isBinary: !!entry.isBinary,
            isContentLoaded: typeof entry.content === 'string',
          };
  }

  return files;
}

function mergeDirtyFiles(
  savedFiles: FileMap,
  documents: Record<string, EditorDocument>,
  dirtyFiles: Set<string>,
): FileMap {
  const merged = { ...savedFiles };

  for (const filePath of dirtyFiles) {
    const document = documents[filePath];

    if (document) {
      merged[filePath] = {
        type: 'file',
        content: document.value,
        isBinary: document.isBinary,
      };
    }
  }

  return merged;
}
