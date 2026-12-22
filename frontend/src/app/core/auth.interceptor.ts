import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { AuthService } from './auth.service';
import { environment } from '../../environments/environment';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const session = auth.session();

  // Only attach Bearer JWT to requests targeting our API Gateway (never to Keycloak token endpoint)
  const isGatewayRequest =
    req.url.startsWith(environment.apiGatewayUrl) || req.url.startsWith('/api/');

  if (session?.accessToken && isGatewayRequest && !req.headers.has('Authorization')) {
    const cloned = req.clone({
      setHeaders: {
        Authorization: `Bearer ${session.accessToken}`,
      },
    });
    return next(cloned);
  }

  return next(req);
};
