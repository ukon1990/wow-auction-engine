import { Dialog, DialogRef } from '@angular/cdk/dialog';
import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { expect, vi } from 'vitest';

import { AddonImport } from '@api/generated';
import { DesktopInstall } from '@core/services/desktop-bridge.service';
import {
  DesktopConflictChoiceComponent,
  DesktopConflictDialogComponent,
} from './desktop-conflict-dialog.component';
import { DesktopPersonalSyncService } from './desktop-personal-sync.service';
import { DesktopSyncService } from './desktop-sync.service';

const INSTALL = {
  id: 'forever',
  gameVersion: 'forever',
  accounts: [{ name: 'VEGG1', savedVariablesModifiedAt: 2_000, baseline: null }],
} as unknown as DesktopInstall;
const SERVER = {
  id: 7,
  deviceName: 'Laptop',
  characterCount: 3,
  createdAt: '2026-12-04T19:12:00Z',
} as AddonImport;

function personalSync() {
  const deferred = signal<ReadonlySet<string>>(new Set());
  const conflicts = signal([
    {
      install: INSTALL,
      conflict: { localModifiedAt: 2_000, server: SERVER },
      key: 'forever:7:2000',
    },
  ]);
  return {
    conflicts,
    pendingConflicts: computed(() => conflicts().filter(({ key }) => !deferred().has(key))),
    decideLater: vi.fn((key: string) => deferred.set(new Set([key]))),
    keepLocal: vi.fn(() => Promise.resolve()),
    useServer: vi.fn(() => Promise.resolve()),
  };
}

function providers(personal: ReturnType<typeof personalSync>) {
  return [
    { provide: DesktopPersonalSyncService, useValue: personal },
    {
      provide: DesktopSyncService,
      useValue: {
        busy: () => false,
        status: signal({ deviceName: 'Desktop' }),
        accountOf: () => INSTALL.accounts[0],
      },
    },
  ];
}

describe('DesktopConflictChoiceComponent', () => {
  function render() {
    const personal = personalSync();
    const close = vi.fn();
    TestBed.configureTestingModule({
      imports: [DesktopConflictChoiceComponent],
      providers: [...providers(personal), { provide: DialogRef, useValue: { close } }],
    });
    const fixture = TestBed.createComponent(DesktopConflictChoiceComponent);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const button = (text: string) =>
      [...element.querySelectorAll('button')].find((candidate) =>
        candidate.textContent?.includes(text),
      ) as HTMLButtonElement;
    return { personal, close, element, button };
  }

  it('shows both sides with their computer and characters', () => {
    const { element } = render();

    expect(element.textContent).toContain('Choose which data to keep');
    expect(element.textContent).toContain('account VEGG1');
    expect(element.textContent).toContain('From Laptop');
    expect(element.textContent).toContain('3 characters');
  });

  it('keeps this computer’s data or takes the server’s', () => {
    const { personal, button } = render();

    button('This computer').click();
    button('Server').click();

    expect(personal.keepLocal).toHaveBeenCalledWith('forever');
    expect(personal.useServer).toHaveBeenCalledWith('forever');
  });

  it('closes on Decide later and keeps the conflict', () => {
    const { personal, close, button } = render();

    button('Decide later').click();

    expect(personal.decideLater).toHaveBeenCalledWith('forever:7:2000');
    expect(personal.conflicts().length).toBe(1);
    expect(close).toHaveBeenCalled();
  });
});

describe('DesktopConflictDialogComponent', () => {
  it('opens the question while a conflict waits and closes it once none does', () => {
    const personal = personalSync();
    const ref = {
      close: vi.fn(),
      closed: new Subject<void>(),
      keydownEvents: new Subject<KeyboardEvent>(),
    };
    const open = vi.fn(() => ref);
    TestBed.configureTestingModule({
      providers: [...providers(personal), { provide: Dialog, useValue: { open } }],
    });
    const fixture = TestBed.createComponent(DesktopConflictDialogComponent);
    fixture.detectChanges();
    TestBed.tick();

    expect(open).toHaveBeenCalledWith(DesktopConflictChoiceComponent, expect.anything());

    personal.decideLater('forever:7:2000');
    TestBed.tick();

    expect(ref.close).toHaveBeenCalled();
  });
});
