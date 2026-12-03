// jsdom implements the dialog element only partly and has no clipboard: fill in just what the
// component tests need, and only where the environment lacks it.
const dialogProto = HTMLDialogElement.prototype as Partial<HTMLDialogElement>;

if (typeof dialogProto.showModal !== 'function') {
  dialogProto.showModal = function (this: HTMLDialogElement): void {
    this.setAttribute('open', '');
  };
}

if (typeof dialogProto.close !== 'function') {
  dialogProto.close = function (this: HTMLDialogElement): void {
    this.removeAttribute('open');
    this.dispatchEvent(new Event('close'));
  };
}

if (!navigator.clipboard) {
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: { writeText: async (): Promise<void> => undefined },
  });
}
