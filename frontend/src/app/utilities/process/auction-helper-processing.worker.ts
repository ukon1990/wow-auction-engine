/// <reference lib="webworker" />
import { processAuctionHelperFiles } from './auction-helper-file-processor';
import { answerInWorker } from './worker-messaging';

answerInWorker((data: { files: File[]; region: string }) =>
  processAuctionHelperFiles(data.files, data.region),
);
