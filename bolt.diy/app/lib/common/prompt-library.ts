import { getSystemPrompt } from './prompts/prompts';
import optimized from './prompts/optimized';
import { getFineTunedPrompt } from './prompts/new-prompt';
import type { DesignScheme } from '~/types/design-scheme';

export interface PromptOptions {
  cwd: string;
  allowedHtmlElements: string[];
  modificationTagName: string;
  designScheme?: DesignScheme;
  supabase?: {
    isConnected: boolean;
    hasSelectedProject: boolean;
    credentials?: {
      anonKey?: string;
      supabaseUrl?: string;
    };
  };
}

export interface ChatPromptOption {
  id: string;
  label: string;
  description: string;
  templateKey: string;
  isDefault: boolean;
}

export class PromptLibrary {
  static fallbackChatOptions: ChatPromptOption[] = [
    {
      id: 'default',
      label: 'Default Backend Prompt',
      description: 'Backend-managed Bolt artifact prompt for normal build mode.',
      templateKey: 'chat.main.system',
      isDefault: true,
    },
    {
      id: 'original',
      label: 'Original Compatibility Prompt',
      description: 'Backend profile that favors legacy Bolt behavior and explicit project artifacts.',
      templateKey: 'chat.main.system.original',
      isDefault: false,
    },
    {
      id: 'optimized',
      label: 'Optimized Backend Prompt',
      description: 'Backend profile that keeps prose compact while preserving artifact strictness.',
      templateKey: 'chat.main.system.optimized',
      isDefault: false,
    },
  ];

  static library: Record<
    string,
    {
      label: string;
      description: string;
      get: (options: PromptOptions) => string;
    }
  > = {
    default: {
      label: 'Default Prompt',
      description: 'An fine tuned prompt for better results and less token usage',
      get: (options) => getFineTunedPrompt(options.cwd, options.supabase, options.designScheme),
    },
    original: {
      label: 'Old Default Prompt',
      description: 'The OG battle tested default system Prompt',
      get: (options) => getSystemPrompt(options.cwd, options.supabase, options.designScheme),
    },
    optimized: {
      label: 'Optimized Prompt (experimental)',
      description: 'An Experimental version of the prompt for lower token usage',
      get: (options) => optimized(options),
    },
  };
  static getList() {
    return this.fallbackChatOptions;
  }

  static getFallbackChatOptions() {
    return this.fallbackChatOptions;
  }

  /*
   * Legacy server-side routes can still use local prompt text as a service fallback.
   * The normal /api/chat path is a thin proxy and only sends promptId to the backend.
   */
  static getPropmtFromLibrary(promptId: string, options: PromptOptions) {
    const prompt = this.library[promptId];

    if (!prompt) {
      throw 'Prompt Now Found';
    }

    return this.library[promptId]?.get(options);
  }
}
