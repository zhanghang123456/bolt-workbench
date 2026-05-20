import { afterEach, describe, expect, it, vi } from 'vitest';
import { ActionRunner } from './action-runner';
import { actionRunnerDenyListEnabled } from '~/lib/stores/settings';
import type { ActionAlert } from '~/types/actions';
import type { BoltShell } from '~/utils/shell';

function createShellMock() {
  return {
    ready: vi.fn().mockResolvedValue(undefined),
    terminal: {},
    process: {},
    executeCommand: vi.fn().mockResolvedValue({ exitCode: 0, output: '' }),
  } as unknown as BoltShell & {
    ready: ReturnType<typeof vi.fn>;
    executeCommand: ReturnType<typeof vi.fn>;
  };
}

// 构造最小 ActionRunner 测试夹具，专注验证 shell deny-list 与执行队列状态。
function createRunner(shell = createShellMock()) {
  const alerts: ActionAlert[] = [];
  const getShellTerminal = vi.fn(() => shell);
  const runner = new ActionRunner(Promise.resolve({} as any), getShellTerminal, (alert) => alerts.push(alert));

  return { runner, shell, alerts, getShellTerminal };
}

function shellAction(actionId: string, content: string) {
  return {
    artifactId: 'artifact-1',
    messageId: 'message-1',
    actionId,
    action: {
      type: 'shell' as const,
      content,
    },
  };
}

describe('ActionRunner shell deny-list', () => {
  afterEach(() => {
    actionRunnerDenyListEnabled.set(true);
    vi.restoreAllMocks();
  });

  it.each([
    ['cra', 'npx create-react-app demo'],
    ['cra-npm', 'npm create react-app demo'],
    ['rm-rf-root', 'rm -rf /'],
  ])('fails %s commands before shell execution', async (ruleId, command) => {
    const { runner, shell, alerts, getShellTerminal } = createRunner();
    const action = shellAction(`action-${ruleId}`, command);

    runner.addAction(action);
    await runner.runAction(action);

    expect(getShellTerminal).not.toHaveBeenCalled();
    expect(shell.executeCommand).not.toHaveBeenCalled();
    expect(runner.actions.get()[action.actionId]).toMatchObject({
      status: 'failed',
      error: expect.any(String),
    });
    expect(alerts[0]).toMatchObject({
      type: 'shell-denied',
      title: 'Command blocked',
      content: command,
      command,
      ruleId,
    });
  });

  it('continues the action queue after a denied command', async () => {
    const { runner, shell } = createRunner();
    const denied = shellAction('action-denied', 'npx create-react-app demo');
    const allowed = shellAction('action-allowed', 'npm install');

    runner.addAction(denied);
    await runner.runAction(denied);
    runner.addAction(allowed);
    await runner.runAction(allowed);

    expect(runner.actions.get()[denied.actionId].status).toBe('failed');
    expect(runner.actions.get()[allowed.actionId].status).toBe('complete');
    expect(shell.executeCommand).toHaveBeenCalledWith(expect.any(String), 'npm install', expect.any(Function));
  });

  it('passes denied commands through when the feature flag is disabled', async () => {
    actionRunnerDenyListEnabled.set(false);

    const { runner, shell, alerts } = createRunner();
    const action = shellAction('action-flag-off', 'npx create-react-app demo');

    runner.addAction(action);
    await runner.runAction(action);

    expect(alerts).toEqual([]);
    expect(runner.actions.get()[action.actionId].status).toBe('complete');
    expect(shell.executeCommand).toHaveBeenCalledWith(
      expect.any(String),
      'npx create-react-app demo',
      expect.any(Function),
    );
  });
});
