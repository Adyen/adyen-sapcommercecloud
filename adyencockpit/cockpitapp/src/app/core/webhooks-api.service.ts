import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ActionConfirmation } from './api-error';
import { withConfirmation } from './confirmation';
import { CreateWebhookRequest, UpdateWebhookRequest, WebhookList, WebhookView } from './webhooks.types';

/** The webhook routes of one store; paths are relative to the document base, like the other services. */
@Injectable({ providedIn: 'root' })
export class WebhooksApiService {
  private readonly http = inject(HttpClient);

  list(storeUid: string): Observable<WebhookList> {
    return this.http.get<WebhookList>(this.base(storeUid));
  }

  create(storeUid: string, request: CreateWebhookRequest): Observable<WebhookView> {
    return this.http.post<WebhookView>(this.base(storeUid), request);
  }

  update(storeUid: string, webhookId: string, request: UpdateWebhookRequest): Observable<WebhookView> {
    return this.http.patch<WebhookView>(this.one(storeUid, webhookId), request);
  }

  /** Dangerous: needs a reason. */
  disable(storeUid: string, webhookId: string, confirmation: ActionConfirmation): Observable<WebhookView> {
    return this.http.post<WebhookView>(`${this.one(storeUid, webhookId)}/disable`, withConfirmation({}, confirmation));
  }

  /** Dangerous: needs a reason, and the store uid typed back for the webhook of a live store. */
  delete(storeUid: string, webhookId: string, confirmation: ActionConfirmation): Observable<unknown> {
    return this.http.request('DELETE', this.one(storeUid, webhookId), { body: withConfirmation({}, confirmation) });
  }

  private base(storeUid: string): string {
    return `api/stores/${encodeURIComponent(storeUid)}/webhooks`;
  }

  private one(storeUid: string, webhookId: string): string {
    return `${this.base(storeUid)}/${encodeURIComponent(webhookId)}`;
  }
}
