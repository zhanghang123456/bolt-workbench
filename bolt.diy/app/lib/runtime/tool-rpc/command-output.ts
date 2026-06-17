const OUTPUT_LIMIT = 8 * 1024;

export interface CommandOutputSnapshot {
  text?: string;
  truncated: boolean;
}

export function createCommandOutputTail(output: string | undefined): CommandOutputSnapshot {
  const safeOutput = output ?? '';

  if (safeOutput.length <= OUTPUT_LIMIT) {
    return {
      text: safeOutput || undefined,
      truncated: false,
    };
  }

  return {
    text: safeOutput.slice(-OUTPUT_LIMIT),
    truncated: true,
  };
}

export function appendCommandDelta(previous: string | undefined, nextFullOutput: string | undefined): string | undefined {
  const previousText = previous ?? '';
  const nextText = nextFullOutput ?? '';

  if (nextText.length <= previousText.length) {
    return undefined;
  }

  return nextText.slice(previousText.length) || undefined;
}
