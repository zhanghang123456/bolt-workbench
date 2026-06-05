import { useStore } from '@nanostores/react';
import type { Message } from 'ai';
import { useAnimate } from 'framer-motion';
import { memo, useCallback, useEffect, useRef, useState } from 'react';
import { toast } from 'react-toastify';
import { useMessageParser, usePromptEnhancer, useShortcuts } from '~/lib/hooks';
import { useBoltChatStream } from '~/lib/hooks/useBoltChatStream';
import { useProjectActionEventsV2 } from '~/lib/hooks/useProjectActionEventsV2';
import { description, useChatHistory } from '~/lib/persistence';
import { buildArtifactPlaceholderMessage, importStarterTemplate } from '~/lib/runtime/starter-template-importer';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';
import {
  clearObservationExecutionEvents,
  ReactObservationCoordinator,
  recordObservationExecutionEvent,
  type ReactObservationPendingSubmission,
} from '~/lib/runtime/react-observation-coordinator';
import {
  applyExecutionEventToAgentRunViewState,
  createInitialAgentRunViewState,
  reduceAgentRunViewState,
  type AgentRunViewState,
} from '~/lib/runtime/react-step-state';
import { chatStore } from '~/lib/stores/chat';
import type { FileMap } from '~/lib/stores/files';
import { workbenchStore } from '~/lib/stores/workbench';
import { DEFAULT_MODEL, DEFAULT_PROVIDER, PROMPT_COOKIE_KEY, PROVIDER_LIST } from '~/utils/constants';
import { cubicEasingFn } from '~/utils/easings';
import { createScopedLogger, renderLogger } from '~/utils/logger';
import { BaseChat } from './BaseChat';
import Cookies from 'js-cookie';
import { debounce } from '~/utils/debounce';
import { useSettings } from '~/lib/hooks/useSettings';
import type { ProviderInfo } from '~/types/model';
import { useSearchParams } from '@remix-run/react';
import { createSampler } from '~/utils/sampler';
import { getTemplates, selectStarterTemplate } from '~/utils/selectStarterTemplate';
import { logStore } from '~/lib/stores/logs';
import { streamingState } from '~/lib/stores/streaming';
import { filesToArtifacts } from '~/utils/fileUtils';
import { supabaseConnection } from '~/lib/stores/supabase';
import { defaultDesignScheme, type DesignScheme } from '~/types/design-scheme';
import type { ElementInfo } from '~/components/workbench/Inspector';
import type { TextUIPart, FileUIPart, Attachment } from '@ai-sdk/ui-utils';
import { useMCPStore } from '~/lib/stores/mcp';
import type { LlmErrorAlertType } from '~/types/actions';
import { AgentStepPanel } from './agent-step-panel/AgentStepPanel';

const logger = createScopedLogger('Chat');

export function Chat() {
  renderLogger.trace('Chat');

  const { ready, initialMessages, storeMessageHistory, importChat, exportChat } = useChatHistory();
  const title = useStore(description);
  useEffect(() => {
    workbenchStore.setReloadedMessages(initialMessages.map((m) => m.id));
  }, [initialMessages]);

  return (
    <>
      {ready && (
        <ChatImpl
          description={title}
          initialMessages={initialMessages}
          exportChat={exportChat}
          storeMessageHistory={storeMessageHistory}
          importChat={importChat}
        />
      )}
    </>
  );
}

const processSampledMessages = createSampler(
  (options: {
    messages: Message[];
    initialMessages: Message[];
    isLoading: boolean;
    parseMessages: (messages: Message[], isLoading: boolean) => void;
    storeMessageHistory: (messages: Message[]) => Promise<void>;
  }) => {
    const { messages, initialMessages, isLoading, parseMessages, storeMessageHistory } = options;
    parseMessages(messages, isLoading);

    if (messages.length > initialMessages.length) {
      storeMessageHistory(messages).catch((error) => toast.error(error.message));
    }
  },
  50,
);

interface ChatProps {
  initialMessages: Message[];
  storeMessageHistory: (messages: Message[]) => Promise<void>;
  importChat: (description: string, messages: Message[]) => Promise<void>;
  exportChat: () => void;
  description?: string;
}

type ArtifactOpenEffect = Extract<ProjectActionEffect, { kind: 'artifactOpen' }>;

function buildProjectActionArtifactMessageId(effect: ArtifactOpenEffect): string {
  return `project-action-artifact-${effect.runId}-${effect.artifactId}`;
}

export const ChatImpl = memo(
  ({ description, initialMessages, storeMessageHistory, importChat, exportChat }: ChatProps) => {
    useShortcuts();

    const textareaRef = useRef<HTMLTextAreaElement>(null);
    const [chatStarted, setChatStarted] = useState(initialMessages.length > 0);
    const [uploadedFiles, setUploadedFiles] = useState<File[]>([]);
    const [imageDataList, setImageDataList] = useState<string[]>([]);
    const [searchParams, setSearchParams] = useSearchParams();
    const [fakeLoading, setFakeLoading] = useState(false);
    const files = useStore(workbenchStore.files);
    const [designScheme, setDesignScheme] = useState<DesignScheme>(defaultDesignScheme);
    const actionAlert = useStore(workbenchStore.alert);
    const deployAlert = useStore(workbenchStore.deployAlert);
    const supabaseConn = useStore(supabaseConnection);
    const selectedProject = supabaseConn.stats?.projects?.find(
      (project) => project.id === supabaseConn.selectedProjectId,
    );
    const supabaseAlert = useStore(workbenchStore.supabaseAlert);
    const { activeProviders, promptId, autoSelectTemplate, contextOptimizationEnabled } = useSettings();
    const [llmErrorAlert, setLlmErrorAlert] = useState<LlmErrorAlertType | undefined>(undefined);
    const [model, setModel] = useState(() => {
      const savedModel = Cookies.get('selectedModel');
      return savedModel || DEFAULT_MODEL;
    });
    const [provider, setProvider] = useState(() => {
      const savedProvider = Cookies.get('selectedProvider');
      return (PROVIDER_LIST.find((p) => p.name === savedProvider) || DEFAULT_PROVIDER) as ProviderInfo;
    });
    const { showChat } = useStore(chatStore);
    const [animationScope, animate] = useAnimate();
    const [apiKeys, setApiKeys] = useState<Record<string, string>>({});
    const [selectedElement, setSelectedElement] = useState<ElementInfo | null>(null);
    const mcpSettings = useMCPStore((state) => state.settings);
    const currentRunIdRef = useRef<string | undefined>(undefined);
    const cancelledRunIdsRef = useRef<Set<string>>(new Set());
    const observationCoordinatorRef = useRef<ReactObservationCoordinator | null>(null);
    const [agentRunViewState, setAgentRunViewState] = useState<AgentRunViewState>(() => createInitialAgentRunViewState());
    const [agentStepPanelOpen, setAgentStepPanelOpen] = useState(false);

    const [messages, setMessagesState] = useState<Message[]>(initialMessages);
    const messagesRef = useRef<Message[]>(initialMessages);
    const [input, setInput] = useState(() => Cookies.get(PROMPT_COOKIE_KEY) || '');
    const {
      events: chatStreamEvents,
      isLoading,
      runId: currentStreamRunId,
      error,
      usage: streamUsage,
      messages: streamAssistantMessages,
      start: startBoltChatStream,
      stop,
    } = useBoltChatStream({
      api: '/api/chat',
      onEvent: (event) => {
        setAgentRunViewState((current) => {
          const next = reduceAgentRunViewState(current, event);
          if (next.autoExpanded) {
            setAgentStepPanelOpen(true);
          }
          return next;
        });
        const submission = ensureObservationCoordinator().onChatEvent(event);
        if (submission) {
          void submitObservationBatch(submission).catch((submitError) => {
            logger.error('observation submit failed', submitError);
          });
        }
      },
      onReset: () => {
        const previousRunId = currentRunIdRef.current;
        if (previousRunId) {
          clearObservationExecutionEvents(previousRunId);
          ensureObservationCoordinator().resetRun(previousRunId);
        } else {
          ensureObservationCoordinator().resetRun();
        }
        setAgentRunViewState(createInitialAgentRunViewState());
        setAgentStepPanelOpen(false);
      },
    });
    const streamAssistantMessageIdsRef = useRef<Set<string>>(new Set());
    const projectActionArtifactMessageIdsRef = useRef<Set<string>>(new Set());

    const ensureObservationCoordinator = useCallback(() => {
      if (observationCoordinatorRef.current == null) {
        observationCoordinatorRef.current = new ReactObservationCoordinator();
      }
      return observationCoordinatorRef.current;
    }, []);

    const submitObservationBatch = useCallback(
      async (submission: ReactObservationPendingSubmission) => {
        const response = await fetch(`/api/chat/runs/${encodeURIComponent(submission.runId)}/observations`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(submission.body),
        });

        if (!response.ok) {
          throw new Error(`Observation submit failed: HTTP ${response.status}`);
        }

        ensureObservationCoordinator().markSubmissionCompleted(submission.runId, submission.body.batchId);
      },
      [ensureObservationCoordinator],
    );

    useEffect(() => {
      messagesRef.current = messages;
    }, [messages]);

    useEffect(() => {
      if (streamAssistantMessages.length === 0) {
        // 新一轮 stream 开始时清空临时 id，避免误删上一轮已落入聊天历史的 assistant 消息。
        streamAssistantMessageIdsRef.current = new Set();
        return;
      }

      const nextAssistantIds = new Set(streamAssistantMessages.map((message) => message.id));
      const previousAssistantIds = streamAssistantMessageIdsRef.current;
      streamAssistantMessageIdsRef.current = nextAssistantIds;

      setMessagesState((current) => {
        const nextMessages = current.filter(
          (message) => !previousAssistantIds.has(message.id) || nextAssistantIds.has(message.id),
        );

        for (const streamMessage of streamAssistantMessages) {
          const nextMessage = {
            id: streamMessage.id,
            role: 'assistant' as const,
            content: streamMessage.content,
          };
          const existingIndex = nextMessages.findIndex((message) => message.id === streamMessage.id);

          if (existingIndex === -1) {
            nextMessages.push(nextMessage);
          } else {
            nextMessages[existingIndex] = nextMessage;
          }
        }

        messagesRef.current = nextMessages;
        return nextMessages;
      });
    }, [streamAssistantMessages]);

    const handleInputChange = useCallback((event: React.ChangeEvent<HTMLTextAreaElement>) => {
      setInput(event.target.value);
    }, []);

    const addToolResult = useCallback(() => {
      logger.warn('Ignoring legacy addToolResult call on typed SSE v2 chat stream');
    }, []);

    /**
     * 首轮模板导入后显式覆盖 files，避免同一 tick 内把空工作区发给后端。
     */
    const buildChatRequestBody = useCallback(
      (nextMessages: Message[], options?: { filesOverride?: FileMap }) => ({
        messages: nextMessages,
        apiKeys,
        files: options?.filesOverride ?? files,
        promptId,
        contextOptimization: contextOptimizationEnabled,
        designScheme,
        supabase: {
          isConnected: supabaseConn.isConnected,
          hasSelectedProject: !!selectedProject,
          credentials: {
            supabaseUrl: supabaseConn?.credentials?.supabaseUrl,
            anonKey: supabaseConn?.credentials?.anonKey,
          },
        },
        maxLLMSteps: mcpSettings.maxLLMSteps,
        model,
        provider: { name: provider.name },
      }),
      [
        apiKeys,
        files,
        promptId,
        contextOptimizationEnabled,
        designScheme,
        supabaseConn,
        selectedProject,
        mcpSettings.maxLLMSteps,
        model,
        provider.name,
      ],
    );

    /**
     * typed SSE v2 主链路允许按次注入 filesOverride，用于首轮 starter template 上下文。
     */
    const startTypedChat = useCallback(
      async (nextMessages: Message[], options?: { filesOverride?: FileMap }) => {
        setLlmErrorAlert(undefined);
        await startBoltChatStream({ body: buildChatRequestBody(nextMessages, options) });
        logger.debug('Finished typed SSE v2 streaming');
      },
      [buildChatRequestBody, startBoltChatStream],
    );

    const setMessages = useCallback((next: Message[] | ((current: Message[]) => Message[])) => {
      setMessagesState((current) => {
        const resolved = typeof next === 'function' ? next(current) : next;
        messagesRef.current = resolved;
        return resolved;
      });
    }, []);

    const appendProjectActionArtifactPlaceholder = useCallback(
      (effect: ArtifactOpenEffect) => {
        const messageId = buildProjectActionArtifactMessageId(effect);

        if (projectActionArtifactMessageIdsRef.current.has(messageId)) {
          return;
        }

        setMessages((current) => {
          if (current.some((message) => message.id === messageId)) {
            projectActionArtifactMessageIdsRef.current.add(messageId);
            return current;
          }

          projectActionArtifactMessageIdsRef.current.add(messageId);

          /*
           * native project.action 只携带结构化事件；这里补一条 assistant 占位消息，
           * 复用 Markdown -> Artifact 的既有渲染链路，不恢复 legacy parseMessages。
           */
          return [
            ...current,
            buildArtifactPlaceholderMessage({
              id: messageId,
              messageId: effect.runId,
              artifactId: effect.artifactId,
            }),
          ];
        });
      },
      [setMessages],
    );

    const append = useCallback(
      (message: Message | Omit<Message, 'id'>, options?: { experimental_attachments?: Attachment[] }) => {
        const candidate = message as Message;
        const nextMessage: Message = {
          ...candidate,
          id: candidate.id || `${Date.now()}`,
          content: candidate.content ?? '',
          experimental_attachments: candidate.experimental_attachments ?? options?.experimental_attachments,
        };
        const nextMessages = [...messagesRef.current, nextMessage];
        setMessages(nextMessages);
        void startTypedChat(nextMessages).catch((streamError) => {
          logger.error('typed SSE v2 chat stream failed', streamError);
          setFakeLoading(false);
        });
      },
      [setMessages, startTypedChat],
    );
    useEffect(() => {
      const prompt = searchParams.get('prompt');

      // console.log(prompt, searchParams, model, provider);

      if (prompt) {
        setSearchParams({});
        runAnimation();
        append({
          role: 'user',
          content: `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${prompt}`,
        });
      }
    }, [model, provider, searchParams]);

    const { enhancingPrompt, promptEnhanced, enhancePrompt, resetEnhancer } = usePromptEnhancer();
    const { parsedMessages } = useMessageParser();

    /*
     * typed SSE v2 主路径直接消费 project.action.* 事件；legacy data part consumer
     * 仅保留在隔离兼容代码中，不再参与默认 /api/chat 主路径。
     */
    useProjectActionEventsV2(chatStreamEvents, {
      onArtifactOpened: appendProjectActionArtifactPlaceholder,
      onEffect: (effect) => {
        if (
          effect.kind === 'fileOpen' ||
          effect.kind === 'fileStream' ||
          effect.kind === 'fileClose' ||
          effect.kind === 'shellAction' ||
          effect.kind === 'startAction'
        ) {
          ensureObservationCoordinator().onProjectAction(
            effect.runId,
            effect.actionId,
            effect.kind === 'shellAction' || effect.kind === 'startAction'
              ? 'project_run_command'
              : 'project_write_file',
          );
        }
      },
    });

    useEffect(() => {
      if (currentStreamRunId) {
        currentRunIdRef.current = currentStreamRunId;
        ensureObservationCoordinator().updateRuntimeSnapshot(currentStreamRunId, {
          workspaceFiles: Object.keys(files ?? {}),
          previewState: {
            previews: workbenchStore.previews.get().map((preview) => ({
              port: preview.port,
              ready: preview.ready,
              baseUrl: preview.baseUrl,
            })),
          },
        });
      }
    }, [currentStreamRunId, ensureObservationCoordinator, files]);

    useEffect(() => {
      const unsubscribe = workbenchStore.subscribeExecution((event) => {
        recordObservationExecutionEvent(event);
        setAgentRunViewState((current) => applyExecutionEventToAgentRunViewState(current, event));
        const submission = ensureObservationCoordinator().onExecutionEvent(event);
        if (submission) {
          void submitObservationBatch(submission).catch((submitError) => {
            logger.error('observation submit failed', submitError);
          });
        }
      });

      return unsubscribe;
    }, [ensureObservationCoordinator, submitObservationBatch]);

    useEffect(() => {
      if (!error) {
        return;
      }

      if (currentRunIdRef.current) {
        ensureObservationCoordinator().markRunFailed(currentRunIdRef.current);
      }

      setLlmErrorAlert({
        type: 'error',
        title: 'Request Failed',
        description: error.message,
        provider: provider.name,
        errorType: error.retryable === false ? 'unknown' : 'network',
      });
    }, [ensureObservationCoordinator, error, provider.name]);

    useEffect(() => {
      if (!streamUsage) {
        return;
      }

      setFakeLoading(false);
      console.log('Token usage:', streamUsage);
      logStore.logProvider('Chat response completed', {
        component: 'Chat',
        action: 'response',
        model,
        provider: provider.name,
        usage: streamUsage,
      });
    }, [streamUsage, model, provider.name]);

    const TEXTAREA_MAX_HEIGHT = chatStarted ? 400 : 200;

    useEffect(() => {
      chatStore.setKey('started', initialMessages.length > 0);
    }, []);

    useEffect(() => {
      processSampledMessages({
        messages,
        initialMessages,
        isLoading,
        parseMessages: () => undefined,
        storeMessageHistory,
      });
    }, [messages, isLoading]);

    const scrollTextArea = () => {
      const textarea = textareaRef.current;

      if (textarea) {
        textarea.scrollTop = textarea.scrollHeight;
      }
    };

    const abort = () => {
      const runId = currentRunIdRef.current;

      // 先通知后端写入 Redis cancel 信号，再中断浏览器本地 stream。
      if (runId && !cancelledRunIdsRef.current.has(runId)) {
        cancelledRunIdsRef.current.add(runId);
        ensureObservationCoordinator().markRunCancelled(runId);
        fetch(`/api/chat/runs/${encodeURIComponent(runId)}/cancel`, { method: 'POST', keepalive: true }).catch(
          (error) => {
            logger.warn('Failed to request chat run cancellation', error);
          },
        );
      }

      stop();
      chatStore.setKey('aborted', true);
      workbenchStore.abortAllActions();

      logStore.logProvider('Chat response aborted', {
        component: 'Chat',
        action: 'abort',
        model,
        provider: provider.name,
      });
    };

    const handleError = useCallback(
      (error: any, context: 'chat' | 'template' | 'llmcall' = 'chat') => {
        logger.error(`${context} request failed`, error);

        stop();
        setFakeLoading(false);

        let errorInfo = {
          message: 'An unexpected error occurred',
          isRetryable: true,
          statusCode: 500,
          provider: provider.name,
          type: 'unknown' as const,
          retryDelay: 0,
        };

        if (error.message) {
          try {
            const parsed = JSON.parse(error.message);

            if (parsed.error || parsed.message) {
              errorInfo = { ...errorInfo, ...parsed };
            } else {
              errorInfo.message = error.message;
            }
          } catch {
            errorInfo.message = error.message;
          }
        }

        let errorType: LlmErrorAlertType['errorType'] = 'unknown';
        let title = 'Request Failed';

        if (errorInfo.statusCode === 401 || errorInfo.message.toLowerCase().includes('api key')) {
          errorType = 'authentication';
          title = 'Authentication Error';
        } else if (errorInfo.statusCode === 429 || errorInfo.message.toLowerCase().includes('rate limit')) {
          errorType = 'rate_limit';
          title = 'Rate Limit Exceeded';
        } else if (errorInfo.message.toLowerCase().includes('quota')) {
          errorType = 'quota';
          title = 'Quota Exceeded';
        } else if (errorInfo.statusCode >= 500) {
          errorType = 'network';
          title = 'Server Error';
        }

        logStore.logError(`${context} request failed`, error, {
          component: 'Chat',
          action: 'request',
          error: errorInfo.message,
          context,
          retryable: errorInfo.isRetryable,
          errorType,
          provider: provider.name,
        });

        // Create API error alert
        setLlmErrorAlert({
          type: 'error',
          title,
          description: errorInfo.message,
          provider: provider.name,
          errorType,
        });
      },
      [provider.name, stop],
    );

    const clearApiErrorAlert = useCallback(() => {
      setLlmErrorAlert(undefined);
    }, []);

    useEffect(() => {
      const textarea = textareaRef.current;

      if (textarea) {
        textarea.style.height = 'auto';

        const scrollHeight = textarea.scrollHeight;

        textarea.style.height = `${Math.min(scrollHeight, TEXTAREA_MAX_HEIGHT)}px`;
        textarea.style.overflowY = scrollHeight > TEXTAREA_MAX_HEIGHT ? 'auto' : 'hidden';
      }
    }, [input, textareaRef]);

    const runAnimation = async () => {
      if (chatStarted) {
        return;
      }

      await Promise.all([
        animate('#examples', { opacity: 0, display: 'none' }, { duration: 0.1 }),
        animate('#intro', { opacity: 0, flex: 1 }, { duration: 0.2, ease: cubicEasingFn }),
      ]);

      chatStore.setKey('started', true);

      setChatStarted(true);
    };

    // Helper function to create message parts array from text and images
    const createMessageParts = (text: string, images: string[] = []): Array<TextUIPart | FileUIPart> => {
      // Create an array of properly typed message parts
      const parts: Array<TextUIPart | FileUIPart> = [
        {
          type: 'text',
          text,
        },
      ];

      // Add image parts if any
      images.forEach((imageData) => {
        // Extract correct MIME type from the data URL
        const mimeType = imageData.split(';')[0].split(':')[1] || 'image/jpeg';

        // Create file part according to AI SDK format
        parts.push({
          type: 'file',
          mimeType,
          data: imageData.replace(/^data:image\/[^;]+;base64,/, ''),
        });
      });

      return parts;
    };

    // Helper function to convert File[] to Attachment[] for AI SDK
    const filesToAttachments = async (files: File[]): Promise<Attachment[] | undefined> => {
      if (files.length === 0) {
        return undefined;
      }

      const attachments = await Promise.all(
        files.map(
          (file) =>
            new Promise<Attachment>((resolve) => {
              const reader = new FileReader();

              reader.onloadend = () => {
                resolve({
                  name: file.name,
                  contentType: file.type,
                  url: reader.result as string,
                });
              };
              reader.readAsDataURL(file);
            }),
        ),
      );

      return attachments;
    };

    const sendMessage = async (_event: React.UIEvent, messageInput?: string) => {
      const messageContent = messageInput || input;

      if (!messageContent?.trim()) {
        return;
      }

      if (isLoading) {
        abort();
        return;
      }

      currentRunIdRef.current = undefined;

      let finalMessageContent = messageContent;

      if (selectedElement) {
        console.log('Selected Element:', selectedElement);

        const elementInfo = `<div class=\"__boltSelectedElement__\" data-element='${JSON.stringify(selectedElement)}'>${JSON.stringify(`${selectedElement.displayText}`)}</div>`;
        finalMessageContent = messageContent + elementInfo;
      }

      runAnimation();

      if (!chatStarted) {
        setFakeLoading(true);

        if (autoSelectTemplate) {
          const storedApiKeys = Cookies.get('apiKeys');
          const latestApiKeys = storedApiKeys ? { ...apiKeys, ...JSON.parse(storedApiKeys) } : apiKeys;

          const { template, title } = await selectStarterTemplate({
            message: finalMessageContent,
            model,
            provider,
            apiKeys: latestApiKeys,
          });

          if (template !== 'blank') {
            const temResp = await getTemplates(template, title).catch((e) => {
              if (e.message.includes('rate limit')) {
                toast.warning('Rate limit exceeded. Skipping starter template\n Continuing with blank template');
              } else {
                toast.warning('Failed to import starter template\n Continuing with blank template');
              }

              return null;
            });

            if (temResp) {
              const userMessageText = `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${finalMessageContent}`;
              const attachments = uploadedFiles.length > 0 ? await filesToAttachments(uploadedFiles) : undefined;
              const timestamp = Date.now();
              const assistantMessageId = `2-${timestamp}`;
              const importedTemplate = importStarterTemplate({
                messageId: assistantMessageId,
                templateImport: temResp,
              });
              const filesForRequest = {
                ...files,
                ...importedTemplate.files,
              };
              const nextMessages: Message[] = [
                {
                  id: `1-${timestamp}`,
                  role: 'user',
                  content: userMessageText,
                  parts: createMessageParts(userMessageText, imageDataList),
                  experimental_attachments: attachments,
                },
                {
                  id: assistantMessageId,
                  role: 'assistant',
                  content: importedTemplate.assistantMessage,
                },
                {
                  id: `3-${timestamp}`,
                  role: 'user',
                  content: `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${importedTemplate.hiddenContext}`,
                  annotations: ['hidden'],
                },
              ];

              setMessages(nextMessages);
              void startTypedChat(nextMessages, { filesOverride: filesForRequest }).catch((streamError) => {
                logger.error('typed SSE v2 chat stream failed', streamError);
                setFakeLoading(false);
              });
              setInput('');
              Cookies.remove(PROMPT_COOKIE_KEY);

              setUploadedFiles([]);
              setImageDataList([]);

              resetEnhancer();

              textareaRef.current?.blur();
              setFakeLoading(false);

              return;
            }
          }
        }

        // If autoSelectTemplate is disabled or template selection failed, proceed with normal message
        const userMessageText = `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${finalMessageContent}`;
        const attachments = uploadedFiles.length > 0 ? await filesToAttachments(uploadedFiles) : undefined;
        const nextMessages: Message[] = [
          {
            id: `${new Date().getTime()}`,
            role: 'user',
            content: userMessageText,
            parts: createMessageParts(userMessageText, imageDataList),
            experimental_attachments: attachments,
          },
        ];

        setMessages(nextMessages);
        void startTypedChat(nextMessages).catch((streamError) => {
          logger.error('typed SSE v2 chat stream failed', streamError);
          setFakeLoading(false);
        });
        setFakeLoading(false);
        setInput('');
        Cookies.remove(PROMPT_COOKIE_KEY);

        setUploadedFiles([]);
        setImageDataList([]);

        resetEnhancer();

        textareaRef.current?.blur();

        return;
      }

      if (error != null) {
        setMessages(messages.slice(0, -1));
      }

      const modifiedFiles = workbenchStore.getModifiedFiles();

      chatStore.setKey('aborted', false);

      if (modifiedFiles !== undefined) {
        const userUpdateArtifact = filesToArtifacts(modifiedFiles, `${Date.now()}`);
        const messageText = `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${userUpdateArtifact}${finalMessageContent}`;

        const attachmentOptions =
          uploadedFiles.length > 0 ? { experimental_attachments: await filesToAttachments(uploadedFiles) } : undefined;

        append(
          {
            role: 'user',
            content: messageText,
            parts: createMessageParts(messageText, imageDataList),
          },
          attachmentOptions,
        );

        workbenchStore.resetAllFileModifications();
      } else {
        const messageText = `[Model: ${model}]\n\n[Provider: ${provider.name}]\n\n${finalMessageContent}`;

        const attachmentOptions =
          uploadedFiles.length > 0 ? { experimental_attachments: await filesToAttachments(uploadedFiles) } : undefined;

        append(
          {
            role: 'user',
            content: messageText,
            parts: createMessageParts(messageText, imageDataList),
          },
          attachmentOptions,
        );
      }

      setInput('');
      Cookies.remove(PROMPT_COOKIE_KEY);

      setUploadedFiles([]);
      setImageDataList([]);

      resetEnhancer();

      textareaRef.current?.blur();
    };

    /**
     * Handles the change event for the textarea and updates the input state.
     * @param event - The change event from the textarea.
     */
    const onTextareaChange = (event: React.ChangeEvent<HTMLTextAreaElement>) => {
      handleInputChange(event);
    };

    /**
     * Debounced function to cache the prompt in cookies.
     * Caches the trimmed value of the textarea input after a delay to optimize performance.
     */
    const debouncedCachePrompt = useCallback(
      debounce((event: React.ChangeEvent<HTMLTextAreaElement>) => {
        const trimmedValue = event.target.value.trim();
        Cookies.set(PROMPT_COOKIE_KEY, trimmedValue, { expires: 30 });
      }, 1000),
      [],
    );

    useEffect(() => {
      const storedApiKeys = Cookies.get('apiKeys');

      if (storedApiKeys) {
        setApiKeys(JSON.parse(storedApiKeys));
      }
    }, []);

    const handleModelChange = (newModel: string) => {
      setModel(newModel);
      Cookies.set('selectedModel', newModel, { expires: 30 });
    };

    const handleProviderChange = (newProvider: ProviderInfo) => {
      setProvider(newProvider);
      Cookies.set('selectedProvider', newProvider.name, { expires: 30 });
    };

    const handleWebSearchResult = useCallback(
      (result: string) => {
        const currentInput = input || '';
        const newInput = currentInput.length > 0 ? `${result}\n\n${currentInput}` : result;

        // Update the input via the same mechanism as handleInputChange
        const syntheticEvent = {
          target: { value: newInput },
        } as React.ChangeEvent<HTMLTextAreaElement>;
        handleInputChange(syntheticEvent);
      },
      [input, handleInputChange],
    );

    return (
      <BaseChat
        ref={animationScope}
        textareaRef={textareaRef}
        input={input}
        showChat={showChat}
        chatStarted={chatStarted}
        isStreaming={isLoading || fakeLoading}
        onStreamingChange={(streaming) => {
          streamingState.set(streaming);
        }}
        enhancingPrompt={enhancingPrompt}
        promptEnhanced={promptEnhanced}
        sendMessage={sendMessage}
        model={model}
        setModel={handleModelChange}
        provider={provider}
        setProvider={handleProviderChange}
        providerList={activeProviders}
        handleInputChange={(e) => {
          onTextareaChange(e);
          debouncedCachePrompt(e);
        }}
        handleStop={abort}
        description={description}
        importChat={importChat}
        exportChat={exportChat}
        messages={messages.map((message, i) => {
          if (message.role === 'user') {
            return message;
          }

          return {
            ...message,
            content: parsedMessages[i] ?? message.content,
          };
        })}
        enhancePrompt={() => {
          const storedApiKeys = Cookies.get('apiKeys');
          const latestApiKeys = storedApiKeys ? { ...apiKeys, ...JSON.parse(storedApiKeys) } : apiKeys;

          return enhancePrompt(
            input,
            (input) => {
              setInput(input);
              scrollTextArea();
            },
            model,
            provider,
            latestApiKeys,
          );
        }}
        uploadedFiles={uploadedFiles}
        setUploadedFiles={setUploadedFiles}
        imageDataList={imageDataList}
        setImageDataList={setImageDataList}
        actionAlert={actionAlert}
        clearAlert={() => workbenchStore.clearAlert()}
        supabaseAlert={supabaseAlert}
        clearSupabaseAlert={() => workbenchStore.clearSupabaseAlert()}
        deployAlert={deployAlert}
        clearDeployAlert={() => workbenchStore.clearDeployAlert()}
        llmErrorAlert={llmErrorAlert}
        clearLlmErrorAlert={clearApiErrorAlert}
        data={undefined}
        append={append}
        agentStepPanel={
          <AgentStepPanel
            state={agentRunViewState}
            open={agentStepPanelOpen}
            onOpenChange={setAgentStepPanelOpen}
          />
        }
        designScheme={designScheme}
        setDesignScheme={setDesignScheme}
        selectedElement={selectedElement}
        setSelectedElement={setSelectedElement}
        addToolResult={addToolResult}
        onWebSearchResult={handleWebSearchResult}
      />
    );
  },
);
