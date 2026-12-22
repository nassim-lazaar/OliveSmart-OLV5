import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LoginViewComponent } from './login-view.component';
import { AuthService } from '../core/auth.service';
import { OliveApiService } from '../core/api.service';
import { AuthSession } from '../core/models';

describe('LoginViewComponent', () => {
  let fixture: ComponentFixture<LoginViewComponent>;
  let component: LoginViewComponent;
  let authMock: { login: jest.Mock };
  let apiMock: { extractErrorMessage: jest.Mock };

  beforeEach(async () => {
    authMock = { login: jest.fn() };
    apiMock = { extractErrorMessage: jest.fn((err: unknown) => `ERR:${String(err)}`) };

    await TestBed.configureTestingModule({
      imports: [LoginViewComponent],
      providers: [
        { provide: AuthService, useValue: authMock },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(LoginViewComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('validates empty username or password without calling AuthService', async () => {
    component.username = '   ';
    component.password = 'secret';
    await component.submit();
    fixture.detectChanges();

    expect(authMock.login).not.toHaveBeenCalled();
    expect(component.errorMsg()).toContain('Veuillez renseigner');
    const alert = fixture.nativeElement.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Veuillez renseigner');
  });

  it('emits authenticated session on successful submit', async () => {
    const session: AuthSession = {
      accessToken: 'tok',
      username: 'agronomist1',
      roles: ['AGRONOMIST'],
      parcelIds: [],
    };
    authMock.login.mockResolvedValue(session);

    const emitted: AuthSession[] = [];
    component.authenticated.subscribe((s) => emitted.push(s));

    await component.submit();
    fixture.detectChanges();

    expect(authMock.login).toHaveBeenCalledWith('agronomist1', 'agro123');
    expect(emitted).toEqual([session]);
    expect(component.loading()).toBe(false);
    expect(component.errorMsg()).toBeNull();
  });

  it('displays extracted error message when Keycloak login fails', async () => {
    authMock.login.mockRejectedValue('Invalid credentials');

    await component.submit();
    fixture.detectChanges();

    expect(apiMock.extractErrorMessage).toHaveBeenCalledWith('Invalid credentials');
    expect(component.errorMsg()).toBe('Authentification Keycloak impossible : ERR:Invalid credentials');
    expect(component.loading()).toBe(false);
    expect(fixture.nativeElement.querySelector('.banner-error')?.textContent).toContain(
      'ERR:Invalid credentials'
    );
  });

  it('signs in with a demo account chip and updates form credentials', async () => {
    const session: AuthSession = {
      accessToken: 'tok-ds',
      username: 'datascientist1',
      roles: ['DATA_SCIENTIST'],
      parcelIds: [],
    };
    authMock.login.mockResolvedValue(session);

    const dsAccount = component.demoAccounts.find((a) => a.username === 'datascientist1')!;
    await component.signInAsDemo(dsAccount);

    expect(component.username).toBe('datascientist1');
    expect(component.password).toBe('ds123');
    expect(authMock.login).toHaveBeenCalledWith('datascientist1', 'ds123');
  });
});
