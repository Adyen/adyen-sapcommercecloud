import { ActionConfirmation } from './api-error';

/** The request body of a dangerous route: the action's own fields plus the confirmation (ADR 0002). */
export function withConfirmation<T extends object>(body: T, confirmation: ActionConfirmation): T & { confirmation: ActionConfirmation } {
  return { ...body, confirmation };
}
