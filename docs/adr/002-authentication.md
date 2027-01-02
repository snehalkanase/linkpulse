# ADR-002: Authentication (short-lived JWT access token + rotating refresh cookie)

- **Status:** Accepted
- **Date:** 2026-12-21
- **Implemented in:** Phase 1 (password hashing, access tokens, refresh tokens, security rules)

## Context

LinkPulse has two kinds of client:

- **The Next.js web app**, used in a browser.
- **Scripts and integrations**, which call the API directly. These come later, with API keys.

The current prototype returns a placeholder token that nothing checks. Every endpoint is therefore open, and no endpoint knows who is calling. Real authentication is a precondition for the tenancy model in [ADR-001](001-tenancy-model.md), which takes the user only from a verified token.

What the design has to deliver:

- **Stateless request checks.** Authenticating a request needs no session lookup, so the API can run as several instances without sticky sessions.
- **Revocable sessions.** Logout, password reset and stolen tokens can end a session.
- **Theft detection.** A stolen long-lived credential is noticed and shut down.
- **Browser-safe storage.** A script injected into the page (XSS) cannot steal a long-lived credential.

## Decision

### Passwords

- Passwords are hashed with Spring Security's `DelegatingPasswordEncoder`:
  - Argon2id for new hashes;
  - `{bcrypt}` is still accepted;
  - a hash in an older format is upgraded at the user's next successful login.
- Existing stored passwords are hashed by a Java Flyway migration.
- Login returns the same error for an unknown email and a wrong password, and is rate-limited per IP and per email.

### Access token: a JWT that expires after 15 minutes

- Signed with **RS256**. The `kid` header names the signing key, so keys can be rotated.
  - Production loads the key pair from environment variables (PEM).
  - The dev profile generates one at startup if none is configured.
- Claims are kept small: `sub` (user id), `sid` (session, which is the refresh-token family), `org`, and coarse `roles`.
- Validated by Spring Security's OAuth2 resource server. Sessions are stateless (`SessionCreationPolicy.STATELESS`).
- Failures return RFC 9457 `problem+json`: **401** when there is no valid token, **403** when access is not allowed.
- Role claims are *hints* only. Authorization for workspace data checks memberships in the database or a short-lived cache (ADR-001). So a removed member loses access right away, not after the token expires.
- **In the browser** the access token lives in memory only, never in `localStorage` or `sessionStorage`. It is sent as `Authorization: Bearer …`.

### Refresh token: opaque, rotating, in an HttpOnly cookie

- A random 256-bit value. **Only its SHA-256 hash is stored**, in `refresh_tokens`: `id`, `user_id`, `family_id`, `token_hash`, `expires_at`, `revoked_at`, `replaced_by`, `user_agent`, `created_at`.
- Valid for **30 days**.
- Sent in a cookie with `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`. Page scripts can't read it, and the browser sends it only to the auth endpoints.
- **Rotated on every use.** `POST /api/v1/auth/refresh` issues a new refresh token and access token, and marks the old token as replaced by the new one.
- **Reuse detection:** presenting a token that has already been replaced or revoked revokes its whole **family**, meaning every token descended from that login. The user must sign in again. A stolen token can therefore be used at most until either the thief or the real user refreshes next.
- `POST /api/v1/auth/logout` revokes the family and clears the cookie.
- A password reset revokes all of the user's families (see below).

### Email verification

- A new account is logged in right away, but **can't create links** until its email address is confirmed. Otherwise anyone could publish links under someone else's address. Whether it is confirmed is read from the database, so it counts at once.
- Sign-up emails a link with a random 256-bit token. **Only its SHA-256 hash is stored**, in `user_tokens`. The token works once, for 24 hours, and a newer one replaces it.
- `POST /api/v1/auth/verify-email` takes the token and needs no login, because people often read their email on another device.
- `POST /api/v1/me/verification-email` sends the email again. It is rate-limited like logins.
- The email contains nothing the user typed, because anyone can sign up with someone else's address.
- If the email can't be sent, the account still exists, and the user can ask for another one.
- Accepting an invitation confirms the address too, because its link was only sent there (ADR-001).

### Password reset

- `POST /api/v1/auth/password-reset` takes an email address and **always answers 202**, before anything is looked up or sent. Neither the answer nor its timing tells whether there is an account. It is rate-limited like logins.
- The link in the email contains a token like the one for email verification, but it works for only **30 minutes**.
- `POST /api/v1/auth/password-reset/confirm` takes the token and the new password. It revokes all of the user's refresh families, so every device has to log in again. A login with the old password at the same moment doesn't survive either.
- As after a logout, access tokens that were already issued stay valid until they expire, at most 15 minutes.
- A reset also confirms the email address. So the owner of an address can take over an account that someone else created with it.

### Password change

- `POST /api/v1/me/password` takes the current and the new password, from someone who is logged in. Without the current one, anybody at an unlocked laptop could take over the account. It is rate-limited like logins.
- It revokes all of the user's refresh families **except the one in use**, so every other device has to log in again. Access tokens that were already issued stay valid, as after a reset.
- A password reset link that is still open stops working, because someone else may have asked for it.
- A wrong current password is a 400 and not a 401, which would tell the web app that the session has ended.

### Public endpoints

Everything requires authentication except:

- the redirect (`GET /{code}`);
- `/api/v1/auth/**`;
- `POST /api/v1/invitations/{token}/accept`;
- `/actuator/health`;
- Swagger, in the dev profile only.

A test enforces this list. CORS is configured centrally: only the web app's origin is allowed, with credentials.

### Later: API keys for integrations

- Format `lp_live_<prefix>_<secret>`. Each key is scoped to a workspace and to permissions such as `links:write` or `analytics:read`.
- A key is looked up by its prefix, and its SHA-256 hash is compared in constant time.
- Keys can be revoked and can expire.

## Consequences

**Positive**
- Most requests are verified with only a signature check, so API instances scale horizontally.
- An XSS bug can't steal a long-lived credential. Theft of a refresh token is detected through reuse.
- `SameSite=Strict` plus the path limit block CSRF on the cookie. Bearer-token API calls aren't exposed to CSRF at all.
- Standard Spring Security components are used, so there is no home-made crypto or token parsing.

**Negative / costs**
- **After logout, an access token stays valid until it expires, at most 15 minutes.** This is accepted for now. If it becomes a problem, a Redis deny-list keyed by `sid` can close the gap.
- An access token held only in memory is lost on page reload. The web app calls `/auth/refresh` at startup, which adds one request per page load.
- Rotating means a database write on every refresh. Two tabs refreshing at once can look like reuse. The web app must coordinate refreshes across tabs (single-flight), or the server can allow a few seconds' grace for the immediately previous token.
- Key management is now an operational task: storing, rotating and publishing the signing keys.

## Alternatives considered

- **Server-side sessions (`JSESSIONID`).** Simple and revocable at once, but every request needs a shared session store, cookie auth needs CSRF tokens on every write, and it doesn't suit API clients. Rejected.
- **Long-lived JWT without refresh tokens.** Can't be revoked, and a leaked token works until it expires. Rejected.
- **Storing tokens in `localStorage`.** Any XSS bug could read them. Rejected.
- **HS256 with a shared secret.** Simpler, but every service that verifies tokens would also be able to mint them, and `kid`-based rotation is awkward. Rejected in favour of RS256. EdDSA is an option later.
- **An external identity provider** (Keycloak, Auth0, Cognito). Less code to own, but it adds a service to run or pay for, and hides the parts this project means to show: token rotation and reuse detection. Can be revisited for enterprise SSO.
