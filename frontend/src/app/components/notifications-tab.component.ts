import { Component, computed, inject, input, output, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { NotificationItem } from '../core/models';
import { OliveApiService } from '../core/api.service';

@Component({
  selector: 'app-notifications-tab',
  standalone: true,
  imports: [DatePipe],
  template: `
    <section class="panel">
      <div class="panel-header">
        <div>
          <h2 class="panel-title">Centre d'alertes ({{ notifications().length }})</h2>
          <p class="panel-subtitle">
            Événements publiés par <code class="mono">notification-service</code> : prévisions prêtes, écarts &gt;&nbsp;15&nbsp;% et données manquantes.
          </p>
        </div>
        <div class="filter-row">
          <button
            type="button"
            class="btn btn-sm"
            [class.btn-primary]="filter() === 'ALL'"
            [class.btn-ghost]="filter() !== 'ALL'"
            (click)="filter.set('ALL')"
          >
            Toutes ({{ notifications().length }})
          </button>
          <button
            type="button"
            class="btn btn-sm"
            [class.btn-primary]="filter() === 'UNREAD'"
            [class.btn-ghost]="filter() !== 'UNREAD'"
            (click)="filter.set('UNREAD')"
          >
            Non lues ({{ unreadCount() }})
          </button>
        </div>
      </div>

      @if (errorMsg()) {
        <div class="banner banner-error" style="margin-bottom: 12px;">{{ errorMsg() }}</div>
      }

      <div class="alerts-list">
        @for (n of filteredNotifications(); track n.id) {
          <article class="alert-card" [class.alert-unread]="n.status === 'UNREAD'">
            <div class="alert-body">
              <div class="alert-meta">
                <span
                  class="pill"
                  [class.pill-ok]="n.type === 'FORECAST_READY'"
                  [class.pill-danger]="n.type === 'PLAN_GAP'"
                  [class.pill-warn]="n.type === 'MISSING_DATA'"
                >
                  {{ typeLabel(n.type) }}
                </span>
                <span class="mono alert-date">{{ n.createdAt | date: 'dd/MM/yyyy HH:mm' }}</span>
                @if (n.status === 'UNREAD') {
                  <span class="unread-dot" aria-label="Non lue"></span>
                }
              </div>
              <p class="alert-message">{{ n.message }}</p>
            </div>

            @if (n.status === 'UNREAD') {
              <button
                type="button"
                class="btn btn-secondary btn-sm"
                [disabled]="busyId() === n.id"
                (click)="markRead(n.id)"
              >
                @if (busyId() === n.id) {
                  <span class="spinner"></span>
                }
                Marquer lu
              </button>
            } @else {
              <span class="read-label">Lu</span>
            }
          </article>
        } @empty {
          <div class="empty-state">
            @if (filter() === 'UNREAD') {
              Toutes vos alertes ont été traitées.
            } @else {
              Aucune alerte reçue pour le moment.
            }
          </div>
        }
      </div>
    </section>
  `,
  styles: [`
    .filter-row {
      display: flex;
      gap: 6px;
    }

    .alerts-list {
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .alert-card {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 16px;
      padding: 15px 18px;
      border-radius: var(--radius-md);
      border: 1px solid var(--border);
      background: var(--surface);
      transition: background-color 0.14s ease, border-color 0.14s ease;
    }

    .alert-unread {
      background: var(--terracotta-bg);
      border-color: var(--terracotta-border);
      box-shadow: inset 3.5px 0 0 var(--terracotta);
    }

    .alert-body {
      min-width: 0;
    }

    .alert-meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
      margin-bottom: 6px;
    }

    .alert-date {
      font-size: 11.5px;
      color: var(--ink-muted);
    }

    .unread-dot {
      width: 7px;
      height: 7px;
      border-radius: 50%;
      background: var(--terracotta-deep);
    }

    .alert-message {
      margin: 0;
      font-size: 13.5px;
      color: var(--ink);
    }

    .read-label {
      font-size: 12px;
      font-weight: 600;
      color: var(--ink-muted);
      white-space: nowrap;
    }

    @media (max-width: 640px) {
      .alert-card {
        flex-direction: column;
        align-items: flex-start;
      }
    }
  `],
})
export class NotificationsTabComponent {
  private readonly api = inject(OliveApiService);

  readonly notifications = input.required<NotificationItem[]>();
  readonly markedRead = output<string>();

  readonly filter = signal<'ALL' | 'UNREAD'>('ALL');
  readonly busyId = signal<string | null>(null);
  readonly errorMsg = signal<string | null>(null);

  readonly unreadCount = computed(() =>
    this.notifications().filter((n) => n.status === 'UNREAD').length
  );

  readonly filteredNotifications = computed(() => {
    const all = this.notifications();
    return this.filter() === 'UNREAD' ? all.filter((n) => n.status === 'UNREAD') : all;
  });

  typeLabel(type: NotificationItem['type']): string {
    switch (type) {
      case 'FORECAST_READY':
        return 'FORECAST_READY';
      case 'PLAN_GAP':
        return 'PLAN_GAP';
      case 'MISSING_DATA':
        return 'MISSING_DATA';
      default:
        return type;
    }
  }

  async markRead(id: string): Promise<void> {
    this.busyId.set(id);
    this.errorMsg.set(null);
    try {
      await this.api.markNotificationRead(id);
      this.markedRead.emit(id);
    } catch (err) {
      this.errorMsg.set(this.api.extractErrorMessage(err));
    } finally {
      this.busyId.set(null);
    }
  }
}
