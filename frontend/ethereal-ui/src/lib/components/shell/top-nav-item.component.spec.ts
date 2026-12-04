import '@angular/localize/init';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { NavItem } from '../../models/ui-models';
import { TopNavItemComponent } from './top-nav-item.component';

@Component({ template: '' })
class EmptyPageComponent {}

const auctionsItem: NavItem = {
  id: 'auctions',
  label: 'Auctions',
  icon: 'travel_explore',
  routerLink: '/auctions',
};

async function renderAt(url: string, item = auctionsItem): Promise<HTMLAnchorElement> {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'auctions', component: EmptyPageComponent },
        { path: 'crafting', component: EmptyPageComponent },
      ]),
    ],
  });
  await TestBed.inject(Router).navigateByUrl(url);
  const fixture = TestBed.createComponent(TopNavItemComponent);
  fixture.componentRef.setInput('item', item);
  fixture.componentRef.setInput('activeId', '');
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  return (fixture.nativeElement as HTMLElement).querySelector('a')!;
}

describe('TopNavItemComponent', () => {
  it('stays active when the URL carries query params', async () => {
    const link = await renderAt('/auctions?query=ore&page=2');

    expect(link.getAttribute('aria-current')).toBe('page');
  });

  it('is not active on another page', async () => {
    const link = await renderAt('/crafting');

    expect(link.getAttribute('aria-current')).toBeNull();
  });

  it('shows a Beta badge with a hint on beta entries', async () => {
    const link = await renderAt('/crafting', { ...auctionsItem, beta: true });

    expect(link.textContent?.replace(/\s+/g, ' ').trim()).toBe('Auctions Beta');
    expect(link.querySelector('[title]')?.getAttribute('title')).toContain('still being built');
  });
});
