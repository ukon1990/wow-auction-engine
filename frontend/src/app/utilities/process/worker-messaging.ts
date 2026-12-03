export type WorkerFailure = Readonly<{ message: string; fileName: string | null }>;

type WorkerReply<T> = { ok: true; result: T } | ({ ok: false } & WorkerFailure);

/** Sends `message` to `worker`, resolves with its one reply and terminates it. */
export function runInWorker<T>(
  worker: Worker,
  message: unknown,
  toError: (failure: WorkerFailure) => Error = (failure) => new Error(failure.message),
): Promise<T> {
  return new Promise((resolve, reject) => {
    worker.onmessage = ({ data }: MessageEvent<WorkerReply<T>>) => {
      worker.terminate();
      if (data.ok) resolve(data.result);
      else reject(toError(data));
    };
    worker.onerror = (event) => {
      worker.terminate();
      reject(new Error(event.message || 'Local processing worker failed.'));
    };
    worker.postMessage(message);
  });
}

/** Inside a worker: answers each message with `handle`'s result, or its error message and file name. */
export function answerInWorker<M, T>(handle: (message: M) => Promise<T>): void {
  const scope = self as unknown as { postMessage(reply: WorkerReply<T>): void };
  addEventListener('message', async (event) => {
    try {
      scope.postMessage({ ok: true, result: await handle((event as MessageEvent<M>).data) });
    } catch (cause) {
      const fileName = (cause as { fileName?: unknown } | null)?.fileName;
      scope.postMessage({
        ok: false,
        message: cause instanceof Error ? cause.message : 'Unable to process SavedVariables.',
        fileName: typeof fileName === 'string' ? fileName : null,
      });
    }
  });
}
