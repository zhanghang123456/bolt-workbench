import { describe, expect, it } from 'vitest';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ProjectActionAggregator, isProjectActionEvent } from './project-action-event';

const fixtureDir = join(dirname(fileURLToPath(import.meta.url)), '__fixtures__', 'bolt-chat-stream-v2');

describe('projectAction legacy v1 baseline', () => {
  it('consumes projectAction data parts from useChat.data with sequence dedup', () => {
    const aggregator = new ProjectActionAggregator();
    const open = legacyProjectAction(1, 'file.open', { filePath: 'src/App.tsx' });
    const firstDelta = legacyProjectAction(2, 'file.delta', { contentDelta: 'hello' });
    const duplicateDelta = legacyProjectAction(2, 'file.delta', { contentDelta: 'hello' });
    const secondDelta = legacyProjectAction(3, 'file.delta', { contentDelta: ' world' });
    const close = legacyProjectAction(4, 'file.close', { byteLength: 11 });

    expect(isProjectActionEvent(open)).toBe(true);
    expect(aggregator.consume(open)).toEqual([
      { kind: 'fileOpen', runId: 'run-1', artifactId: 'artifact-1', actionId: 'action-1', filePath: 'src/App.tsx' },
    ]);
    expect(aggregator.consume(firstDelta)).toEqual([
      {
        kind: 'fileStream',
        runId: 'run-1',
        artifactId: 'artifact-1',
        actionId: 'action-1',
        filePath: 'src/App.tsx',
        content: 'hello',
      },
    ]);
    expect(aggregator.consume(duplicateDelta)).toEqual([]);
    expect(aggregator.consume(secondDelta)).toEqual([
      {
        kind: 'fileStream',
        runId: 'run-1',
        artifactId: 'artifact-1',
        actionId: 'action-1',
        filePath: 'src/App.tsx',
        content: 'hello world',
      },
    ]);
    expect(aggregator.consume(close)).toEqual([
      {
        kind: 'fileClose',
        runId: 'run-1',
        artifactId: 'artifact-1',
        actionId: 'action-1',
        filePath: 'src/App.tsx',
        content: 'hello world',
        byteLength: 11,
      },
    ]);
  });
});

describe('bolt chat stream v2 fixtures', () => {
  it('keeps JSONL fixture shape parseable and free of legacy prefixes', () => {
    const files = readdirSync(fixtureDir).filter((file) => file.endsWith('.jsonl')).sort();

    expect(files).toEqual(['build.jsonl', 'discuss.jsonl', 'provider-error.jsonl', 'smoke.jsonl', 'unknown-event.jsonl']);

    for (const file of files) {
      const lines = readFileSync(join(fixtureDir, file), 'utf8').trim().split('\n');

      for (const line of lines) {
        expect(line.startsWith('0:')).toBe(false);
        expect(line.startsWith('2:')).toBe(false);
        expect(line.startsWith('8:')).toBe(false);
        expect(line.startsWith('d:')).toBe(false);
        expect(line).not.toContain('apiKey');
        expect(line).not.toContain('argumentsDelta');
        expect(line).not.toContain('reasoning_content');

        const parsed = JSON.parse(line) as { event?: string; data?: { protocolVersion?: number; traceId?: string } };

        expect(parsed.event).toBeTruthy();
        expect(parsed.data?.protocolVersion).toBe(2);
        expect(parsed.data?.traceId).toBeTruthy();
      }
    }
  });

  it('documents discuss fixture without project action events', () => {
    const discuss = readFileSync(join(fixtureDir, 'discuss.jsonl'), 'utf8');

    expect(discuss).toContain('"chatMode":"discuss"');
    expect(discuss).not.toContain('project.action.');
  });
});

function legacyProjectAction(sequence: number, event: string, payload: Record<string, unknown>) {
  return {
    type: 'projectAction',
    version: 1,
    runId: 'run-1',
    artifactId: 'artifact-1',
    actionId: 'action-1',
    sequence,
    event,
    payload,
  };
}
