import { afterEach, describe, expect, it, vi } from 'vitest';
import { ActionRunner } from './action-runner';
import { actionRunnerDenyListEnabled } from '~/lib/stores/settings';
import type { ActionAlert } from '~/types/actions';
import type { BoltShell } from '~/utils/shell';

const PROJECT_ROOT_PREFIX = 'cd /home/project && ';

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

function createFileRunner() {
  const webcontainer = {
    workdir: '/home/project',
    fs: {
      mkdir: vi.fn().mockResolvedValue(undefined),
      writeFile: vi.fn().mockResolvedValue(undefined),
    },
  };
  const runner = new ActionRunner(Promise.resolve(webcontainer as any), vi.fn(() => createShellMock()));

  return { runner, webcontainer };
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

function startAction(actionId: string, content: string) {
  return {
    artifactId: 'artifact-1',
    messageId: 'message-1',
    actionId,
    action: {
      type: 'start' as const,
      content,
    },
  };
}

function fileAction(actionId: string, filePath: string, content: string) {
  return {
    artifactId: 'artifact-1',
    messageId: 'message-1',
    actionId,
    action: {
      type: 'file' as const,
      filePath,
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
    expect(shell.executeCommand).toHaveBeenCalledWith(
      expect.any(String),
      `${PROJECT_ROOT_PREFIX}npm install`,
      expect.any(Function),
    );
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
      `${PROJECT_ROOT_PREFIX}npx create-react-app demo`,
      expect.any(Function),
    );
  });
});

describe('ActionRunner execution root normalization', () => {
  afterEach(() => {
    actionRunnerDenyListEnabled.set(true);
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('wraps shell actions in the default project root before execution', async () => {
    const { runner, shell } = createRunner();
    const action = shellAction('action-shell-root', 'pwd');

    runner.addAction(action);
    await runner.runAction(action);

    expect(shell.executeCommand).toHaveBeenCalledWith(
      expect.any(String),
      `${PROJECT_ROOT_PREFIX}pwd`,
      expect.any(Function),
    );
  });

  it('wraps start actions in the default project root before execution', async () => {
    vi.useFakeTimers();

    const { runner, shell } = createRunner();
    const action = startAction('action-start-root', 'npm run dev');

    runner.addAction(action);
    const runPromise = runner.runAction(action);

    await vi.advanceTimersByTimeAsync(2000);
    await runPromise;

    expect(shell.executeCommand).toHaveBeenCalledWith(
      expect.any(String),
      `${PROJECT_ROOT_PREFIX}npm run dev`,
      expect.any(Function),
    );
  });

  it('does not create /project when validating shell cd commands', async () => {
    const webcontainer = {
      workdir: '/home/project',
      fs: {
        readdir: vi.fn().mockRejectedValue(new Error('missing')),
        readFile: vi.fn().mockRejectedValue(new Error('missing')),
      },
    };
    const shell = createShellMock();
    const runner = new ActionRunner(Promise.resolve(webcontainer as any), vi.fn(() => shell));
    const action = shellAction('action-project-cd', 'cd /project');

    runner.addAction(action);
    await runner.runAction(action);

    expect(webcontainer.fs.readdir).not.toHaveBeenCalled();
    expect(shell.executeCommand).toHaveBeenCalledWith(
      expect.any(String),
      `${PROJECT_ROOT_PREFIX}cd /project`,
      expect.any(Function),
    );
  });
});

describe('ActionRunner file status sequencing', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('keeps unreached files pending and advances running -> complete serially', async () => {
    const { runner } = createFileRunner();
    const first = fileAction('file-a', '/home/project/src/A.ts', 'A');
    const second = fileAction('file-b', '/home/project/src/B.ts', 'B');

    runner.addAction(first);
    runner.addAction(second);

    expect(runner.actions.get()[first.actionId].status).toBe('pending');
    expect(runner.actions.get()[second.actionId].status).toBe('pending');

    await runner.runAction(first, true);

    expect(runner.actions.get()[first.actionId].status).toBe('running');
    expect(runner.actions.get()[second.actionId].status).toBe('pending');

    await runner.runAction(first);

    expect(runner.actions.get()[first.actionId].status).toBe('complete');
    expect(runner.actions.get()[second.actionId].status).toBe('pending');

    await runner.runAction(second, true);

    expect(runner.actions.get()[second.actionId].status).toBe('running');

    await runner.runAction(second);

    expect(runner.actions.get()[second.actionId].status).toBe('complete');
  });

  it('marks pending and running actions failed when a chat run fails', async () => {
    const { runner } = createFileRunner();
    const running = fileAction('file-running', '/home/project/src/A.ts', 'A');
    const pending = fileAction('file-pending', '/home/project/src/B.ts', 'B');

    runner.addAction(running);
    runner.addAction(pending);
    await runner.runAction(running, true);

    runner.failIncompleteActions('Provider stream failed');

    expect(runner.actions.get()[running.actionId]).toMatchObject({
      status: 'failed',
      error: 'Provider stream failed',
      executed: true,
    });
    expect(runner.actions.get()[pending.actionId]).toMatchObject({
      status: 'failed',
      error: 'Provider stream failed',
      executed: true,
    });

    await runner.runAction(running);

    expect(runner.actions.get()[running.actionId].status).toBe('failed');
  });

  it('keeps completed file actions complete when a later run failure is received', async () => {
    const { runner } = createFileRunner();
    const completed = fileAction('file-complete', '/home/project/src/A.ts', 'A');

    runner.addAction(completed);
    await runner.runAction(completed, true);
    await runner.runAction(completed);

    runner.failIncompleteActions('Provider stream failed');

    expect(runner.actions.get()[completed.actionId].status).toBe('complete');
  });
});
