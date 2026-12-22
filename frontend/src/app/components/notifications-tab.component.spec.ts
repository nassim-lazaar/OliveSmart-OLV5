import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NotificationsTabComponent } from './notifications-tab.component';
import { OliveApiService } from '../core/api.service';
import { NotificationItem } from '../core/models';

const sampleNotifications: NotificationItem[] = [
  {
    id: 'n-1',
    userId: 'u-1',
    parcelId: 'p-1',
    type: 'FORECAST_READY',
    message: 'Prévision terminée pour Olivier Haouz',
    status: 'UNREAD',
    createdAt: '2026-11-01T10:00:00Z',
  },
  {
    id: 'n-2',
    userId: 'u-1',
    parcelId: 'p-2',
    type: 'PLAN_GAP',
    message: 'Écart supérieur à 15%',
    status: 'READ',
    createdAt: '2026-11-02T12:00:00Z',
  },
  {
    id: 'n-3',
    userId: 'u-1',
    parcelId: 'p-3',
    type: 'MISSING_DATA',
    message: 'Données météo manquantes',
    status: 'UNREAD',
    createdAt: '2026-11-03T14:00:00Z',
  },
];

describe('NotificationsTabComponent', () => {
  let fixture: ComponentFixture<NotificationsTabComponent>;
  let component: NotificationsTabComponent;
  let apiMock: { markNotificationRead: jest.Mock; extractErrorMessage: jest.Mock };

  beforeEach(async () => {
    apiMock = {
      markNotificationRead: jest.fn(),
      extractErrorMessage: jest.fn(() => 'Mark failed'),
    };

    await TestBed.configureTestingModule({
      imports: [NotificationsTabComponent],
      providers: [{ provide: OliveApiService, useValue: apiMock }],
    }).compileComponents();

    fixture = TestBed.createComponent(NotificationsTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('notifications', sampleNotifications);
    fixture.detectChanges();
  });

  it('computes unread badge count and toggles between ALL and UNREAD filters', () => {
    expect(component.unreadCount()).toBe(2);
    expect(component.filteredNotifications().length).toBe(3);

    const buttons = fixture.nativeElement.querySelectorAll('.filter-row button');
    expect(buttons[1].textContent).toContain('Non lues (2)');

    buttons[1].click();
    fixture.detectChanges();
    expect(component.filter()).toBe('UNREAD');
    expect(component.filteredNotifications().length).toBe(2);

    buttons[0].click();
    fixture.detectChanges();
    expect(component.filteredNotifications().length).toBe(3);
  });

  it('calls API and emits markedRead when marking a notification as read', async () => {
    apiMock.markNotificationRead.mockResolvedValue({
      ...sampleNotifications[0],
      status: 'READ',
    });
    const emitted: string[] = [];
    component.markedRead.subscribe((id) => emitted.push(id));

    await component.markRead('n-1');
    expect(apiMock.markNotificationRead).toHaveBeenCalledWith('n-1');
    expect(emitted).toEqual(['n-1']);
    expect(component.busyId()).toBeNull();
    expect(component.errorMsg()).toBeNull();
  });

  it('displays error banner when markNotificationRead fails', async () => {
    apiMock.markNotificationRead.mockRejectedValue(new Error('500'));
    await component.markRead('n-1');
    fixture.detectChanges();

    expect(component.errorMsg()).toBe('Mark failed');
    expect(fixture.nativeElement.querySelector('.banner-error')?.textContent).toContain(
      'Mark failed'
    );
  });
});
