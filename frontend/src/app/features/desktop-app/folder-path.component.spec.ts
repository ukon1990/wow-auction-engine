import { TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { FolderPathComponent, splitPath } from './folder-path.component';

const LONG =
  'D:\\Users\\traveler\\Documents\\Games\\Installs\\Blizzard Entertainment\\Battle.net Library\\World of Warcraft';

describe('splitPath', () => {
  it('keeps the last folder apart from the rest', () => {
    expect(splitPath(LONG)).toEqual({
      head: 'D:\\Users\\traveler\\Documents\\Games\\Installs\\Blizzard Entertainment\\Battle.net Library',
      tail: '\\World of Warcraft',
    });
    expect(splitPath('/home/me/Games/World of Warcraft/')).toEqual({
      head: '/home/me/Games',
      tail: '/World of Warcraft',
    });
    expect(splitPath('Warcraft')).toEqual({ head: '', tail: 'Warcraft' });
  });
});

describe('FolderPathComponent', () => {
  it('shows the full path as tooltip and copies it', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } });
    const fixture = TestBed.createComponent(FolderPathComponent);
    fixture.componentRef.setInput('path', LONG);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;

    expect(element.querySelector('[title]')?.getAttribute('title')).toBe(LONG);
    (element.querySelector('button') as HTMLButtonElement).click();

    await vi.waitFor(() => expect(writeText).toHaveBeenCalledWith(LONG));
    vi.unstubAllGlobals();
  });
});
