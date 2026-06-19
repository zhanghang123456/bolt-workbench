import { useStore } from '@nanostores/react';
import type { Message } from 'ai';
import { useAnimate } from 'framer-motion';
import { memo, useCallback, useEffect, useRef, useState } from 'react';
import { toast } from 'react-toastify';
import { usePromptEnhancer, useShortcuts } from '~/lib/hooks';
import { useBoltChatStream } from '~/lib/hooks/useBoltChatStream';
import { description, useChatHistory } from '~/lib/persistence';
import { importStarterTemplate } from '~/lib/runtime/starter-template-importer';
import {
  applyExecutionEventToAgentRunViewState,
  applyToolErrorToAgentRunViewState,
  applyToolProgressToAgentRunViewState,
  applyToolResultToAgentRunViewState,
  createInitialAgentRunViewState,
  reduceAgentRunViewState,
  type AgentRunViewState,
} from '~/lib/runtime/react-step-state';
import { saveAllFilesWithChecks } from '~/lib/runtime/tool-rpc/unsaved-file-auto-saver';
import { ToolRpcClient } from '~/lib/runtime/tool-rpc/tool-rpc-client';
import { WebContainerExecutor } from '~/lib/runtime/tool-rpc/webcontainer-executor';
import type {
  ToolRpcClientLifecycleEvent,
  ToolRpcErrorEnvelope,
  ToolRpcFinalEnvelope,
  ToolRpcProgressNotification,
} from '~/lib/runtime/tool-rpc/protocol';
import { AutoSaveError } from '~/lib/runtime/tool-rpc/types';
import { chatStore } from '~/lib/stores/chat';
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
import type { LlmErrorAlertType } from '~/types/actions';
import { AgentStepPanel } from './agent-step-panel/AgentStepPanel';
import { buildChatRequestPayload, buildUserMessageContent } from './chatRequest';
import {
  installToolResultTraceGlobal,
  traceExecutionEvent,
  traceSseEvent,
  traceToolRpcError,
  traceToolRpcLifecycle,
  traceToolRpcProgress,
  traceToolRpcResult,
} from '~/lib/runtime/tool-result-trace';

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

function describeToolRpcLifecycleError(error: Event | Error): string {
  if (error instanceof Error) {
    return error.message;
  }

  return error.type || 'unknown_event';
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
    const [designScheme, setDesignScheme] = useState<DesignScheme>(defaultDesignScheme);
    const actionAlert = useStore(workbenchStore.alert);
    const deployAlert = useStore(workbenchStore.deployAlert);
    const supabaseConn = useStore(supabaseConnection);
    const selectedProject = supabaseConn.stats?.projects?.find(
      (project) => project.id === supabaseConn.selectedProjectId,
    );
    const supabaseAlert = useStore(workbenchStore.supabaseAlert);
    const { activeProviders, autoSelectTemplate } = useSettings();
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
    const [selectedElement, setSelectedElement] = useState<ElementInfo | null>(null);
    const currentRunIdRef = useRef<string | undefined>(undefined);
    const cancelledRunIdsRef = useRef<Set<string>>(new Set());
    const toolRpcClientRef = useRef<ToolRpcClient | null>(null);
    const toolRpcExecutorRef = useRef<WebContainerExecutor | null>(null);
    const toolRpcPendingRunIdRef = useRef<string | undefined>(undefined);
    const toolRpcUrlPromiseRef = useRef<Promise<string> | null>(null);
    const [agentRunViewState, setAgentRunViewState] = useState<AgentRunViewState>(() => createInitialAgentRunViewState());
    const [agentStepPanelOpen, setAgentStepPanelOpen] = useState(false);

    const [messages, setMessagesState] = useState<Message[]>(initialMessages);
    const messagesRef = useRef<Message[]>(initialMessages);
    const [input, setInput] = useState(() => Cookies.get(PROMPT_COOKIE_KEY) || '');
    const ensureToolRpcExecutor = useCallback(() => {
      if (toolRpcExecutorRef.current == null) {
        toolRpcExecutorRef.current = new WebContainerExecutor();
      }

      return toolRpcExecutorRef.current;
    }, []);
    const handleToolProgress = useCallback((notification: ToolRpcProgressNotification) => {
      traceToolRpcProgress({
        runId: notification.params.runId,
        stepIndex: notification.params.stepIndex,
        commandId: notification.params.commandId,
        toolCallId: notification.params.toolCallId,
        toolName: notification.params.toolName,
        stream: notification.params.stream,
        sequence: notification.params.sequence,
        delta: notification.params.delta,
      });
      setAgentRunViewState((current) => applyToolProgressToAgentRunViewState(current, notification));
    }, []);

    const handleToolFinal = useCallback((envelope: ToolRpcFinalEnvelope) => {
      if ('result' in envelope) {
        traceToolRpcResult({
          runId: envelope.result.runId,
          stepIndex: envelope.result.stepIndex,
          commandId: envelope.result.commandId,
          toolCallId: envelope.result.toolCallId,
          toolName: envelope.result.toolName,
          status: envelope.result.status,
          summary: envelope.result.summary,
        });
        setAgentRunViewState((current) => applyToolResultToAgentRunViewState(current, envelope));
      } else {
        const errorEnvelope = envelope as ToolRpcErrorEnvelope;
        const data = errorEnvelope.error.data;

        if (data?.commandId && data.runId && typeof data.stepIndex === 'number' && data.toolCallId && data.toolName) {
          traceToolRpcError({
            runId: data.runId,
            stepIndex: data.stepIndex,
            commandId: data.commandId,
            toolCallId: data.toolCallId,
            toolName: data.toolName,
            errorCode: data.errorCode,
            message: errorEnvelope.error.message,
          });
        }

        setAgentRunViewState((current) => applyToolErrorToAgentRunViewState(current, errorEnvelope));
      }
    }, []);

    const handleToolRpcLifecycle = useCallback((event: ToolRpcClientLifecycleEvent) => {
      const message = event.type === 'error' ? describeToolRpcLifecycleError(event.error) : undefined;

      traceToolRpcLifecycle({
        runId: event.runId,
        type: event.type,
        attempt: 'attempt' in event ? event.attempt : undefined,
        reason: 'reason' in event ? event.reason : undefined,
        message,
      });

      if (event.type === 'error') {
        logger.error('Tool RPC lifecycle error', { runId: event.runId, message });
        return;
      }

      logger.debug('Tool RPC lifecycle', {
        runId: event.runId,
        type: event.type,
        attempt: 'attempt' in event ? event.attempt : undefined,
        reason: 'reason' in event ? event.reason : undefined,
      });
    }, []);

    const resolveToolRpcUrl = useCallback(() => {
      if (toolRpcUrlPromiseRef.current) {
        return toolRpcUrlPromiseRef.current;
      }

      toolRpcUrlPromiseRef.current = fetch('/api/chat/tool-rpc/config')
        .then(async (response) => {
          if (!response.ok) {
            throw new Error(`Failed to resolve Tool RPC URL: HTTP ${response.status}`);
          }

          const data = (await response.json()) as { toolRpcUrl?: string };
          if (!data.toolRpcUrl) {
            throw new Error('Tool RPC URL is missing from config response');
          }

          return data.toolRpcUrl;
        })
        .catch((error) => {
          toolRpcUrlPromiseRef.current = null;
          throw error;
        });

      return toolRpcUrlPromiseRef.current;
    }, []);

    const connectToolRpc = useCallback(
      async (runId: string) => {
        if (!runId) {
          return;
        }

        const currentClient = toolRpcClientRef.current;
        if (toolRpcPendingRunIdRef.current === runId || currentClient?.isActiveForRun(runId)) {
          logger.debug('Skipping duplicate Tool RPC connect for active run', {
            runId,
            state: currentClient?.getConnectionState() ?? 'pending',
          });
          return;
        }

        if (currentClient && currentClient.getRunId() === runId) {
          logger.debug('Retrying Tool RPC connect for run after inactive state', {
            runId,
            state: currentClient.getConnectionState(),
          });
        }

        toolRpcPendingRunIdRef.current = runId;
        try {
          const url = await resolveToolRpcUrl();

          currentClient?.disconnect();
          const client = new ToolRpcClient({
            executor: ensureToolRpcExecutor(),
            url,
            onLifecycleEvent: handleToolRpcLifecycle,
            onProgress: handleToolProgress,
            onFinal: handleToolFinal,
          });
          toolRpcClientRef.current = client;
          client.connect(runId);
        } finally {
          if (toolRpcPendingRunIdRef.current === runId) {
            toolRpcPendingRunIdRef.current = undefined;
          }
        }
      },
      [ensureToolRpcExecutor, handleToolFinal, handleToolProgress, handleToolRpcLifecycle, resolveToolRpcUrl],
    );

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
        traceSseEvent(event);
        const runStartedRunId =
          event.event === 'run.started' && typeof event.data.runId === 'string' ? event.data.runId : undefined;
        if (runStartedRunId && currentRunIdRef.current !== runStartedRunId) {
          currentRunIdRef.current = runStartedRunId;
          void connectToolRpc(runStartedRunId);
        }
        setAgentRunViewState((current) => {
          const next = reduceAgentRunViewState(current, event);
          if (next.autoExpanded) {
            setAgentStepPanelOpen(true);
          }
          return next;
        });
      },
      onReset: () => {
        toolRpcClientRef.current?.disconnect();
        toolRpcPendingRunIdRef.current = undefined;
        currentRunIdRef.current = undefined;
        setAgentRunViewState(createInitialAgentRunViewState());
        setAgentStepPanelOpen(false);
      },
    });
    const streamAssistantMessageIdsRef = useRef<Set<string>>(new Set());

    useEffect(() => {
      installToolResultTraceGlobal();
      void resolveToolRpcUrl().catch((error) => {
        logger.error('Failed to preload Tool RPC URL', error);
      });
    }, [resolveToolRpcUrl]);

    useEffect(() => {
      messagesRef.current = messages;
    }, [messages]);

    useEffect(() => {
      if (streamAssistantMessages.length === 0) {
        // 新一轮 stream 开始时重置临时 assistant 消息 id 集合。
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

    const buildChatRequestBody = useCallback(
      (nextMessages: Message[]) =>
        buildChatRequestPayload({
          messages: nextMessages,
          model,
          providerName: provider.name,
          designScheme,
          supabase: {
            isConnected: !!supabaseConn.isConnected,
            hasSelectedProject: !!selectedProject,
            credentials: {
              supabaseUrl: supabaseConn?.credentials?.supabaseUrl,
              anonKey: supabaseConn?.credentials?.anonKey,
            },
          },
        }),
      [
        designScheme,
        supabaseConn,
        selectedProject,
        model,
        provider.name,
      ],
    );

    const startTypedChat = useCallback(
      async (nextMessages: Message[]) => {
        setLlmErrorAlert(undefined);
        await startBoltChatStream({ body: buildChatRequestBody(nextMessages) });
        logger.debug('Finished typed SSE v2 streaming');
      },
      [buildChatRequestBody, startBoltChatStream],
    );

    const ensureRunReady = useCallback(async () => {
      try {
        await saveAllFilesWithChecks({ reason: 'before-run' });
        return true;
      } catch (saveError) {
        if (saveError instanceof AutoSaveError) {
          workbenchStore.actionAlert.set({
            type: 'error',
            title: 'Auto Save Failed',
            description: 'Unable to save files before starting the agent run.',
            content: `reason=${saveError.details.reason}\nfailedFiles=${(saveError.details.failedFiles ?? []).join(', ')}`,
          });
          setFakeLoading(false);
          return false;
        }

        throw saveError;
      }
    }, []);

    const startChatRun = useCallback(
      async (nextMessages: Message[]) => {
        const ready = await ensureRunReady();
        if (!ready) {
          return false;
        }
        await startTypedChat(nextMessages);
        return true;
      },
      [ensureRunReady, startTypedChat],
    );

    const setMessages = useCallback((next: Message[] | ((current: Message[]) => Message[])) => {
      setMessagesState((current) => {
        const resolved = typeof next === 'function' ? next(current) : next;
        messagesRef.current = resolved;
        return resolved;
      });
    }, []);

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
        void startChatRun(nextMessages).catch((streamError) => {
          logger.error('typed SSE v2 chat stream failed', streamError);
          setFakeLoading(false);
        });
      },
      [setMessages, startChatRun],
    );
    useEffect(() => {
      const prompt = searchParams.get('prompt');

      // console.log(prompt, searchParams, model, provider);

      if (prompt) {
        setSearchParams({});
        void (async () => {
          const ready = await ensureRunReady();
          if (!ready) {
            return;
          }
          runAnimation();
          append({
            role: 'user',
            content: buildUserMessageContent(prompt),
          });
        })();
      }
    }, [append, ensureRunReady, model, provider, searchParams, setSearchParams]);

    const { enhancingPrompt, promptEnhanced, enhancePrompt, resetEnhancer } = usePromptEnhancer();

    useEffect(() => {
      if (currentStreamRunId) {
        currentRunIdRef.current = currentStreamRunId;
        void connectToolRpc(currentStreamRunId);
      }
    }, [connectToolRpc, currentStreamRunId]);

    useEffect(() => {
      return () => {
        toolRpcClientRef.current?.disconnect();
        toolRpcPendingRunIdRef.current = undefined;
      };
    }, []);

    useEffect(() => {
      const unsubscribe = workbenchStore.subscribeExecution((event) => {
        traceExecutionEvent(event);
        setAgentRunViewState((current) => applyExecutionEventToAgentRunViewState(current, event));
      });

      return unsubscribe;
    }, []);

    useEffect(() => {
      if (!error) {
        return;
      }

      setLlmErrorAlert({
        type: 'error',
        title: 'Request Failed',
        description: error.message,
        provider: provider.name,
        errorType: error.retryable === false ? 'unknown' : 'network',
      });
    }, [error, provider.name]);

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

      const ready = await ensureRunReady();
      if (!ready) {
        return;
      }

      runAnimation();

      if (!chatStarted) {
        setFakeLoading(true);

        if (autoSelectTemplate) {
          const { template, title } = await selectStarterTemplate({
            message: finalMessageContent,
            model,
            provider,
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
              const userMessageText = buildUserMessageContent(finalMessageContent);
              const attachments = uploadedFiles.length > 0 ? await filesToAttachments(uploadedFiles) : undefined;
              const timestamp = Date.now();
              const assistantMessageId = `2-${timestamp}`;
              const importedTemplate = importStarterTemplate({
                messageId: assistantMessageId,
                templateImport: temResp,
              });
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
                  content: importedTemplate.hiddenContext,
                  annotations: ['hidden'],
                },
              ];

              setMessages(nextMessages);
              void startTypedChat(nextMessages).catch((streamError) => {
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
        const userMessageText = buildUserMessageContent(finalMessageContent);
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
        const messageText = buildUserMessageContent(finalMessageContent, userUpdateArtifact);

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
        const messageText = buildUserMessageContent(finalMessageContent);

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
        messages={messages}
        enhancePrompt={() =>
          enhancePrompt(input, (input) => {
            setInput(input);
            scrollTextArea();
          }, model, provider)
        }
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
