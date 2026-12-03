import { AuctionHelperLocalPreview } from './auction-helper-file-processor';
import { runInWorker } from './worker-messaging';

export function processAuctionHelperFilesInWorker(
  files: readonly File[],
  region: string,
): Promise<AuctionHelperLocalPreview> {
  const worker = new Worker(new URL('./auction-helper-processing.worker', import.meta.url), {
    type: 'module',
  });
  return runInWorker(worker, { files: [...files], region });
}
