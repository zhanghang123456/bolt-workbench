import { useState } from 'react';
import type { ProviderInfo } from '~/types/model';
import { createScopedLogger } from '~/utils/logger';

const logger = createScopedLogger('usePromptEnhancement');

export function usePromptEnhancer() {
  const [enhancingPrompt, setEnhancingPrompt] = useState(false);
  const [promptEnhanced, setPromptEnhanced] = useState(false);

  const resetEnhancer = () => {
    setEnhancingPrompt(false);
    setPromptEnhanced(false);
  };

  const enhancePrompt = async (
    input: string,
    setInput: (value: string) => void,
    model: string,
    provider: ProviderInfo,
    apiKeys?: Record<string, string>,
  ) => {
    setEnhancingPrompt(true);
    setPromptEnhanced(false);

    const originalInput = input;
    const requestBody: any = {
      message: input,
      model,
      provider,
    };

    if (apiKeys && Object.keys(apiKeys).length > 0) {
      requestBody.apiKeys = apiKeys;
    }

    try {
      const response = await fetch('/api/enhancer', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(requestBody),
      });

      if (!response.ok) {
        const errorText = await response.text().catch(() => '');
        throw new Error(errorText || `Prompt enhancement failed with status ${response.status}`);
      }

      const reader = response.body?.getReader();

      if (!reader) {
        throw new Error('Prompt enhancement response body is empty');
      }

      await readEnhancedPromptStream(reader, originalInput, setInput);
    } catch (error) {
      logger.error(error);
      setInput(originalInput);
      throw error;
    } finally {
      setEnhancingPrompt(false);
      setPromptEnhanced(true);
    }
  };

  return { enhancingPrompt, promptEnhanced, enhancePrompt, resetEnhancer };
}

async function readEnhancedPromptStream(
  reader: ReadableStreamDefaultReader<Uint8Array>,
  originalInput: string,
  setInput: (value: string) => void,
) {
  const decoder = new TextDecoder();
  let enhancedInput = '';

  setInput('');

  try {
    while (true) {
      const { value, done } = await reader.read();

      if (done) {
        break;
      }

      enhancedInput += decoder.decode(value, { stream: true });
      logger.trace('Set input', enhancedInput);
      setInput(enhancedInput);
    }

    enhancedInput += decoder.decode();
    setInput(enhancedInput);
  } catch (error) {
    setInput(originalInput);
    throw error;
  }
}
