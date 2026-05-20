/*
 * Shell deny-list 规则集中维护 WebContainer 不支持或高风险命令。
 * 本模块只做确定性命令识别，不触发 ActionRunner 执行流程。
 */
export interface ShellDenyRule {
  id: string;
  pattern: RegExp;
  reason: string;
}

export interface ShellDenyMatch extends ShellDenyRule {
  command: string;
}

export const SHELL_DENY_RULES: ShellDenyRule[] = [
  {
    id: 'cra',
    pattern: /^(?:npx(?:\s+(?:-[^\s]+|--[^\s]*))*\s+)?create-react-app\b/i,
    reason: 'Create React App is deprecated and cannot run in WebContainer. Use Vite (`npm create vite@latest`).',
  },
  {
    id: 'cra-npm',
    pattern: /^npm\s+create(?:\s+(?:-[^\s]+|--[^\s]*))*\s+react-app\b/i,
    reason: 'Create React App is deprecated and cannot run in WebContainer. Use Vite.',
  },
  {
    id: 'system-pkg',
    pattern: /^(?:apt|apt-get|brew|yum|dnf|pacman)\s+install\b/i,
    reason: 'WebContainer does not provide system package managers.',
  },
  {
    id: 'pip',
    pattern: /^pip3?\s+install\b/i,
    reason: 'pip is not available in WebContainer; only the Python standard library works.',
  },
  {
    id: 'sudo',
    pattern: /^sudo\b/i,
    reason: 'sudo is not available in WebContainer.',
  },
  {
    id: 'docker',
    pattern: /^docker\b/i,
    reason: 'Docker is not available in WebContainer.',
  },
  {
    id: 'systemctl',
    pattern: /^systemctl\b/i,
    reason: 'systemd is not available in WebContainer.',
  },
  {
    id: 'service',
    pattern: /^service\s+\w+\s+(?:start|stop|restart)\b/i,
    reason: 'Linux service manager is not available in WebContainer.',
  },
  {
    id: 'kill-9',
    pattern: /^kill\s+-9\b/i,
    reason: 'kill -9 risks corrupting the WebContainer process tree.',
  },
  {
    id: 'rm-rf-root',
    pattern: /^rm\b(?=.*(?:^|\s)-[-a-z]*r)(?=.*(?:^|\s)-[-a-z]*f).*?(?:\s+--)?\s+\/(?:\s|$)/i,
    reason: 'rm -rf on root is destructive and disallowed.',
  },
];

// 将复合 shell 命令拆为可独立匹配的片段，避免第二段危险命令漏检。
export function splitShellCommand(command: string): string[] {
  return command
    .split(/\r?\n|&&|\|\||;/)
    .map((segment) => segment.trim())
    .filter(Boolean);
}

// 返回首个命中的拒绝规则；未命中时返回 null，便于后续 ActionRunner 直接复用。
export function validateShellCommand(
  command: string,
  rules: ShellDenyRule[] = SHELL_DENY_RULES,
): ShellDenyMatch | null {
  for (const segment of splitShellCommand(command)) {
    const matchedRule = rules.find((rule) => rule.pattern.test(segment));

    if (matchedRule) {
      return { ...matchedRule, command: segment };
    }
  }

  return null;
}
