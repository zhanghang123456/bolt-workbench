import { describe, expect, it, beforeEach } from 'vitest';
import {
  ProjectActionAggregator,
  isProjectActionEvent,
  PROJECT_ACTION_TYPE,
  PROJECT_ACTION_VERSION,
  type ProjectActionEvent,
  type ProjectActionEffect,
} from '~/lib/runtime/project-action-event';
import {
  hasStructuredFileExecuted,
  hasStructuredShellExecuted,
  hasStructuredStartExecuted,
  markStructuredFileExecuted,
  markStructuredShellExecuted,
  markStructuredStartExecuted,
  resetStructuredActionRegistry,
} from '~/lib/runtime/project-action-execution-registry';

/*
 * 本套测试覆盖 useProjectActionEvents 的两个内部纯函数单元：
 *  1. ProjectActionAggregator（事件序列聚合 + sequence 去重 + 防御表现）
 *  2. project-action-execution-registry（跨 hook 执行去重与重置语义）
 *
 * React hook 本身只是「aggregator + workbenchStore」的薄胶水，业务逻辑都在这两部分；
 * 为了跟随 T03 “最小 focused tests”的要求，不在这里 renderHook。
 */

function makeEvent(
  overrides: Partial<ProjectActionEvent> & Pick<ProjectActionEvent, 'event' | 'sequence' | 'payload'>,
): ProjectActionEvent {
  return {
    type: PROJECT_ACTION_TYPE,
    version: PROJECT_ACTION_VERSION,
    runId: 'run-1',
    artifactId: 'artifact-1',
    actionId: 'action-1',
    ...overrides,
  };
}

describe('isProjectActionEvent', () => {
  it('接受最小合法负载', () => {
    expect(
      isProjectActionEvent({
        type: PROJECT_ACTION_TYPE,
        version: PROJECT_ACTION_VERSION,
        runId: 'r',
        artifactId: 'a',
        actionId: 'x',
        sequence: 1,
        event: 'artifact.open',
        payload: {},
      }),
    ).toBe(true);
  });

  it('拒绝 version != 1 或字段缺失', () => {
    expect(isProjectActionEvent(null)).toBe(false);
    expect(isProjectActionEvent({ type: 'projectAction' })).toBe(false);
    expect(
      isProjectActionEvent({
        type: PROJECT_ACTION_TYPE,
        version: 2,
        runId: 'r',
        artifactId: 'a',
        actionId: 'x',
        sequence: 1,
        event: 'artifact.open',
        payload: {},
      }),
    ).toBe(false);
    expect(
      isProjectActionEvent({
        type: PROJECT_ACTION_TYPE,
        version: PROJECT_ACTION_VERSION,
        runId: '',
        artifactId: 'a',
        actionId: 'x',
        sequence: 1,
        event: 'artifact.open',
        payload: {},
      }),
    ).toBe(false);
  });
});

describe('ProjectActionAggregator', () => {
  let aggregator: ProjectActionAggregator;

  beforeEach(() => {
    aggregator = new ProjectActionAggregator();
  });

  it('artifact.open → file.open → delta → close → artifact.close 输出顺序与累计内容', () => {
    const events: ProjectActionEvent[] = [
      makeEvent({ event: 'artifact.open', sequence: 1, payload: { title: 'demo' } }),
      makeEvent({ event: 'file.open', sequence: 2, payload: { filePath: 'app/src/index.ts' } }),
      makeEvent({ event: 'file.delta', sequence: 3, payload: { contentDelta: 'hello ' } }),
      makeEvent({ event: 'file.delta', sequence: 4, payload: { contentDelta: 'world' } }),
      makeEvent({ event: 'file.close', sequence: 5, payload: { byteLength: 11 } }),
      makeEvent({ event: 'artifact.close', sequence: 6, payload: {} }),
    ];

    const effects: ProjectActionEffect[] = events.flatMap((ev) => aggregator.consume(ev));

    expect(effects.map((e) => e.kind)).toEqual([
      'artifactOpen',
      'fileOpen',
      'fileStream',
      'fileStream',
      'fileClose',
      'artifactClose',
    ]);

    const close = effects.find((e) => e.kind === 'fileClose');

    expect(close).toMatchObject({
      kind: 'fileClose',
      filePath: 'app/src/index.ts',
      content: 'hello world',
      byteLength: 11,
    });

    const streams = effects.filter((e) => e.kind === 'fileStream') as Array<
      Extract<ProjectActionEffect, { kind: 'fileStream' }>
    >;

    expect(streams.map((s) => s.content)).toEqual(['hello ', 'hello world']);
  });

  it('重复 sequence 不重复发出 effect', () => {
    const ev = makeEvent({ event: 'file.open', sequence: 1, payload: { filePath: 'a.ts' } });

    expect(aggregator.consume(ev)).toHaveLength(1);
    expect(aggregator.consume(ev)).toHaveLength(0);

    // 另外一个 sequence 但 actionId 不同仍可出 effect（证明是细粒度去重）
    const otherAction = makeEvent({
      event: 'file.open',
      sequence: 1,
      actionId: 'action-2',
      payload: { filePath: 'b.ts' },
    });

    expect(aggregator.consume(otherAction)).toHaveLength(1);
  });

  it('重复 artifact.open / artifact.close 仅发一次 effect', () => {
    const open1 = aggregator.consume(
      makeEvent({ event: 'artifact.open', sequence: 1, payload: { title: 't' } }),
    );

    // 不同 sequence 的重复 artifact.open → 通过 sequence 去重闸门后还要被 artifact 粒度去重拦下
    const open2 = aggregator.consume(
      makeEvent({ event: 'artifact.open', sequence: 7, payload: { title: 't2' } }),
    );

    expect(open1).toHaveLength(1);
    expect(open2).toHaveLength(0);

    const close1 = aggregator.consume(makeEvent({ event: 'artifact.close', sequence: 2, payload: {} }));
    const close2 = aggregator.consume(makeEvent({ event: 'artifact.close', sequence: 8, payload: {} }));

    expect(close1).toHaveLength(1);
    expect(close2).toHaveLength(0);
  });

  it('缺少 filePath / contentDelta / open 前置等异常不抛错', () => {
    expect(() => aggregator.consume(null)).not.toThrow();
    expect(aggregator.consume(null)).toEqual([]);
    expect(aggregator.consume({ wrong: true })).toEqual([]);

    // file.open 没有 filePath
    expect(aggregator.consume(makeEvent({ event: 'file.open', sequence: 1, payload: {} }))).toEqual([]);

    // file.delta 在未 open 的 actionId 上
    expect(
      aggregator.consume(
        makeEvent({
          event: 'file.delta',
          sequence: 2,
          actionId: 'never-opened',
          payload: { contentDelta: 'x' },
        }),
      ),
    ).toEqual([]);

    // file.close 在未 open 的 actionId 上
    expect(
      aggregator.consume(
        makeEvent({ event: 'file.close', sequence: 3, actionId: 'never-opened-2', payload: {} }),
      ),
    ).toEqual([]);
  });

  it('shell.action / start.action 缺省 requiresApproval=true，显式 false 才下放', () => {
    const shellDefault = aggregator.consume(
      makeEvent({ event: 'shell.action', sequence: 1, payload: { command: 'npm i' } }),
    );
    const shellRelaxed = aggregator.consume(
      makeEvent({
        event: 'shell.action',
        sequence: 2,
        actionId: 'a2',
        payload: { command: 'echo ok', requiresApproval: false },
      }),
    );
    const startDefault = aggregator.consume(
      makeEvent({
        event: 'start.action',
        sequence: 3,
        actionId: 'a3',
        payload: { command: 'pnpm dev' },
      }),
    );

    expect(shellDefault[0]).toMatchObject({ kind: 'shellAction', requiresApproval: true });
    expect(shellRelaxed[0]).toMatchObject({ kind: 'shellAction', requiresApproval: false });
    expect(startDefault[0]).toMatchObject({ kind: 'startAction', requiresApproval: true });
  });

  it('action.error 产生 actionError effect，字段缺失时 fallback', () => {
    const e1 = aggregator.consume(
      makeEvent({
        event: 'action.error',
        sequence: 1,
        payload: { code: 'EBUSY', message: 'locked' },
      }),
    );
    const e2 = aggregator.consume(
      makeEvent({ event: 'action.error', sequence: 2, actionId: 'b', payload: {} }),
    );

    expect(e1[0]).toMatchObject({ kind: 'actionError', code: 'EBUSY', message: 'locked' });
    expect(e2[0]).toMatchObject({ kind: 'actionError', code: 'unknown', message: '' });
  });

  it('reset() 后重新接受同一组 sequence', () => {
    const ev = makeEvent({ event: 'file.open', sequence: 1, payload: { filePath: 'a.ts' } });

    expect(aggregator.consume(ev)).toHaveLength(1);
    expect(aggregator.consume(ev)).toHaveLength(0);

    aggregator.reset();

    expect(aggregator.consume(ev)).toHaveLength(1);
  });
});

describe('project-action-execution-registry', () => {
  beforeEach(() => {
    resetStructuredActionRegistry();
  });

  it('mark/has 语义：file / shell / start 互不干扰', () => {
    expect(hasStructuredFileExecuted('a.ts')).toBe(false);
    markStructuredFileExecuted('a.ts');
    expect(hasStructuredFileExecuted('a.ts')).toBe(true);

    expect(hasStructuredShellExecuted('npm i')).toBe(false);
    markStructuredShellExecuted('npm i');
    expect(hasStructuredShellExecuted('npm i')).toBe(true);

    // start 与 shell 走不同命名空间
    expect(hasStructuredStartExecuted('npm i')).toBe(false);
    markStructuredStartExecuted('pnpm dev');
    expect(hasStructuredStartExecuted('pnpm dev')).toBe(true);
    expect(hasStructuredShellExecuted('pnpm dev')).toBe(false);
  });

  it('shell 签名忽略首尾空格，空字符串不被记录', () => {
    markStructuredShellExecuted('   npm test   ');
    expect(hasStructuredShellExecuted('npm test')).toBe(true);

    markStructuredFileExecuted('');
    expect(hasStructuredFileExecuted('')).toBe(false);
  });

  it('resetStructuredActionRegistry() 清零所有类别', () => {
    markStructuredFileExecuted('a.ts');
    markStructuredShellExecuted('npm i');
    markStructuredStartExecuted('pnpm dev');

    resetStructuredActionRegistry();

    expect(hasStructuredFileExecuted('a.ts')).toBe(false);
    expect(hasStructuredShellExecuted('npm i')).toBe(false);
    expect(hasStructuredStartExecuted('pnpm dev')).toBe(false);
  });
});
