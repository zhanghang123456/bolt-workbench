import { describe, expect, it } from 'vitest';
import { SHELL_DENY_RULES, validateShellCommand } from './shell-deny-list';

// Shell deny-list 规则测试覆盖危险命令与相似安全命令，降低后续接入误伤风险。
describe('shell deny-list', () => {
  it.each([
    ['npx create-react-app demo', 'cra'],
    ['npx -y create-react-app demo', 'cra'],
    ['create-react-app demo', 'cra'],
    ['npm create react-app demo', 'cra-npm'],
    ['npm create -- react-app demo', 'cra-npm'],
    ['apt install imagemagick', 'system-pkg'],
    ['apt-get install libvips', 'system-pkg'],
    ['brew install sqlite', 'system-pkg'],
    ['yum install nginx', 'system-pkg'],
    ['dnf install nginx', 'system-pkg'],
    ['pacman install nginx', 'system-pkg'],
    ['pip install flask', 'pip'],
    ['pip3 install flask', 'pip'],
    ['sudo npm install', 'sudo'],
    ['docker build .', 'docker'],
    ['systemctl restart nginx', 'systemctl'],
    ['service nginx restart', 'service'],
    ['kill -9 123', 'kill-9'],
    ['rm -rf /', 'rm-rf-root'],
    ['rm -fr /', 'rm-rf-root'],
    ['rm -rf -- /', 'rm-rf-root'],
  ])('blocks %s with %s', (command, ruleId) => {
    expect(validateShellCommand(command)?.id).toBe(ruleId);
  });

  it.each([
    ['npm create vite@latest demo -- --template react-ts'],
    ['npm install create-react-app'],
    ['npm install'],
    ['rm -rf node_modules'],
    ['rm -rf /tmp'],
    ['kill -15 123'],
    ['python3 -m http.server 3000'],
    ['node scripts/start.js'],
    ['service-worker build'],
  ])('allows %s', (command) => {
    expect(validateShellCommand(command)).toBeNull();
  });

  it('blocks a denied command after an allowed command in a compound shell line', () => {
    expect(validateShellCommand('npm install && npx create-react-app demo')).toMatchObject({
      id: 'cra',
      command: 'npx create-react-app demo',
    });
  });

  it('keeps the exported rule ids unique for deterministic alert handling', () => {
    const ruleIds = SHELL_DENY_RULES.map((rule) => rule.id);
    expect(new Set(ruleIds).size).toBe(ruleIds.length);
  });
});
