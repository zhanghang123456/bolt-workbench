export class WorkspaceFsMutex {
  #tail: Promise<void> = Promise.resolve();

  async runExclusive<T>(callback: () => Promise<T>): Promise<T> {
    const previous = this.#tail;
    let release!: () => void;
    this.#tail = new Promise<void>((resolve) => {
      release = resolve;
    });

    await previous;

    try {
      return await callback();
    } finally {
      release();
    }
  }
}

export const workspaceFsMutex = new WorkspaceFsMutex();
