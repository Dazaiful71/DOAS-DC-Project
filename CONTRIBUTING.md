# Contributing

Thanks for helping out. A few things keep changes easy to review.

## Getting set up

```bash
cp .env.example .env
./manage.sh up          # the whole stack at http://localhost
```

For front-end work with hot reload, keep the stack running and start Vite next to it; it proxies `/api` and `/ws` to nginx:

```bash
cd frontend && npm install && npm run dev   # http://localhost:5173
```

After backend changes, `./manage.sh rolling` rebuilds and swaps the nodes one at a time.

## Before you open a pull request

- `./manage.sh test` passes (backend unit tests and the front-end build). CI runs the same checks plus a full image build.
- New marketplace rules go in `BidEngine` (pure functions, no Spring) with a unit test.
- Schema changes are a new Flyway migration in `backend/src/main/resources/db/migration`, never an edit to an existing one. Keep them backward compatible so a rolling deploy works.
- Anything that must happen exactly once across the cluster runs on the coordinator and checks `election.isLeaderWithLease()` first.
- Every AI feature needs a rule-based fallback that works without an API key.
- User-facing text is plain, specific and in sentence case. Money is formatted with `Money.inr`.

## Commits and pull requests

- One logical change per pull request, with a description of what changed and how you checked it.
- Screenshots for UI changes.
- Never commit `.env`, keys or real user data.

## Reporting problems

Open an issue with what you did, what you expected and what happened. For anything security-related, please use GitHub's private vulnerability reporting on this repository instead of a public issue.
