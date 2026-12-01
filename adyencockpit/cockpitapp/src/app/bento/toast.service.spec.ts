import { TestBed } from '@angular/core/testing';

import { BOverlayStack } from './overlay-stack.service';
import { BToastService } from './toast.service';

describe('BToastService and b-toast', () => {
  let service: BToastService;

  beforeEach(() => {
    vi.useFakeTimers();
    service = TestBed.inject(BToastService);
  });

  afterEach(() => {
    vi.useRealTimers();
    document.querySelectorAll('b-toast-region').forEach((region) => region.remove());
  });

  const flush = async () => {
    TestBed.tick();
    await Promise.resolve();
  };
  const region = () => document.querySelector('b-toast-region') as HTMLElement;

  it('mounts one labelled region on first use, never a second', async () => {
    service.show({ message: 'One', variant: 'success' });
    service.show({ message: 'Two', variant: 'info' });
    await flush();
    expect(document.querySelectorAll('b-toast-region').length).toBe(1);
    expect(region().getAttribute('role')).toBe('region');
    expect(region().getAttribute('aria-label')).toBe('Notifications');
    expect(region().textContent).toContain('One');
    expect(region().textContent).toContain('Two');
  });

  it('announces errors as alerts and the rest politely', async () => {
    service.show({ message: 'Saved', variant: 'success' });
    service.show({ message: 'Broken', variant: 'error' });
    await flush();
    const [ok, bad] = Array.from(region().querySelectorAll('b-toast'));
    expect(ok.getAttribute('role')).toBe('status');
    expect(ok.getAttribute('aria-live')).toBe('polite');
    expect(bad.getAttribute('role')).toBe('alert');
  });

  it('auto-dismisses after the default 6000 ms but never an error', async () => {
    service.show({ message: 'Saved', variant: 'success' });
    service.show({ message: 'Broken', variant: 'error' });
    vi.advanceTimersByTime(5999);
    expect(service.toasts().length).toBe(2);
    vi.advanceTimersByTime(1);
    expect(service.toasts().map((t) => t.message)).toEqual(['Broken']);
    vi.advanceTimersByTime(600000);
    expect(service.toasts().length).toBe(1);
  });

  it('never auto-dismisses a toast with an action, whatever durationMs says', () => {
    service.show({ message: 'Deleted', variant: 'info', actionLabel: 'Undo', action: vi.fn() });
    service.show({ message: 'Deleted', variant: 'success', actionLabel: 'Undo', action: vi.fn(), durationMs: 1000 });
    vi.advanceTimersByTime(600000);
    expect(service.toasts().length).toBe(2);
  });

  it('lets the drawn action button decide: a label alone stays, an action without a label does not', () => {
    service.show({ message: 'Label only', variant: 'info', actionLabel: 'Undo' });
    service.show({ message: 'Action only', variant: 'info', action: vi.fn() });
    vi.advanceTimersByTime(6000);
    expect(service.toasts().map((t) => t.message)).toEqual(['Label only']);
  });

  it('inside an open dialog, hands focus to the dialog before the focused toast goes', async () => {
    const dialog = document.createElement('dialog');
    dialog.setAttribute('open', '');
    dialog.innerHTML = '<button id="in-dialog" type="button">In the dialog</button>';
    document.body.appendChild(dialog);
    const overlays = TestBed.inject(BOverlayStack);
    overlays.register(dialog);
    service.show({ message: 'Deleted', variant: 'info', actionLabel: 'Undo', action: vi.fn() });
    service.show({ message: 'Broken', variant: 'error' });
    await flush();
    expect(dialog.querySelector('b-toast-region')).not.toBeNull();

    const undo = dialog.querySelector('.b-toast__action') as HTMLButtonElement;
    undo.focus();
    undo.click();
    expect(document.activeElement).toBe(dialog.querySelector('#in-dialog'));
    await flush();
    expect(dialog.querySelectorAll('b-toast').length).toBe(1);

    const dismiss = dialog.querySelector('.b-toast__dismiss') as HTMLButtonElement;
    dismiss.focus();
    dismiss.click();
    expect(document.activeElement).toBe(dialog.querySelector('#in-dialog'));
    expect(service.toasts().length).toBe(0);

    overlays.unregister(dialog);
    dialog.remove();
  });

  it('honours durationMs', () => {
    service.show({ message: 'Quick', variant: 'info', durationMs: 1000 });
    vi.advanceTimersByTime(1000);
    expect(service.toasts().length).toBe(0);
  });

  it('pauses on hover and focus, resuming with the time that was left', async () => {
    service.show({ message: 'Saved', variant: 'success' });
    await flush();
    const toast = region().querySelector('b-toast') as HTMLElement;
    vi.advanceTimersByTime(4000);
    toast.dispatchEvent(new Event('mouseenter'));
    vi.advanceTimersByTime(60000);
    expect(service.toasts().length).toBe(1);
    toast.dispatchEvent(new Event('mouseleave'));
    vi.advanceTimersByTime(1999);
    expect(service.toasts().length).toBe(1);
    vi.advanceTimersByTime(1);
    expect(service.toasts().length).toBe(0);

    service.show({ message: 'Again', variant: 'success' });
    await flush();
    const again = region().querySelector('b-toast') as HTMLElement;
    again.dispatchEvent(new Event('focusin', { bubbles: true }));
    vi.advanceTimersByTime(60000);
    expect(service.toasts().length).toBe(1);
  });

  it('keeps at most 3 toasts and drops the oldest', () => {
    const first = service.show({ message: 'a', variant: 'error' });
    service.show({ message: 'b', variant: 'error' });
    service.show({ message: 'c', variant: 'error' });
    service.show({ message: 'd', variant: 'error' });
    expect(service.toasts().map((t) => t.message)).toEqual(['b', 'c', 'd']);
    service.dismiss(first);
    expect(service.toasts().length).toBe(3);
  });

  it('dismiss(id) removes a toast and cancels its timer', () => {
    const id = service.show({ message: 'a', variant: 'info' });
    const baseline = vi.getTimerCount() - 1;
    service.dismiss(id);
    expect(service.toasts().length).toBe(0);
    expect(vi.getTimerCount()).toBe(baseline);
  });

  it('dismisses through the dismiss button, activated like any native button', async () => {
    service.show({ message: 'Saved', variant: 'success' });
    await flush();
    const button = region().querySelector('.b-toast__dismiss') as HTMLButtonElement;
    expect(button.tagName).toBe('BUTTON');
    expect(button.getAttribute('aria-label')).toBe('Dismiss notification');
    button.click();
    expect(service.toasts().length).toBe(0);
  });

  it('runs the action and then dismisses the toast', async () => {
    const action = vi.fn();
    service.show({ message: 'Deleted', variant: 'info', actionLabel: 'Undo', action });
    await flush();
    (region().querySelector('.b-toast__action') as HTMLButtonElement).click();
    expect(action).toHaveBeenCalledTimes(1);
    expect(service.toasts().length).toBe(0);
  });
});

describe('BToastService eviction', () => {
  it('drops the oldest toast that is not an error first, and an error only when all are errors', () => {
    const service = TestBed.inject(BToastService);
    const messages = () => service.toasts().map((toast) => toast.message);
    service.show({ message: 'e1', variant: 'error' });
    service.show({ message: 'i1', variant: 'info' });
    service.show({ message: 'i2', variant: 'info' });
    service.show({ message: 'i3', variant: 'info' });
    expect(messages()).toEqual(['e1', 'i2', 'i3']);

    service.show({ message: 'e2', variant: 'error' });
    expect(messages()).toEqual(['e1', 'i3', 'e2']);

    service.show({ message: 'e3', variant: 'error' });
    service.show({ message: 'e4', variant: 'error' });
    expect(messages()).toEqual(['e2', 'e3', 'e4']);

    // A new routine toast is still shown when every older one is an error.
    service.show({ message: 's1', variant: 'success' });
    expect(messages()).toEqual(['e3', 'e4', 's1']);
    document.querySelectorAll('b-toast-region').forEach((region) => region.remove());
  });

  it('keeps a toast with an action over routine ones, like an error', () => {
    const service = TestBed.inject(BToastService);
    const messages = () => service.toasts().map((toast) => toast.message);
    service.show({ message: 'undo', variant: 'info', actionLabel: 'Undo', action: () => undefined });
    service.show({ message: 'i1', variant: 'info' });
    service.show({ message: 'i2', variant: 'info' });
    service.show({ message: 'i3', variant: 'info' });
    expect(messages()).toEqual(['undo', 'i2', 'i3']);
    document.querySelectorAll('b-toast-region').forEach((region) => region.remove());
  });
});
