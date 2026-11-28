import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { DashboardApi } from './dashboard-api';
import { Session } from './session';

/**
 * Opens the dashboard only with a session: a 401 shows the sign-in page. Any other failure (for example a 502
 * during a restart) opens the dashboard, which then shows that the service cannot be reached.
 */
export const signedInGuard: CanActivateFn = () => {
  const api = inject(DashboardApi);
  const session = inject(Session);
  const router = inject(Router);
  return api.me().pipe(
    map((me) => {
      session.signedIn(me.login);
      return true;
    }),
    catchError((error: unknown) =>
      of(
        error instanceof HttpErrorResponse && error.status === 401
          ? router.parseUrl('/sign-in')
          : true,
      ),
    ),
  );
};
