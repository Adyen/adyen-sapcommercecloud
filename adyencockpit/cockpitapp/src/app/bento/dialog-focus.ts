const CANDIDATES =
  'a[href], area[href], button, input, select, textarea, summary, iframe, [contenteditable=""], ' +
  '[contenteditable="true"], [tabindex]';

/**
 * The elements of this dialog that Tab stops at, in document order. Controls of a dialog nested
 * inside it belong to that dialog, not to this one.
 */
export function tabStopsIn(dialog: HTMLDialogElement): HTMLElement[] {
  const candidates = Array.from(dialog.querySelectorAll<HTMLElement>(CANDIDATES)).filter(
    (element) =>
      element.closest('dialog') === dialog &&
      element.tabIndex >= 0 &&
      !element.matches(':disabled') &&
      !(element instanceof HTMLInputElement && element.type === 'hidden') &&
      !element.closest('[hidden], [inert]') &&
      isRendered(element),
  );
  return candidates.filter((element) => !isRadio(element) || element === groupStop(element, candidates));
}

function isRadio(element: HTMLElement): element is HTMLInputElement {
  return element instanceof HTMLInputElement && element.type === 'radio' && element.name !== '';
}

/** Tab stops once per named radio group: on its checked radio, or on the first one when none is checked. */
function groupStop(radio: HTMLInputElement, candidates: HTMLElement[]): HTMLElement {
  const group = candidates.filter(
    (element): element is HTMLInputElement => isRadio(element) && element.name === radio.name && element.form === radio.form,
  );
  return group.find((element) => element.checked) ?? group[0];
}

function isRendered(element: HTMLElement): boolean {
  // jsdom has no layout and no checkVisibility; there every element counts as rendered.
  return typeof element.checkVisibility === 'function' ? element.checkVisibility({ visibilityProperty: true }) : true;
}

/**
 * Keeps Tab inside an open modal dialog. The browser's own trap lets focus leave the dialog for
 * whatever comes after the document; inside the Backoffice iframe that is the Backoffice page,
 * where Escape no longer reaches the dialog. So Tab on the last stop moves to the first one and
 * Shift+Tab on the first stop moves to the last one. Every other Tab is left to the browser.
 */
export function wrapTabFocus(dialog: HTMLDialogElement, event: KeyboardEvent): void {
  if (event.key !== 'Tab' || event.altKey || event.ctrlKey || event.metaKey || !dialog.open) {
    return;
  }
  if ((event.target as Element).closest('dialog') !== dialog) {
    return;
  }
  const stops = tabStopsIn(dialog);
  if (stops.length === 0) {
    event.preventDefault();
    return;
  }
  const active = dialog.ownerDocument.activeElement as HTMLElement | null;
  // Arrow keys move the checked radio, so the focused radio is its group's stop.
  const index = stops.findIndex(
    (stop) => stop === active || (active !== null && isRadio(active) && isRadio(stop) && stop.name === active.name && stop.form === active.form),
  );
  if (event.shiftKey && index <= 0) {
    event.preventDefault();
    stops[stops.length - 1].focus();
  } else if (!event.shiftKey && index === stops.length - 1) {
    event.preventDefault();
    stops[0].focus();
  }
}
