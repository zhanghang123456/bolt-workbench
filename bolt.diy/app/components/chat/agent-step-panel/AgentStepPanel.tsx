import * as Collapsible from '@radix-ui/react-collapsible';
import { memo } from 'react';
import type { AgentRunViewState } from '~/lib/runtime/react-step-state';
import { classNames } from '~/utils/classNames';

interface AgentStepPanelProps {
  state: AgentRunViewState;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/**
 * 聊天区过程面板只展示阶段态和步骤明细，不承担 project.action 执行事实消费。
 */
export const AgentStepPanel = memo(({ state, open, onOpenChange }: AgentStepPanelProps) => {
  if (state.steps.length === 0) {
    return null;
  }

  return (
    <Collapsible.Root open={open} onOpenChange={onOpenChange} className="mb-3 rounded-xl border border-bolt-elements-borderColor">
      <Collapsible.Trigger className="flex w-full items-center justify-between px-4 py-3 text-left">
        <div>
          <div className="text-sm font-medium text-bolt-elements-textPrimary">{state.statusLabel}</div>
          <div className="text-xs text-bolt-elements-textSecondary">展开查看本轮执行过程</div>
        </div>
        <div className={classNames('text-lg text-bolt-elements-textSecondary', open ? 'i-ph:caret-up' : 'i-ph:caret-down')} />
      </Collapsible.Trigger>
      <Collapsible.Content className="border-t border-bolt-elements-borderColor px-4 py-3">
        <div className="space-y-3">
          {state.steps.map((step) => (
            <section key={step.stepIndex} className="rounded-lg bg-bolt-elements-background-depth-2 px-3 py-3">
              <div className="mb-2 flex items-center justify-between">
                <div className="text-sm font-medium text-bolt-elements-textPrimary">步骤 {step.stepIndex}</div>
                <div className="text-xs text-bolt-elements-textSecondary">{renderStepLabel(step.stepStatus)}</div>
              </div>
              {step.assistantDecision ? (
                <div className="mb-2 whitespace-pre-wrap text-sm text-bolt-elements-textPrimary">{step.assistantDecision}</div>
              ) : null}
              {step.tools.length > 0 ? (
                <div className="space-y-2">
                  {step.tools.map((tool) => (
                    <div key={tool.actionId} className="rounded-md border border-bolt-elements-borderColor bg-bolt-elements-background-depth-1 px-3 py-2">
                      <div className="flex items-center justify-between gap-3">
                        <div className="text-sm text-bolt-elements-textPrimary">{tool.toolName ?? tool.actionId}</div>
                        <div className={classNames('text-xs', tool.status === 'failed' ? 'text-bolt-elements-icon-error' : 'text-bolt-elements-textSecondary')}>
                          {renderToolLabel(tool.status)}
                        </div>
                      </div>
                      {tool.summary ? <div className="mt-1 text-xs text-bolt-elements-textSecondary">{tool.summary}</div> : null}
                      {tool.error ? <div className="mt-1 text-xs text-bolt-elements-icon-error">{tool.error}</div> : null}
                    </div>
                  ))}
                </div>
              ) : null}
            </section>
          ))}
        </div>
      </Collapsible.Content>
    </Collapsible.Root>
  );
});

function renderStepLabel(status: AgentRunViewState['steps'][number]['stepStatus']): string {
  switch (status) {
    case 'CREATED':
      return '规划中';
    case 'WAITING_FOR_OBSERVATION':
      return '等待执行结果';
    case 'FAILED':
      return '步骤失败';
    case 'COMPLETED':
    default:
      return '已完成';
  }
}

function renderToolLabel(status: AgentRunViewState['steps'][number]['tools'][number]['status']): string {
  switch (status) {
    case 'pending':
      return '待执行';
    case 'running':
      return '执行中';
    case 'failed':
      return '失败';
    case 'aborted':
      return '已取消';
    case 'complete':
    default:
      return '已完成';
  }
}
