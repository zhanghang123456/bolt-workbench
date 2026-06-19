import type { WebContainer, WebContainerProcess } from '@webcontainer/api';
import { atom, type WritableAtom } from 'nanostores';
import type { ITerminal } from '~/types/terminal';
import { newBoltShellProcess, newShellProcess } from '~/utils/shell';
import { coloredText } from '~/utils/terminal';

const HEADLESS_TERMINAL_BUFFER_LIMIT = 16 * 1024;

class TerminalBridge implements ITerminal {
  #attached?: ITerminal;
  #dataListener?: (data: string) => void;
  #outputBuffer = '';
  #wiredTerminal?: ITerminal;

  get cols() {
    return this.#attached?.cols ?? 80;
  }

  get rows() {
    return this.#attached?.rows ?? 24;
  }

  attach(terminal: ITerminal) {
    this.#attached = terminal;

    if (this.#outputBuffer) {
      terminal.write(this.#outputBuffer);
      this.#outputBuffer = '';
    }

    if (this.#dataListener && this.#wiredTerminal !== terminal) {
      terminal.onData(this.#dataListener);
      this.#wiredTerminal = terminal;
    }
  }

  reset() {
    this.#attached?.reset();
  }

  write(data: string) {
    if (this.#attached) {
      this.#attached.write(data);
      return;
    }

    this.#outputBuffer = (this.#outputBuffer + data).slice(-HEADLESS_TERMINAL_BUFFER_LIMIT);
  }

  onData(cb: (data: string) => void) {
    this.#dataListener = cb;

    if (this.#attached && this.#wiredTerminal !== this.#attached) {
      this.#attached.onData(cb);
      this.#wiredTerminal = this.#attached;
    }
  }

  input(data: string) {
    if (this.#attached) {
      this.#attached.input(data);
      return;
    }

    this.#dataListener?.(data);
  }
}

export class TerminalStore {
  #webcontainer: Promise<WebContainer>;
  #terminals: Array<{ terminal: ITerminal; process: WebContainerProcess }> = [];
  #boltTerminal = newBoltShellProcess();
  #boltTerminalBridge = new TerminalBridge();
  #boltTerminalInitPromise?: Promise<void>;

  showTerminal: WritableAtom<boolean> = import.meta.hot?.data.showTerminal ?? atom(true);

  constructor(webcontainerPromise: Promise<WebContainer>) {
    this.#webcontainer = webcontainerPromise;

    if (import.meta.hot) {
      import.meta.hot.data.showTerminal = this.showTerminal;
    }
  }
  get boltTerminal() {
    return this.#boltTerminal;
  }

  toggleTerminal(value?: boolean) {
    this.showTerminal.set(value !== undefined ? value : !this.showTerminal.get());
  }
  async attachBoltTerminal(terminal: ITerminal) {
    this.#boltTerminalBridge.attach(terminal);

    try {
      await this.ensureBoltTerminalReady();
    } catch (error: any) {
      terminal.write(coloredText.red('Failed to spawn bolt shell\n\n') + error.message);
      return;
    }
  }

  async ensureBoltTerminalReady() {
    if (this.#boltTerminalInitPromise) {
      await this.#boltTerminalInitPromise;
      return;
    }

    this.#boltTerminalInitPromise = (async () => {
      const wc = await this.#webcontainer;
      await this.#boltTerminal.init(wc, this.#boltTerminalBridge);
    })().catch((error) => {
      this.#boltTerminalInitPromise = undefined;
      throw error;
    });

    await this.#boltTerminalInitPromise;
  }

  async attachTerminal(terminal: ITerminal) {
    try {
      const shellProcess = await newShellProcess(await this.#webcontainer, terminal);
      this.#terminals.push({ terminal, process: shellProcess });
    } catch (error: any) {
      terminal.write(coloredText.red('Failed to spawn shell\n\n') + error.message);
      return;
    }
  }

  onTerminalResize(cols: number, rows: number) {
    for (const { process } of this.#terminals) {
      process.resize({ cols, rows });
    }
  }

  async detachTerminal(terminal: ITerminal) {
    const terminalIndex = this.#terminals.findIndex((t) => t.terminal === terminal);

    if (terminalIndex !== -1) {
      const { process } = this.#terminals[terminalIndex];

      try {
        process.kill();
      } catch (error) {
        console.warn('Failed to kill terminal process:', error);
      }
      this.#terminals.splice(terminalIndex, 1);
    }
  }
}
