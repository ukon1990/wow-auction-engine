import { TradewrightUpload, TradewrightUploadError } from './tradewright-upload';
import { runInWorker } from './worker-messaging';

/** Reads the Tradewright files in a worker, so 60 MB files do not freeze the page. */
export function readTradewrightFilesInWorker(files: readonly File[]): Promise<TradewrightUpload> {
  const worker = new Worker(new URL('./tradewright-upload.worker', import.meta.url), {
    type: 'module',
  });
  return runInWorker(
    worker,
    [...files],
    ({ message, fileName }) => new TradewrightUploadError(message, fileName),
  );
}
