import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import {
  DesktopGameVersion,
  DesktopWowFolderCandidate,
} from '@core/services/desktop-bridge.service';
import { DesktopActionsService } from './desktop-actions.service';
import { lastPlayedFolders, WowFolderChoiceComponent } from './wow-folder-choice.component';

const NOW = Math.floor(Date.now() / 1000);

function candidate(
  path: string,
  installs: Partial<Record<DesktopGameVersion, number | null>>,
): DesktopWowFolderCandidate {
  const list = Object.entries(installs).map(([gameVersion, lastPlayedAt]) => ({
    gameVersion: gameVersion as DesktopGameVersion,
    lastPlayedAt: lastPlayedAt ?? null,
  }));
  const played = list.flatMap((install) => install.lastPlayedAt ?? []);
  return { path, installs: list, lastPlayedAt: played.length ? Math.max(...played) : null };
}

const CURRENT = candidate('/mnt/games/World of Warcraft', { retail: NOW - 3600, classic: null });
const OLD = candidate('/home/me/Games/World of Warcraft', {
  retail: NOW - 86_400 * 30,
  forever: NOW - 60,
});

async function render(candidates: DesktopWowFolderCandidate[]) {
  const actions = {
    choosingFolder: signal(false),
    detectFolders: vi.fn(() => Promise.resolve(candidates)),
    saveFolders: vi.fn(() => Promise.resolve(true)),
    chooseFolder: vi.fn(() => Promise.resolve(true)),
  };
  TestBed.configureTestingModule({
    providers: [{ provide: DesktopActionsService, useValue: actions }],
  });
  const fixture = TestBed.createComponent(WowFolderChoiceComponent);
  const saved = vi.fn();
  fixture.componentInstance.saved.subscribe(saved);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  const element = fixture.nativeElement as HTMLElement;
  const button = (text: string) =>
    [...element.querySelectorAll('button')].find((it) => it.textContent?.trim() === text)!;
  return { fixture, element, actions, saved, button };
}

describe('lastPlayedFolders', () => {
  it('picks the folder where each game version was played last', () => {
    expect(lastPlayedFolders([CURRENT, OLD])).toEqual({
      retail: CURRENT.path,
      forever: OLD.path,
      classic: CURRENT.path,
    });
  });
});

describe('WowFolderChoiceComponent', () => {
  it('says when no folder was found and still offers the picker', async () => {
    const { element, button, actions, saved } = await render([]);

    expect(element.textContent).toContain('No World of Warcraft folder found.');
    button('Choose another folder…').click();
    await vi.waitFor(() => expect(saved).toHaveBeenCalled());
    expect(actions.chooseFolder).toHaveBeenCalledWith();
  });

  it('preselects a single folder and saves it only on confirm', async () => {
    const { element, button, actions, saved } = await render([CURRENT]);

    expect(element.querySelector('[role="group"]')).toBeNull();
    const radio = element.querySelector<HTMLInputElement>('input[type="radio"]')!;
    expect(radio.checked).toBe(true);
    expect(element.textContent).toContain('Retail');
    expect(element.textContent).toContain('MoP Classic');
    expect(element.textContent).toContain('Last played 1 hour ago');
    expect(actions.saveFolders).not.toHaveBeenCalled();

    button('Use this folder').click();

    await vi.waitFor(() => expect(saved).toHaveBeenCalled());
    expect(actions.saveFolders).toHaveBeenCalledWith({
      retail: CURRENT.path,
      classic: CURRENT.path,
    });
  });

  it('uses one of several folders for all its games', async () => {
    const { fixture, element, button, actions } = await render([CURRENT, OLD]);
    const radios = element.querySelectorAll<HTMLInputElement>('input[type="radio"]');

    expect(radios[0].checked).toBe(true);
    radios[1].click();
    fixture.detectChanges();
    button('Use this folder').click();

    await vi.waitFor(() =>
      expect(actions.saveFolders).toHaveBeenCalledWith({ retail: OLD.path, forever: OLD.path }),
    );
  });

  it('chooses per game, preselected where each was played last', async () => {
    const { fixture, element, button, actions } = await render([CURRENT, OLD]);

    button('Choose per game').click();
    fixture.detectChanges();
    const selects = [...element.querySelectorAll('select')];
    expect(selects.map((select) => select.value)).toEqual([CURRENT.path, OLD.path, CURRENT.path]);
    expect(element.textContent).toContain('Not supported yet');
    expect(selects[0].options[1].textContent).toContain('Last played');
    expect(selects[2].options[0].textContent).toContain('Never played');

    selects[0].value = OLD.path;
    selects[0].dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Use these folders').click();

    await vi.waitFor(() =>
      expect(actions.saveFolders).toHaveBeenCalledWith({
        retail: OLD.path,
        forever: OLD.path,
        classic: CURRENT.path,
      }),
    );
  });
});
