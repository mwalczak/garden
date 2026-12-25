# Garden

Plan a garden and keep its care calendar. People sign in with Google, create their gardens, lay them out on a plan
to scale and keep track of what was planted and what needs doing.

| | | |
|---|---|---|
| [`backend/`](backend) | API: Rust, Axum, SQLx, Postgres 17 | https://garden-api.walczaki.com ([docs](https://garden-api.walczaki.com/docs)) |
| [`frontend/`](frontend) | Web app (in Polish): React, TypeScript, Vite | https://garden.walczaki.com |
| `android/` | Planned; it will use the same API | |

## Concepts

- **Garden**: belongs to one user, who can have several. Everything below belongs to one garden, which the database
  enforces with composite foreign keys.
- **Sharing**: the owner can invite **members** by the address of their Google account (no e-mail is sent); they can
  change everything in the garden, but not share or delete it. The owner can also turn on a **public link**, which shows
  the plan and calendar to anyone, without notes. Turning it off makes that link useless for good.
- **Area**: a rectangle of ground in metres, e.g. the front yard. Each square metre can be painted with a **zone**
  (grass, foil, flowerbed, water…).
- **Species**: the garden's own list of plants to choose from, copied from a default list when the garden is created.
- **Plant**: a species placed on an area: a circle of diameter `spread` centred at (`x`, `y`) metres.
- **Task**: care work with a due date, for the whole garden, an area, a species or one plant. Completing a task with
  `repeat_days` plans the next one that many days after it was done.
- **Calendar**: plantings and tasks in a range of dates, with overdue tasks and the coming repeats.
- **Agent key**: each user has one key for their AI agents, shown in the web app inside a prompt to paste, and can reset
  it. An agent can do everything its user can, except see or reset the key. It follows the
  [guide](backend/skills/garden/SKILL.md), served at `/skills/garden/SKILL.md`; species, plants and tasks have `batch`
  operations for many changes at once, done all together or not at all. Only the key's hash and a copy encrypted with
  the server's `KEY_SECRET` are stored.
- **Report**: an idea or a bug concerning the app itself, sent from `/zglos`. Reports live in
  [PMO](https://github.com/mwalczak/pmo), project `GARDEN`, which also sets what can be reported. The API passes them on
  with its own key (`/v1/reports`), as the signed-in user. The Android app can open `/zglos?platform=android`.

## Development

You need Rust (stable), Node 22 and Postgres (`docker compose -f backend/compose.yaml up -d`).

```sh
cd backend
cp .env.example .env && set -a && . ./.env && set +a
cargo run                                      # http://localhost:8080/docs
cargo test                                     # each test gets its own database, so the role needs CREATEDB
```

```sh
cd frontend
npm install
npm run dev                                    # http://localhost:5173
npm test
```

Sign-in needs `GOOGLE_CLIENT_ID`. Without it, `cargo run -- create-session you@example.com` prints a session token; put it in the
browser's local storage as `garden.session`.

## Deployment

Pushes to `main` run CI. When it passes, **Build and deploy** pushes both images to GHCR and applies `k8s.yaml` to k3s
over SSH (namespace `garden`), and it rebuilds everything weekly for security fixes. The database password and
`KEY_SECRET` are generated on the server on the first deploy. Back up the Postgres volume.

Repository settings → Secrets and variables → Actions:

| Secret | |
|---|---|
| `VPS_HOST`, `VPS_SSH_KEY` | As for the other projects |
| `GOOGLE_CLIENT_ID` | OAuth client of type *Web application*, with `https://garden.walczaki.com` (and `http://localhost:5173`) as authorized JavaScript origins |
| `SEED_OWNER_EMAIL` | Optional. Whose account gets the "Veggie Palace" garden, converted from [ewelinqa/veggie-palace](https://github.com/ewelinqa/veggie-palace) (`backend/seed/veggie-palace.json`). Loaded once, on the first start with this set |
| `PMO_API_URL`, `PMO_API_KEY` | Where reports go: `https://pmo.walczaki.com` and the app key (`pmo_a_…`) from PMO. Without them, reporting is unavailable |

The web app gets an ID token from Google's button and exchanges it for a session at `POST /v1/auth/google`, so no client
secret or redirect URI is used.
