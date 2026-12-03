import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BSkeleton } from './skeleton.component';

@Component({
  imports: [BSkeleton],
  template: `
    <b-skeleton id="text" variant="text" [lines]="3" />
    <b-skeleton id="circle" variant="circle" height="40px" label="Loading avatar" />
    <b-skeleton id="block" variant="block" width="50%" height="80px" />
  `,
})
class Host {}

describe('BSkeleton', () => {
  function render() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders one shape per text line and hides every shape from assistive technology', () => {
    const root = render();
    const shapes = root.querySelectorAll('#text .b-skeleton__shape');
    expect(shapes.length).toBe(3);
    shapes.forEach((shape) => expect(shape.getAttribute('aria-hidden')).toBe('true'));
    expect((shapes[2] as HTMLElement).style.width).toBe('60%');
  });

  it('announces a visually hidden label, configurable through the label input', () => {
    const root = render();
    expect(root.querySelector('#text')?.getAttribute('role')).toBe('status');
    expect(root.querySelector('#text .b-skeleton__label')?.textContent).toBe('Loading');
    expect(root.querySelector('#circle .b-skeleton__label')?.textContent).toBe('Loading avatar');
  });

  it('applies width and height, and makes a circle as wide as it is high', () => {
    const root = render();
    const block = root.querySelector('#block .b-skeleton__shape') as HTMLElement;
    expect(block.style.width).toBe('50%');
    expect(block.style.height).toBe('80px');
    const circle = root.querySelector('#circle .b-skeleton__shape') as HTMLElement;
    expect(circle.style.width).toBe('40px');
    expect(circle.style.height).toBe('40px');
  });
});
