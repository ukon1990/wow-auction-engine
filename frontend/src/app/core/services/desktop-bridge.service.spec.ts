import { PLATFORM_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, expect, vi } from 'vitest';

import {
  DESKTOP_EVENT,
  DesktopBridgeService,
  DesktopEvent,
} from '@core/services/desktop-bridge.service';

function installFakeBridge(results: Record<string, unknown> = {}) {
  const request = vi.fn((message: { command: string }) =>
    Promise.resolve(results[message.command] ?? null),
  );
  window.tradewrightApp = { request };
  return request;
}

function dispatch(detail: DesktopEvent) {
  window.dispatchEvent(new CustomEvent(DESKTOP_EVENT, { detail }));
}

function createService(platform: 'browser' | 'server' = 'browser') {
  TestBed.configureTestingModule({ providers: [{ provide: PLATFORM_ID, useValue: platform }] });
  return TestBed.inject(DesktopBridgeService);
}

describe('DesktopBridgeService', () => {
  afterEach(() => {
    delete window.tradewrightApp;
  });

  it('is unavailable in a normal browser and refuses requests', async () => {
    const bridge = createService();

    expect(bridge.available()).toBe(false);
    await expect(bridge.status()).rejects.toThrow('not available');
  });

  it('sends commands with their arguments to the app', async () => {
    const request = installFakeBridge({ status: { appVersion: '0.2.0' } });
    const bridge = createService();

    await expect(bridge.status()).resolves.toEqual({ appVersion: '0.2.0' });
    await bridge.setHouses('retail-1', [{ region: 'eu', auctionHouseId: 1305 }]);

    expect(request).toHaveBeenCalledWith({ command: 'status' });
    expect(request).toHaveBeenCalledWith({
      command: 'setHouses',
      installId: 'retail-1',
      houses: [{ region: 'eu', auctionHouseId: 1305 }],
    });
  });

  it('becomes available on the ready event and passes events to listeners', async () => {
    const bridge = createService();
    const listener = vi.fn();
    bridge.onEvent(listener);
    const ready = bridge.whenAvailable(1000);

    installFakeBridge();
    dispatch({ type: 'ready' });
    dispatch({ type: 'dataUpdated', installId: 'retail-1' });

    await expect(ready).resolves.toBe(true);
    expect(bridge.available()).toBe(true);
    expect(listener).toHaveBeenCalledWith({ type: 'dataUpdated', installId: 'retail-1' });
  });

  it('gives up waiting when no bridge arrives', async () => {
    const bridge = createService();

    await expect(bridge.whenAvailable(5)).resolves.toBe(false);
  });

  it('is never available on the server', async () => {
    installFakeBridge();
    const bridge = createService('server');

    expect(bridge.available()).toBe(false);
    await expect(bridge.whenAvailable()).resolves.toBe(false);
  });

  it('turns SavedVariables entries into files', async () => {
    installFakeBridge({
      readSavedVariables: [
        { name: 'Tradewright.lua', size: 5, text: 'a = 1' },
        { name: 'Tradewright_Inventory.lua', size: 5, text: 'b = 2' },
      ],
    });
    const bridge = createService();

    const files = await bridge.readSavedVariables('retail-1', 'ACCOUNT');

    expect(files.map((file) => file.name)).toEqual([
      'Tradewright.lua',
      'Tradewright_Inventory.lua',
    ]);
    expect(await files[1].text()).toBe('b = 2');
  });

  it('tells the app the sign-in state', async () => {
    const request = installFakeBridge();
    const bridge = createService();

    await bridge.session(true);

    expect(request).toHaveBeenCalledWith({ command: 'session', signedIn: true });
  });
});
