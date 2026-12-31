# Garden

Plan a garden and keep its care calendar. People sign in with Google, create their gardens, lay them out on a plan
to scale and keep track of what was planted and what needs doing.

| | | |
|---|---|---|
| [`backend/`](backend) | API: Rust, Axum, SQLx, Postgres 17 | https://garden-api.walczaki.com ([docs](https://garden-api.walczaki.com/docs)) |
| [`frontend/`](frontend) | Web app (in Polish): React, TypeScript, Vite | https://garden.walczaki.com |
| [`android/`](android) | Android app (in Polish): Kotlin, Compose | [garden.apk](https://github.com/mwalczak/garden/releases/latest/download/garden.apk) |

## Concepts

- **Garden**: belongs to one user, who can have several. Everything below belongs to one garden, which the database
  enforces with composite foreign keys.
- **Sharing**: the owner can invite **members** by the address of their Google account (no e-mail is sent); they can
  change everything in the garden, but not share or delete it. The owner can also turn on a **public link**, which shows
  the plan and calendar to anyone, without notes. Turning it off makes that link useless for good.
- **Area**: a rectangle of ground in metres, e.g. the front yard. Each square metre can be painted with a **zone**
  (grass, foil, flowerbed, water…).
- **Section**: a numbered part of the garden with an optional name, such as "1. Warzywnik": any square metres of its areas,
  each in one section at most, whatever covers them. A plant is in the section its centre is on, so nothing has to be kept in
  step when it is moved. A species can also be put in sections without a place on the plan, and stays in the section of a
  plant deleted from the plan. The plan shows only their numbers; their names are listed under it on the web, and shown when a number is touched on the phone,
  where holding a finger on a section opens it, also over a plant. The public link doesn't show sections.
- **Species**: the garden's own list of plants to choose from, copied from a default list when the garden is created.
- **Plant**: a species placed on an area: a circle of diameter `spread` centred at (`x`, `y`) metres. It may stand for a clump or
  a part of a row, so the apps call it a mark ("znacznik"); how many plants of a species grow in a section is a number of its
  own, given by the user or not at all. So is how many a mark stands for (`plant_count`), shown on it from 2 up; the two are
  never added or worked out from each other.
- **Archive**: a plant no longer in the garden can be archived instead of deleted. It leaves the plan, and keeps its photos,
  the work done, its health history and its planting in the calendar; its open tasks are hidden. It can be brought back to
  where it was. A species can be archived once none of its plants are on the plan; planting or bringing back a plant brings
  back its species. The public link shows nothing of the archive.
- **To identify**: a plant nobody has recognised yet, with a temporary name. Its species is a guess or "Nieznana roślina", which
  the API adds to the list when needed. Once recognised, only that plant gets another species; it keeps its place, photos and
  history. The Android app lists all that wait.
- **Trash**: deleted plants and photos can be brought back for 30 days, with their place and what was about them
  (`backend/src/routes/trash.rs`); then the server deletes them, with the photos' files. What is deleted with its area isn't
  kept. Only the Android app shows it.
- **Water and power** (`backend/src/routes/utilities.rs`): a layer over the plan with taps and other sources, tanks, sprinklers,
  power sockets, and drip lines. A **circuit** has a number of its own, apart from sections, and any number of lines on any areas. A
  `drip` line is where the pipe really runs, a `watered` one the outline of the ground it more or less waters. A tap or tank
  already on the plan as a mark is linked with its point, which is then where the mark is, and goes to the archive or the
  trash and back with it. One request saves many changes together or none. Plants, zones and sections are never changed by
  it. The public link and the web app don't show it.
- **Plan versions**: what the plan looked like (`backend/src/routes/plan_versions.rs`). The server keeps the last state of each month
  in which it changed, and people can save one any time. The Android app compares two of them side by side; looking at them
  never changes the plan. There are none from before December 2026.
- **Task**: care work with a due date, for the whole garden, an area, a species or one plant. Completing a task with
  `repeat_days` plans the next one that many days after it was done.
- **Calendar**: plantings and tasks in a range of dates, with overdue tasks and the coming repeats. A task that is done stays
  on the day it was due, crossed out.
- **A year ago**: under the work of a chosen day is what was done, noticed and planted on the same day of the year before,
  with photos. Work counts on the day it was really done. The public link doesn't show it.
- **Events**: something to remember on a day, with a name, notes and photos, about a plant or the garden: never something to do.
  Added to a day, or while adding or changing photos; a photo is in one event or one task at most, and stays when its event is deleted. The
  public link doesn't show them. Days with photos are framed in the calendar.
- **First signs**: events marked as the first of their kind in a season (the first crocus, the first frost). Those of the same
  name are compared between years: how many days earlier or later each was (`frontend/src/seasons.ts`, Android `data/Seasons.kt`).
- **A year in numbers** (Android, `data/YearSummary.kt`): work done, treatments, new plantings and expenses of a year beside those of
  the year before, worked out from what is written elsewhere, so nothing is stored. Work that is also a treatment or a planting of
  the same day counts once, and so does a cost written both with a tool and with work. Nothing written until then is "no data", not 0.
- **Copy of a garden**: `GET /v1/gardens/{id}/export` gives its owner everything as tables in CSV (in Polish, for people) and one JSON
  with ids (for programs), and lists the pictures (`backend/src/routes/export.rs`). The web (settings, `Copy.tsx`) and Android ("Kopia
  ogrodu", `data/GardenCopy.kt`) fetch those one by one and pack a ZIP themselves, so the server keeps nothing. No keys, public link or
  addresses of people go there. A test fails when a new table of a garden is neither in the copy nor left out on purpose.
- **Season notes**: conclusions for the next season about a plant, a species, an event or the whole garden, each with the year it
  was drawn from. They are read together when the next season is planned, have no date, make no tasks, and stay when what they
  are about is deleted. Important ones can be pinned. The public link doesn't show them.
- **Growing hints**: short examples for the stages of a bed's season, and words for tastes by plant, the same for all gardens
  (`backend/src/hints.rs`). They come with the garden, so that no advice is written in the apps.
- **Bed**: a named place where crops change, such as a raised bed or a part of the greenhouse, with its rectangle once it is
  marked on the plan. Its **crops** say what grew there in which season, as the main crop, before or after it, many at once,
  with days when they are known; those of a later day or year are plans. They can be linked with tasks and events of the
  calendar. Planning one shows what grew there before, and the same species in the garden's `crop_rest_years` (3 at first, set
  under the beds in the web app) is pointed out, and so are crops whose days overlap, but for a
  `companion`, grown with another one on purpose. A species with crops, seeds or harvests can't be deleted, nor an area whose beds have any. The
  public link doesn't show beds.
- **Yearly dates**: what the calendar reminds of on a day of every year, with an icon and notes: never something to do. Each
  garden has its own list, which starts with the "ice saints" of 12–15 May; people change it in the calendar. The public link
  doesn't show them.
- **Month's works**: short hints for a month, shown under its name in the calendar: of one year, or of every year from the
  first one on, ticked off each year anew. They have no day, so they make no tasks and are never overdue. One can be deleted
  from one year, from it and all later ones, or whole; the years that stay keep their ticks. The public link doesn't show them.
- **Sky**: the calendar shows the four main moon phases on their days, the kind of plants its quarter traditionally favours (leaf, fruit,
  root, or no sowing). Days of the phases in `rest_phases` (by default new and full moon) are rest days. What is advised then
  comes with the garden as `moon_advice` (`backend/src/moon.rs`), the same for all gardens. When the garden has a `location`,
  picked by the name of a town, there are also the times of sunrise, sunset, moonrise and moonset. The apps work out the times themselves (`frontend/src/sky.ts`, Android
  `data/Sky.kt`); they are never stored and make no tasks. Towns are looked up in [Open-Meteo](https://open-meteo.com/).
- **Weather**: with a `location`, past days in the calendar show their temperatures, rain and snow, and a day, week or month can
  be compared with the same one in up to 9 years before. It comes from the archive of [Open-Meteo](https://open-meteo.com/)
  (CC BY 4.0, free for non-commercial use), which is worked out by weather models, not measured in the garden. The API
  (`backend/src/weather.rs`) sends it only the position rounded to about 1 km, and keeps the answers in the table `weather`,
  shared by gardens of the same place. The last week is asked for again, since it is still being corrected. A value that isn't
  known is `null`, never 0. The public link doesn't show the weather. The weather now and in the coming week
  (`backend/src/forecast.rs`) comes from the forecast of the same service and is kept for ten minutes, only in memory; the app keeps the last one it got and asks again every hour.
  Any signed-in user can ask for the weather of another town (`/v1/places/weather`), which the app shows for a while without
  moving the garden; the towns looked at often are kept on the phone.
- **Photo**: a picture of one plant, or of a species in general, with the day it was taken, so growth can be followed over
  the years. The API turns it upright, scales it down to 1920 px, enough for the screen of a phone, adds a thumbnail and drops
  the metadata (such as the location). The apps scale it down before sending too, to spare the connection. When its plant is removed, the photo stays with the species. A photo of neither shows the garden in general. It
  can also be added to a task in the calendar, planned or done, and is then seen in both places. When the task is deleted,
  its photos of plants stay and the others go. It can be put in a section too, on its own or next to what it shows; the apps
  suggest the section of a chosen plant, never of a species, which may grow in several. The public link shows no photos.
- **Plant health**: the garden has its own list of **problems** (pests and diseases) and of the user's **products**. An
  **occurrence** is a problem seen on one plant or in a whole section, with how sure the diagnosis is (undetermined,
  suspected, confirmed). When the day it was noticed isn't known, it has only the year, with or without the month, or
  nothing. It has the **treatments** really done and the **checks** of how it went; its status (active, watched, resolved)
  is set by the user and follows the last check. All of it is
  history, so nothing in it is ever overdue; a reminder of a check is an ordinary task linked to the occurrence. When a
  plant is removed, its history stays with the species, and a used up product stays in the history. The public link shows
  none of it.
- **Products**: fertilizers, plant protection products and others the user has, with what is left, the date they are good
  until and the day they were opened. A **homemade** one has a recipe, which stays when it is used up; each time it is made
  again is a **batch**. A product can also be used without any problem, on a plant, a species, a section or the whole garden.
- **Shopping list**: plants, products and accessories to buy. What was bought stays, to be put on the list again. Only the
  Android app shows it.
- **Equipment**: tools and machines, of which only the name is needed, with photos (its own, or `gallery_photo_ids`: those of
  the garden that show it too and stay in the gallery), papers (PDFs and pictures) and the
  **entries** of their history. A task can have an `equipment_id` and a cost: a service to be reminded of, or work done with
  the tool, which is then in its history too. A retired tool keeps everything; deleting one takes its history, photos and
  papers at once. The public link shows none of it. Only the Android app shows it.
- **Seeds**: packets the user has, with a species, a variety, how much is left and the date they are good until, or seeds of their
  own harvest, with photos of both sides of the packet that are only there. Having them plants nothing. Table `seed_packets`.
- **Harvest**: what was picked from a plant or a species on a day, or from one day to another (`last_on`, often added later), with its
  taste in stars and words, how much there was and whether to grow it again;
  weight and pieces only if someone counted. Those of one species and variety are read together. Its photos have its `harvest_id`
  and stay in the gallery as they were.
- **Expense**: a small purchase with its day, amount and category. What the garden cost adds these to the `price` of tools and the
  `cost` of their entries and of tasks (Android `data/YearSummary.kt`); an expense in `tools` of the day its tool was bought is the
  purchase of that tool, and counts once. Its receipt is a photo that is only there. The public link shows none of these three, and
  only the Android app shows them.
- **Forecast**: when the same confirmed problem was noticed on the same plant within 31 days of the same date in two
  seasons in a row, the API proposes to look at the plant two weeks before it may be back. Forecasts are worked out on
  each request (`backend/src/routes/forecasts.rs`); only the decision is stored. Accepting adds one task.
- **Sighting**: an animal seen in the garden ("Mieszkańcy i goście"), with a name, a photo or both, and when: a day, a period of
  whole months (a season of some year, say), seasons of any year (all four are "cały rok") or not known. Its photo is not among
  those of plants. The public link doesn't show it.
- **Chats (MCP)**: Claude, ChatGPT and Claude Code connect to `https://garden-api.walczaki.com/mcp`, and the user agrees and signs in
  with Google (OAuth 2.1 with PKCE, `oauth.rs` and `routes/oauth.rs`). A chat can do everything its user can, except see or give
  access. Its few tools (`routes/mcp.rs`) take the path of an operation and pass it on to the same router, so a new operation works
  there at once; describe it in the [guide](backend/skills/garden/SKILL.md), which chats read too. The rules for chats are in
  [MCP.md](backend/skills/garden/MCP.md). Only descriptions of chats from `chatgpt.com`, `claude.ai` and `claude.com` are read. An
  access token lasts an hour and works only at `/mcp`; a refresh token works once, and one that comes back later ends the
  connection. Only their hashes are stored. Files are sent to a sealed address that works for 15 minutes. The web app shows
  the connected chats at `/agent` and ends their access.
- **Agent key**: the older way: each user has one key for their AI agents, shown at `/agent` inside a prompt to paste, and can
  reset it. It allows the same as a chat. The guide is served at `/skills/garden/SKILL.md`; species, plants and tasks have `batch`
  operations for many changes at once, done all together or not at all. Only the key's hash and a copy encrypted with
  the server's `KEY_SECRET` are stored.
- **Report**: an idea or a bug concerning the app itself, sent from `/zglos`. Reports live in
  [PMO](https://github.com/mwalczak/pmo), project `GARDEN`, which also sets what can be reported. The API passes them on
  with its own key (`/v1/reports`), as the signed-in user. The Android app opens `/zglos?platform=android`.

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

```sh
cd android                                     # needs the Android SDK and JDK 21
./gradlew testDebugUnitTest                    # also draws the screens to app/build/screenshots
./gradlew installDebug -PapiUrl=https://…      # the API to use, by default the real one
```

## Android app

The phone is for the garden itself: what to do today, taking photos and looking things up. A bar at the bottom leads to
Start (the weather, today's work, what can be added, memories), the plan, the plants, the gallery and the rest of the app; only screens that need all the room hide it.
Each tab is found as it was left. The list and the calendar share the chosen day and its panel (`ui/DayPanel.kt`). Forms are
made with `EditSheet` (`ui/Forms.kt`), which has the buttons, says what is missing and asks before changes are given up.
Work is shown as a list or as a calendar, which has the month's work, coming repeats and
plantings; both go from day to day with arrows or a swipe. Days with photos are framed, and show them. Photos being added or
changed can be put in an event of the calendar; a new one waits on the phone with its photos until there is a connection.

Without a connection the app shows the garden as last loaded. New tasks, events, season notes and problems found, and work ticked
off, wait in `filesDir/changes`, one file each (`data/Changes.kt`), and are laid over the garden on screen. They are sent in order
once there is a connection, before the photos; each has its `id` from the start, so the API keeps it once however many times it
arrives. What the API refuses, or work that someone else has done on another day or deleted, stays on the "Do wysłania" page until
the user decides. Changing and deleting what the server has needs a connection, so that nobody's changes are overwritten.
Every list that can be searched has the same bar (`FilterBar` in `ui/Filters.kt`): words, and a panel at the bottom whose filters
work together. The gallery and the journal share theirs (`PhotoFilter`): season, year, section, plant and words of names and notes. The season of a photo
comes from the day it was taken, by whole months (spring is March to May), and isn't kept anywhere.

Painting zones and arranging areas stay in the web app. Wide areas are shown upright, and a new plant or a bed is placed by
moving the plan under a fixed mark. The plan can fill the screen. No gesture moves plants until editing is turned on; then they
are dragged, and saved or given up together; "Cofnij" takes back the last change of any of these drafts (`Steps` in `ui/Undo.kt`), a whole gesture at once. Sections are marked with a finger: while it marks, two fingers move the plan. On a
species' page it is put in sections, one row for each, and its places on the plan are pointed out separately; sections it has
photos from are only suggested.

The magnifier searches the whole garden at once (`data/Search.kt`); a new kind of record is to be added there too.

What isn't a plant isn't called one: words that depend on it come from `Sort` in `data/Sort.kt`.

Species and photos can have a star, which is the user's own, and plants, photos and entries of the journal can have tags, shared by
all who manage the garden (`data/Marks.kt`, `routes/marks.rs` in the API). Both are among the filters.

Water and power are layers of the plan, switched on separately in *Warstwy* (`ui/Utilities.kt`). They are drawn over a grey plan
(`quiet` of `PlanCanvas`), with a legend, and a chosen circuit stands out. The panel under the plan can be folded without the layer. A circuit's number is written inside its outline, where there is room (`WaterLine.spots`). Changes are kept on the screen until they are saved,
all in one request, or given up. New lines are touched point by point; in a chosen one points are dragged, also new ones between
them.

The app reads the Rain Bird controller (*Nawadnianie*) and the GARDENA mower (on its card in the equipment) straight from the
phone in the home Wi-Fi, without the API (`data/HomeDevices.kt`, `RainBird.kt`, `Mower.kt`). It only asks questions: nothing
is started, stopped or rescheduled. In the background they are read, about every 15 minutes, only when a notification about them
is chosen. Only home addresses are accepted, a device's
certificate is remembered at the first connection, and passwords are kept encrypted on the phone until signing out. Which
circuits a section of the controller waters is chosen by the user and kept on the phone too. A gateway is kept also without a
mower, which may be off for the winter, and is looked for in the network when it no longer answers at its address; the password
goes only to the one with the remembered certificate.

Notifications (`notices/`) are worked out by the phone itself, without a push service. Everything is off until chosen under
*Więcej → Powiadomienia*, per user and garden. `Planner.kt` says what to tell and when, from the garden, the forecast, the
choices and the user's own reminders, and every notice has an id by which it is told only once. `Notifier.kt` shows it, sets an
alarm for the next one, and has Android wake it every hour to refresh the garden, the forecast and the newest version. What
happened to a device is known only from its own two readings (`AtHome.kt`); silence never means that something has ended. The
choices, reminders and history stay on the phone in `files/notices`. Signing out clears the history and the readings, but not the
reminders.

Photos can be taken with the last one shown through, to get the same frame, or imported from the gallery with the date
stored in the file. They are saved on the phone first and sent when there is a connection. Photos picked from the phone are first
compared with all of the garden's by what they look like (`data/LookAlikes.kt`), and the user decides about each copy.

*Importuj zdjęcia z telefonu* in the menu brings many at once, picked one by one (which needs no permission) or as a whole
album. They are looked through first, and saved in groups, each of one plant, of work in the calendar or of the garden in
general. A photo that looks like one of the garden's, or like another picked with it, is marked as a possible duplicate and
asked about before saving (`data/Import.kt`). Photos shared from another app, e.g. the phone's gallery, come to the same screen
(`data/Shared.kt`), and once they are saved or given up, that app is shown again. *Galeria* at the top of the screen shows all photos by year and month, and a
month's name opens it in the calendar. Two of them can be laid on each other and compared (`ui/Compare.kt`). They can be
narrowed to a section, and many put in one at once.

*Dziennik ogrodu*, opened from the top bar, joins, day by day, the work done, events, plant health, plantings, animals and photos (`data/Journal.kt`).
Nothing is written there: each entry opens where it comes from.

*Do identyfikacji* lists the plants that nobody has recognised, *Kosz* what was deleted, and *Historia planu* the saved plans.
Two plans are compared with one camera (`PlanCamera`), so they always have the same scale.

*Tryb ogrodowy* in *Więcej* turns the **garden mode** on, for full sun: more contrast (`ui/Theme.kt`) and everything 15% larger, which
`MainActivity` does by overriding the screen's density, so that it also works in sheets and dialogs. In it, short texts may take
two lines (`shortText`) instead of being cut.

Screens use `Text` and `SnackbarHost` of `ui/Text.kt`, not of Material: they keep one-letter words such as "w" with the next one.

*Zdrowie* has the pests and diseases, treatments, checks and products (see "Plant health"). A planned check is ticked off
by writing down its result. Photos of symptoms and labels are kept apart from those that show how a plant grew,
which are in its *Galeria*. The descriptions of photos of a label begin with *Przód etykiety* or *Tył etykiety*, which is how the
app knows the front, shown on the list of products. Products good for no longer than 30 days are also on *Start*
(`ui/Products.kt`). *Więcej* has the shopping list.

*Bank nasion*, *Zbiory i smaki* and *Koszty ogrodu* in *Więcej* are only in this app. Seeds (`ui/Seeds.kt`) open a planned sowing or a
shopping item, but saving them plants nothing. A harvest (`ui/Harvests.kt`) is also written down from a plant's card or from a photo,
which is linked, not copied; without a connection it waits on the phone like a photo does. Harvests are read as an album, and one that
lasted belongs to the year of its first day. The costs (`data/Purchases.kt`) add up small
purchases, the prices of tools, services and work, each once: a purchase linked with a tool on the day it was bought replaces its price.

The timeline of beds (`data/CropTimeline.kt`, `ui/CropTimeline.kt`) works out whether a crop is planned, growing or finished, when a bed
is free and which crops overlap. Its warnings explain and never stop saving. The hints in its form and
the words for tastes come from the garden's `growing_hints`; the conclusions shown there are those of the plant's last earlier season
and the pinned ones.

*Sprzęt i narzędzia* in *Więcej* is the list of tools and machines (`ui/Equipment.kt`). The history of one is what was written
down in it and the done tasks it was chosen in. The end of a warranty is worked out for the calendar from its date, and is on
*Start* for the last 30 days; a service is an ordinary task. A document is fetched to the cache when it is opened and handed to
another app, which can read only that file; the cache is emptied when the app starts and on signing out. A photo of it is taken
with the camera, and then shows only the tool, or is chosen in the garden's gallery and stays there too.

The menu's *Mieszkańcy i goście* has the animals seen in the garden. They are saved straight to the server, so adding one
needs a connection.

All screens share one look: the sizes of letters and gaps are in `ui/Theme.kt`, and titles with their main action, buttons,
switches, separators and bottom panels in `ui/Common.kt`, `ui/Filters.kt` and `ui/Sheet.kt`. A test (`everything fits…` in
`ScreensTest.kt`) goes through the screens on a narrow phone, in large letters and full sun, looking for cut text.

Pushes to `main` that change `android/` run the **Android** workflow, which tests the app, starts it on an emulator and publishes it as a GitHub
release. While it is on the screen, the app looks there for newer builds every few minutes and offers to install them.

After an update, the app shows **what is new** since the last version its user saw (not after a fresh install); the menu's
*Co nowego* lists everything. The log is [`changelog.json`](android/app/src/main/assets/changelog.json). Every push that
changes something for the app's users adds an entry to it, in the same commit:

- at the end of the file, with the next `id` (never change the `id` of an entry that was released: phones remember the
  last one shown) and today's date;
- in Polish, in the user's words: what they can do now and where to find it, not how it was done.

A push that users would not notice (a refactoring, a test) needs no entry, and its update then shows nothing.

The signing key is made on the first run and kept on the server, in the secret `garden-android-signing` (namespace
`garden`). **Back it up**: with another key, updates don't install until the app is removed. Google signs people in only
to an app it knows, so the Google Cloud project that has the web client also needs an OAuth client of type *Android*
with package `com.mwalczak.garden` and the SHA-1 that the workflow shows in its summary. The app itself uses the web
client's ID, which it gets from the API.

To save the key, keep the file this makes in a password manager (it holds the key and its password). To put it back on a
new server, before the Android workflow runs there and makes another key: `kubectl create -f garden-klucz.yaml`.

```sh
ssh debian@garden.walczaki.com "KUBECONFIG=~/.kube/config kubectl -n garden get secret garden-android-signing -o yaml | grep -vE 'resourceVersion:|uid:|creationTimestamp:'" > garden-klucz.yaml
```

## Deployment

Pushes to `main` run CI. When it passes, **Build and deploy** pushes both images to GHCR and applies `k8s.yaml` to k3s
over SSH (namespace `garden`), and it rebuilds everything weekly for security fixes. Plain http is redirected to
https by a Traefik middleware, which also limits what one address can ask of the API, and the deploy checks both
addresses. The database password and
`KEY_SECRET` are generated on the server on the first deploy.

Repository settings → Secrets and variables → Actions:

| Secret | |
|---|---|
| `VPS_HOST`, `VPS_SSH_KEY` | As for the other projects |
| `GOOGLE_CLIENT_ID` | OAuth client of type *Web application*, with `https://garden.walczaki.com` (and `http://localhost:5173`) as authorized JavaScript origins, and `https://garden-api.walczaki.com/oauth/google` as an authorized redirect URI, for chats |
| `SEED_OWNER_EMAIL` | Optional. Whose account gets the "Veggie Palace" garden, converted from [ewelinqa/veggie-palace](https://github.com/ewelinqa/veggie-palace) (`backend/seed/veggie-palace.json`). Loaded once, on the first start with this set |
| `PMO_API_URL`, `PMO_API_KEY` | Where reports go: `https://pmo.walczaki.com` and the app key (`pmo_a_…`) from PMO. Without them, reporting is unavailable |

The web app gets an ID token from Google's button and exchanges it for a session at `POST /v1/auth/google`. Chats get
an ID token too, sent by Google to the redirect URI, so no client secret is used.

## Backups

Every night at 3:30 (Warsaw) the CronJob `backup` copies the database and the photos to two
[restic](https://restic.net) repositories and checks them:

- `/mnt/backup/garden` on the server's second disk, for mistakes, bad updates and a failure of the system disk,
- `garden` in the bucket `walczaki-backup` in Cloudflare R2, encrypted, for when the whole server is lost.

Each keeps 14 daily, 8 weekly, 12 monthly and 10 yearly copies. Unchanged photos take no extra space.
The secrets kept in Kubernetes (`KEY_SECRET`, the Android signing key) are not in the copies.

The keys to R2 and the password of the copies there are in the secret `backup-r2`, made by hand in each namespace and kept
in Mat's password manager: **without the password the copies in R2 can't be read**. Without the secret, only the copy on
the server is made. To make it (on a new server with the same password as before):

```sh
kubectl -n garden create secret generic backup-r2 \
  --from-literal=R2_URL=s3:https://<ACCOUNT_ID>.r2.cloudflarestorage.com/walczaki-backup \
  --from-literal=AWS_ACCESS_KEY_ID=… --from-literal=AWS_SECRET_ACCESS_KEY=… --from-literal=RESTIC_PASSWORD=…
```

The workflow **Backups** fails when the last good copy is over a day old, so GitHub sends an e-mail. Started by hand, it
makes a copy right away.

The disk is mounted at `/mnt/backup` by its line in `/etc/fstab`, and other projects can use it too. When it isn't
mounted, copies fail instead of filling the system disk. A new server needs such a disk and the directory
`/mnt/backup/garden` (`sudo mkdir`) before its first copy.

To restore, on the server:

```sh
kubectl -n garden create job --from=cronjob/backup before-restore     # keep the present state too
kubectl -n garden wait --for=condition=complete job/before-restore --timeout=1h
kubectl -n garden logs job/before-restore                             # lists the copies: pick an ID

kubectl -n garden scale deployment/api --replicas=0
kubectl -n garden wait --for=delete pod -l app=api
kubectl -n garden create job --from=cronjob/restore restore --dry-run=client -o yaml |
  sed 's/value: latest/value: 1a2b3c4d/' | kubectl apply -f -         # the ID; `latest` would be the copy just made
kubectl -n garden wait --for=condition=complete job/restore --timeout=1h
kubectl -n garden scale deployment/api --replicas=1
kubectl -n garden delete job before-restore restore
```

To take the copy from R2, where the IDs differ, also add `-e 's/value: server/value: r2/'` to `sed` (and `-e` before the
other expression). The job `before-restore` lists the copies of both. On a new server skip that job and take
`latest`, before the first nightly copy.

The database is replaced whole or not at all. Photos from the copy are put back, and newer files stay on the disk.
