import * as Dialog from '@radix-ui/react-dialog';
import { Button } from '~/components/ui/Button';

interface SaveBeforeActionDialogProps {
  open: boolean;
  dirtyCount: number;
  actionLabel?: string;
  isSaving?: boolean;
  onSaveAndContinue: () => void;
  onContinueWithoutSaving: () => void;
  onCancel: () => void;
}

export function SaveBeforeActionDialog({
  open,
  dirtyCount,
  actionLabel = 'continue',
  isSaving = false,
  onSaveAndContinue,
  onContinueWithoutSaving,
  onCancel,
}: SaveBeforeActionDialogProps) {
  return (
    <Dialog.Root open={open} onOpenChange={(nextOpen) => !nextOpen && onCancel()}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-[1000] bg-black/50" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-[1001] w-[min(420px,calc(100vw-2rem))] -translate-x-1/2 -translate-y-1/2 rounded-lg border border-bolt-elements-borderColor bg-bolt-elements-background-depth-1 p-5 shadow-xl">
          <Dialog.Title className="text-base font-semibold text-bolt-elements-textPrimary">
            Save changes before continuing?
          </Dialog.Title>
          <Dialog.Description className="mt-2 text-sm leading-6 text-bolt-elements-textSecondary">
            {dirtyCount} unsaved {dirtyCount === 1 ? 'file' : 'files'} will stay as local draft changes if you{' '}
            {actionLabel}
            without saving.
          </Dialog.Description>
          <div className="mt-5 flex flex-wrap justify-end gap-2">
            <Button variant="outline" onClick={onCancel} disabled={isSaving}>
              Cancel
            </Button>
            <Button variant="outline" onClick={onContinueWithoutSaving} disabled={isSaving}>
              Continue without saving
            </Button>
            <Button onClick={onSaveAndContinue} disabled={isSaving}>
              {isSaving ? 'Saving...' : 'Save and continue'}
            </Button>
          </div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
