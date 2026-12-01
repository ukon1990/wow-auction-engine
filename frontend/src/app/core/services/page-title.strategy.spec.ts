import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter, Router, TitleStrategy } from '@angular/router';

import { PageTitleStrategy } from './page-title.strategy';

@Component({ template: '' })
class EmptyPageComponent {}

describe('PageTitleStrategy', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', component: EmptyPageComponent },
          { path: 'auctions', title: 'Auctions', component: EmptyPageComponent },
        ]),
        { provide: TitleStrategy, useExisting: PageTitleStrategy },
      ],
    });
  });

  it('adds the app name to the route title', async () => {
    await TestBed.inject(Router).navigateByUrl('/auctions');

    expect(TestBed.inject(Title).getTitle()).toBe('Auctions · The Ethereal Exchange');
  });

  it('uses the app name alone for routes without a title', async () => {
    await TestBed.inject(Router).navigateByUrl('/');

    expect(TestBed.inject(Title).getTitle()).toBe('The Ethereal Exchange');
  });

  it('shows a page title until the route title is restored', async () => {
    await TestBed.inject(Router).navigateByUrl('/auctions');
    const strategy = TestBed.inject(PageTitleStrategy);

    strategy.setPageTitle('Draconium Ore');
    expect(TestBed.inject(Title).getTitle()).toBe('Draconium Ore · The Ethereal Exchange');

    strategy.restoreRouteTitle();
    expect(TestBed.inject(Title).getTitle()).toBe('Auctions · The Ethereal Exchange');
  });
});
