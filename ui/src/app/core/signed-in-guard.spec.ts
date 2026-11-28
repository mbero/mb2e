import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, UrlTree, provideRouter } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { Session } from './session';
import { signedInGuard } from './signed-in-guard';

describe('signedInGuard', () => {
  let http: HttpTestingController;

  const run = (): Promise<boolean | UrlTree> => {
    const result = TestBed.runInInjectionContext(() =>
      signedInGuard(null as never, null as never),
    ) as Observable<boolean | UrlTree>;
    return firstValueFrom(result);
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('opens the dashboard with a session and keeps the login', async () => {
    const answer = run();
    http.expectOne('/api/me').flush({ login: 'me' });
    expect(await answer).toBe(true);
    expect(TestBed.inject(Session).login()).toBe('me');
  });

  it('shows the sign-in page only for a 401', async () => {
    const answer = run();
    http.expectOne('/api/me').flush({}, { status: 401, statusText: 'Unauthorized' });
    const target = await answer;
    expect(target instanceof UrlTree && TestBed.inject(Router).serializeUrl(target)).toBe(
      '/sign-in',
    );
  });

  it('opens the dashboard when the service cannot be reached', async () => {
    const answer = run();
    http.expectOne('/api/me').flush({}, { status: 502, statusText: 'Bad Gateway' });
    expect(await answer).toBe(true);
  });
});
