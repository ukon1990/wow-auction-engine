/// <reference lib="webworker" />
import { readTradewrightFiles } from './tradewright-upload';
import { answerInWorker } from './worker-messaging';

answerInWorker(readTradewrightFiles);
