import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { vi } from 'vitest';

import { orderQueue } from './dashboard.service';

describe('orderQueue', () => {
  it('sends one order at a time, in the order they were made', () => {
    const pending: Subject<void>[] = [];
    const save = vi.fn(() => {
      const response = new Subject<void>();
      pending.push(response);
      return response;
    });
    const failed = vi.fn();
    const queue = TestBed.runInInjectionContext(() => orderQueue(save, failed));

    queue([2, 1]);
    queue([1, 2]);
    expect(save.mock.calls).toEqual([[[2, 1]]]);

    pending[0].complete();
    expect(save.mock.calls).toEqual([[[2, 1]], [[1, 2]]]);
  });

  it('reports a failed order and still sends the next one', () => {
    const pending: Subject<void>[] = [];
    const save = vi.fn(() => {
      const response = new Subject<void>();
      pending.push(response);
      return response;
    });
    const failed = vi.fn();
    const queue = TestBed.runInInjectionContext(() => orderQueue(save, failed));

    queue([2, 1]);
    queue([1, 2]);
    pending[0].error(new Error('down'));

    expect(failed).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledTimes(2);
  });
});
