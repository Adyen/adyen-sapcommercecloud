import { BStructuredListItem } from '../../bento';

/** The rows of a structured list that have a value: a field Adyen did not send leaves no empty line. */
export function present(items: readonly { label: string; value: string | null | undefined }[]): BStructuredListItem[] {
  return items.filter((item) => typeof item.value === 'string' && item.value.trim() !== '');
}

/** The same filters, whatever the order of their names; no filters and an empty set are the same. */
export function sameFilters(a: Record<string, string[]> | undefined, b: Record<string, string[]> | undefined): boolean {
  const norm = (f: Record<string, string[]> | undefined): string =>
    JSON.stringify(Object.entries(f ?? {}).sort(([x], [y]) => x.localeCompare(y)));
  return norm(a) === norm(b);
}

export function yesNo(value: boolean | undefined): string {
  return value === undefined ? '' : value ? 'Yes' : 'No';
}

export function listOf(values: readonly string[] | undefined): string {
  return values && values.length > 0 ? values.join(', ') : '';
}
