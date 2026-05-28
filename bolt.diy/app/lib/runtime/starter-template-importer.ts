import type { ArtifactCallbackData, ActionCallbackData } from '~/lib/runtime/message-parser';
import { workbenchStore } from '~/lib/stores/workbench';
import type { FileMap } from '~/lib/stores/files';
import type { StarterTemplateImport, StarterTemplateImportFile } from '~/utils/selectStarterTemplate';
import type { Message } from 'ai';

export interface AppliedStarterTemplateImport {
  artifactId: string;
  assistantMessage: string;
  hiddenContext: string;
  files: FileMap;
}

/**
 * 为 starter template 生成与 workbenchStore 一致的文件快照，确保首轮请求能看到完整工作区。
 */
export function buildStarterTemplateFileMap(files: StarterTemplateImportFile[]): FileMap {
  const fileMap: FileMap = {};

  for (const file of files) {
    const pathSegments = file.path.split('/').filter(Boolean);
    let currentFolderPath = '';

    for (const folderSegment of pathSegments.slice(0, -1)) {
      currentFolderPath = currentFolderPath ? `${currentFolderPath}/${folderSegment}` : folderSegment;

      if (!fileMap[currentFolderPath]) {
        fileMap[currentFolderPath] = { type: 'folder' };
      }
    }

    fileMap[file.path] = {
      type: 'file',
      content: file.content,
      isBinary: false,
    };
  }

  return fileMap;
}

/**
 * 生成给 Markdown 占位链路使用的 artifact 节点，统一 starter template 与 native project.action 的 Artifact UI 入口。
 */
export function buildArtifactPlaceholder(messageId: string, artifactId: string): string {
  return `<div class="__boltArtifact__" data-message-id="${messageId}" data-artifact-id="${artifactId}"></div>`;
}

/**
 * 兼容 starter template 调用点，避免模板导入链路回退到源码正文。
 */
export function buildStarterTemplatePlaceholder(messageId: string, artifactId: string): string {
  return buildArtifactPlaceholder(messageId, artifactId);
}

/**
 * 构造聊天消息列表可直接渲染的 assistant artifact 占位消息，供 native project.action 复用。
 */
export function buildArtifactPlaceholderMessage(options: {
  id: string;
  messageId: string;
  artifactId: string;
}): Message {
  return {
    id: options.id,
    role: 'assistant',
    content: buildArtifactPlaceholder(options.messageId, options.artifactId),
  };
}

/**
 * 将 starter template 结构化导入 workbench，并返回可发送给聊天流的占位消息与 files 快照。
 */
export function importStarterTemplate(options: {
  messageId: string;
  templateImport: StarterTemplateImport;
}): AppliedStarterTemplateImport {
  const { messageId, templateImport } = options;
  const { artifact, files, hiddenContext } = templateImport;

  workbenchStore.showWorkbench.set(true);

  const artifactData: ArtifactCallbackData = {
    messageId,
    id: artifact.id,
    artifactId: artifact.id,
    title: artifact.title,
    type: artifact.type,
  };
  workbenchStore.addArtifact(artifactData);

  files.forEach((file, index) => {
    const actionData: ActionCallbackData = {
      messageId,
      artifactId: artifact.id,
      actionId: `starter-template-file-${index}`,
      action: {
        type: 'file',
        filePath: file.path,
        content: file.content,
      },
    };

    workbenchStore.addAction(actionData);
    workbenchStore.runAction(actionData);
  });

  return {
    artifactId: artifact.id,
    assistantMessage: buildStarterTemplatePlaceholder(messageId, artifact.id),
    hiddenContext,
    files: buildStarterTemplateFileMap(files),
  };
}
