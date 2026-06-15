import { describe, expect, it } from 'vitest';
import { parseBoltChatJsonl } from '~/lib/runtime/bolt-chat-stream';
import { ProjectActionV2Aggregator } from '~/lib/runtime/project-action-event-v2';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';

describe('ProjectActionV2Aggregator', () => {
  it('consumes build fixture project.action.* as ordered file effects', () => {
    const aggregator = new ProjectActionV2Aggregator();
    const effects = parseBoltChatJsonl(readFixture('build.jsonl')).flatMap((event) => aggregator.consume(event));

    expect(effects.map((effect) => effect.kind)).toEqual(['artifactOpen', 'fileOpen', 'fileStream', 'fileStream', 'fileClose']);
    expect(effects[0]).toMatchObject({ kind: 'artifactOpen', runId: 'run-build', artifactId: 'artifact-1' });
    expect(effects[1]).toMatchObject({ kind: 'fileOpen', filePath: 'src/App.tsx' });

    const streams = effects.filter((effect) => effect.kind === 'fileStream') as Array<
      Extract<ProjectActionEffect, { kind: 'fileStream' }>
    >;
    expect(streams.map((stream) => stream.content)).toEqual([
      'export default function App() {',
      "export default function App() { return 'hi'; }",
    ]);

    expect(effects[4]).toMatchObject({
      kind: 'fileClose',
      filePath: 'src/App.tsx',
      content: "export default function App() { return 'hi'; }",
      byteLength: 44,
    });
  });

  it('deduplicates by run/artifact/action/sequence and resets between runs', () => {
    const aggregator = new ProjectActionV2Aggregator();
    const [opened] = parseBoltChatJsonl(readFixture('build.jsonl')).filter(
      (event) => event.event === 'project.action.file.opened',
    );

    expect(aggregator.consume(opened)).toHaveLength(1);
    expect(aggregator.consume(opened)).toHaveLength(0);

    aggregator.reset();

    expect(aggregator.consume(opened)).toHaveLength(1);
  });

  it('keeps later files pending until the active file is complete', () => {
    const aggregator = new ProjectActionV2Aggregator();
    const effects = interleavedFileEvents().flatMap((event) => aggregator.consume(event));

    expect(effects.map((effect) => effect.kind)).toEqual([
      'artifactOpen',
      'fileOpen',
      'fileOpen',
      'fileStream',
      'fileClose',
      'fileStream',
      'fileClose',
    ]);
    expect(effects[1]).toMatchObject({ kind: 'fileOpen', actionId: 'file-a', status: 'running' });
    expect(effects[2]).toMatchObject({ kind: 'fileOpen', actionId: 'file-b', status: 'pending' });
    expect(effects[5]).toMatchObject({ kind: 'fileStream', actionId: 'file-b', content: 'B' });
  });

  it('ignores discuss and unknown-event fixtures without project action effects', () => {
    const aggregator = new ProjectActionV2Aggregator();
    const effects = [
      ...parseBoltChatJsonl(readFixture('discuss.jsonl')),
      ...parseBoltChatJsonl(readFixture('unknown-event.jsonl')),
    ].flatMap((event) => aggregator.consume(event));

    expect(effects).toEqual([]);
  });
});

function readFixture(name: string): string {
  const fs = require('node:fs') as typeof import('node:fs');
  const path = require('node:path') as typeof import('node:path');

  return fs.readFileSync(path.join(process.cwd(), 'app/lib/runtime/__fixtures__/bolt-chat-stream-v2', name), 'utf8');
}

function interleavedFileEvents(): ReturnType<typeof parseBoltChatJsonl> {
  return parseBoltChatJsonl(
    [
      jsonl('project.action.artifact.opened', { actionId: 'artifact-open', sequence: 1, title: 'Create files' }),
      jsonl('project.action.file.opened', { actionId: 'file-a', sequence: 2, normalizedFilePath: 'src/A.ts' }),
      jsonl('project.action.file.opened', { actionId: 'file-b', sequence: 3, normalizedFilePath: 'src/B.ts' }),
      jsonl('project.action.file.delta', { actionId: 'file-b', sequence: 4, delta: 'B' }),
      jsonl('project.action.file.delta', { actionId: 'file-a', sequence: 5, delta: 'A' }),
      jsonl('project.action.file.closed', { actionId: 'file-a', sequence: 6, byteLength: 1 }),
      jsonl('project.action.file.closed', { actionId: 'file-b', sequence: 7, byteLength: 1 }),
    ].join('\n'),
  );
}

function jsonl(event: string, data: Record<string, unknown>): string {
  return JSON.stringify({
    event,
    data: {
      protocolVersion: 2,
      runId: 'run-order',
      artifactId: 'artifact-order',
      ...data,
    },
  });
}
