import { type ReactNode, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { Garden, Plant, Species, Task } from '../api'
import { fullDay, toDay } from '../dates'
import { useGarden } from '../garden'
import { findPlant, kindOf, placeOf, plantName, speciesName } from '../health'
import { markCount, PLANT_KINDS, plantCount } from '../labels'
import { SeasonNotes } from '../SeasonNotes'
import { SpeciesSectionsDialog } from '../Sections'
import { knownPlants, plantsIn, sectionName, sectionOf, sectionsOf } from '../sections'
import { ConfirmButton, Dialog, Loading, useAction, useToast } from '../ui'

const dayOf = (moment: string) => toDay(new Date(moment))

/** What a history is about: one plant, or a species in the archive. */
type Subject = { plant: Plant; species?: undefined } | { species: Species; plant?: undefined }

/** Plants of the garden, and the archive of those no longer in it. */
export function PlantsPage() {
  const { garden, reload, calls } = useGarden()
  const { busy, run } = useAction()
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const asked = findPlant(garden, params.get('roslina'))
  const [history, setHistory] = useState<Subject | null>(asked ? { plant: asked } : null)
  const [notesOf, setNotesOf] = useState<Species | null>(null)
  const [placing, setPlacing] = useState<Species | null>(null)
  const inArchive = params.get('widok') === 'archiwum'

  const of = (plants: Plant[], species: Species) => plants.filter((p) => p.species_id === species.id)
  // In a section it grows in the garden too, also without a place on the plan.
  const planted = garden.species.filter((s) => of(garden.plants, s).length > 0 || (!s.archived_at && s.section_ids.length > 0))
  const unplanted = garden.species.filter((s) => !s.archived_at && !planted.includes(s))
  const archived = garden.species.filter((s) => s.archived_at || of(garden.archived_plants, s).length > 0)

  const act = async (action: () => Promise<unknown>, done: string) => {
    if (await run(action)) toast(done)
    // Also after a failure: a part of it may have been saved.
    await reload()
  }
  const archiveSpecies = (species: Species) =>
    act(async () => {
      await calls.archivePlants(of(garden.plants, species).map((p) => p.id), true)
      await calls.archiveSpecies(species.id, true)
    }, `Przeniesiono do archiwum: ${species.name}.`)
  // Its species comes back with them.
  const restoreAll = (species: Species) =>
    act(() => calls.archivePlants(of(garden.archived_plants, species).map((p) => p.id), false), `Wróciły na plan: ${species.name}.`)

  return (
    <main className="page">
      <h2>Rośliny</h2>
      <div className="buttons" role="group" aria-label="Lista">
        <button aria-pressed={!inArchive} onClick={() => setParams({})}>Moje rośliny</button>
        <button aria-pressed={inArchive} onClick={() => setParams({ widok: 'archiwum' })}>Archiwum roślin</button>
      </div>
      {inArchive ? (
        <>
          <p className="hint">
            Rośliny, których już nie ma w ogrodzie. Nie widać ich na planie, a ich zdjęcia, zabiegi i choroby zostają tutaj i w kalendarzu.
          </p>
          {archived.length === 0 && <p>Archiwum jest puste. Roślinę przeniesiesz do niego z listy „Moje rośliny” albo z planu.</p>}
          <ul className="plant-list">
            {archived.map((s) => {
              const plants = of(garden.archived_plants, s)
              return (
                <Row key={s.id} species={s} about={[plants.length > 0 && `${markCount(plants.length)} w archiwum`, !s.archived_at && 'gatunek jest na liście'].filter(Boolean).join(', ')}>
                  <div className="buttons">
                    <Link className="button" to={`../zdjecia?gatunek=${s.id}`} relative="path">Galeria gatunku</Link>
                    <button onClick={() => setHistory({ species: s })}>Historia gatunku</button>
                    {s.archived_at && (
                      <button disabled={busy} onClick={() => act(() => calls.archiveSpecies(s.id, false), `Przywrócono na listę: ${s.name}.`)}>
                        {plants.length > 0 ? 'Przywróć sam gatunek' : 'Przywróć'}
                      </button>
                    )}
                    {plants.length > 1 && <button disabled={busy} onClick={() => restoreAll(s)}>Przywróć wszystkie</button>}
                    {plants.length === 0 && (
                      <ConfirmButton confirm="Usunąć na zawsze?" disabled={busy} onConfirm={() => act(() => calls.deleteSpecies(s.id), `Usunięto: ${s.name}.`)}>Usuń</ConfirmButton>
                    )}
                  </div>
                  <ul className="entries">
                    {plants.map((p) => (
                      <PlantRow key={p.id} garden={garden} plant={p} onHistory={() => setHistory({ plant: p })}>
                        <button disabled={busy} onClick={() => act(() => calls.archivePlants([p.id], false), 'Roślina wróciła na plan.')}>Przywróć</button>
                        <ConfirmButton confirm="Usunąć? Przez 30 dni można przywrócić z kosza w aplikacji na telefon." disabled={busy} onConfirm={() => act(() => calls.deletePlant(p.id), 'Usunięto. Zdjęcia zostały przy gatunku.')}>Usuń</ConfirmButton>
                      </PlantRow>
                    ))}
                  </ul>
                </Row>
              )
            })}
          </ul>
        </>
      ) : (
        <>
          {planted.length === 0 && <p className="hint">Na planie jeszcze nic nie rośnie.</p>}
          <ul className="plant-list">
            {planted.map((s) => {
              const plants = of(garden.plants, s)
              const sections = sectionsOf(garden, s)
              const outside = plants.filter((p) => !sectionOf(garden, p)).length
              return (
                <Row key={s.id} species={s} about={`${plants.length > 0 ? `${markCount(plants.length)} na planie` : 'bez miejsca na planie'}, ${plantsText(garden, s)}`}>
                  {sections.length > 0 && (
                    <ul className="grows-in" aria-label="Gdzie rośnie">
                      {sections.map((section) => (
                        <li key={section.id}>{sectionName(section)}: {marksText(plantsIn(garden, section).filter((p) => p.species_id === s.id).length)}, liczba roślin: {knownPlants(s, section.id) ?? 'nie podano'}</li>
                      ))}
                      {outside > 0 && <li>Poza strefami: {markCount(outside)}</li>}
                    </ul>
                  )}
                  <div className="buttons">
                    <Link className="button" to={`../zdjecia?gatunek=${s.id}`} relative="path">Galeria gatunku</Link>
                    {plants.length > 0 && <Link className="button" to={`..?gatunek=${s.id}`} relative="path">Pokaż na planie</Link>}
                    <button onClick={() => setPlacing(s)}>Strefy i liczba roślin</button>
                    <button onClick={() => setNotesOf(s)}>Wnioski na sezon</button>
                    <ConfirmButton confirm={plants.length > 0 ? `Przenieść: ${markCount(plants.length)}?` : 'Przenieść do archiwum?'} disabled={busy} onConfirm={() => archiveSpecies(s)}>Przenieś do archiwum cały gatunek</ConfirmButton>
                  </div>
                  <ul className="entries">
                    {plants.map((p) => (
                      <PlantRow key={p.id} garden={garden} plant={p} onHistory={() => setHistory({ plant: p })}>
                        <button disabled={busy} onClick={() => act(() => calls.archivePlants([p.id], true), 'Przeniesiono do archiwum.')}>Przenieś do archiwum</button>
                      </PlantRow>
                    ))}
                  </ul>
                </Row>
              )
            })}
          </ul>
          {unplanted.length > 0 && (
            <details className="unplanted">
              <summary>Na liście, ale nie na planie ({unplanted.length})</summary>
              <ul className="entries">
                {unplanted.map((s) => (
                  <li key={s.id} className="entry">
                    <span className="entry-icon">{s.emoji}</span>
                    <span>{s.name}</span>
                    <button onClick={() => setPlacing(s)}>Dodaj do strefy</button>
                    <button disabled={busy} onClick={() => archiveSpecies(s)}>Przenieś do archiwum</button>
                  </li>
                ))}
              </ul>
            </details>
          )}
        </>
      )}
      {placing && <SpeciesSectionsDialog species={placing} onClose={() => setPlacing(null)} />}
      {notesOf && (
        <Dialog title={speciesName(garden, notesOf.id)} onClose={() => setNotesOf(null)}>
          <SeasonNotes about={{ species_id: notesOf.id }} />
        </Dialog>
      )}
      {history && (
        <Dialog title={history.plant ? plantName(garden, history.plant.id) : speciesName(garden, history.species.id)} onClose={() => setHistory(null)}>
          <History {...history} />
        </Dialog>
      )}
    </main>
  )
}

const marksText = (n: number) => (n > 0 ? markCount(n) : 'bez miejsca na planie')

/** How many plants of a species there are, as far as the user said. */
function plantsText(garden: Garden, species: Species): string {
  const known = species.plant_counts.reduce((sum, c) => sum + c.count, 0)
  if (known === 0) return 'liczba roślin: nie podano'
  const everywhere = sectionsOf(garden, species).every((s) => knownPlants(species, s.id) !== null)
    && garden.plants.every((p) => p.species_id !== species.id || sectionOf(garden, p))
  return everywhere ? plantCount(known) : `co najmniej ${plantCount(known)}`
}

function Row({ species, about, children }: { species: Species; about: string; children: ReactNode }) {
  return (
    <li>
      <details>
        <summary>
          <span>{species.emoji}</span> {species.name}{' '}
          <small>{[PLANT_KINDS[species.kind].label, about].filter(Boolean).join(', ')}</small>
        </summary>
        {children}
      </details>
    </li>
  )
}

function PlantRow({ garden, plant, onHistory, children }: { garden: Garden; plant: Plant; onHistory: () => void; children: ReactNode }) {
  const area = garden.areas.find((a) => a.id === plant.area_id)?.name
  return (
    <li className="entry plant-entry">
      <span>
        {area}
        <small>{placeOf(plant)}</small>
        <small>{lifeOf(plant)}</small>
        {plant.notes && <small className="note">{plant.notes}</small>}
      </span>
      <div className="buttons">
        <Link className="button" to={`../zdjecia?roslina=${plant.id}`} relative="path">Galeria</Link>
        <button onClick={onHistory}>Historia</button>
        {children}
      </div>
    </li>
  )
}

/** E.g. "posadzona 3 kwietnia 2024, w archiwum od 5 maja 2026". */
const lifeOf = (plant: Plant) => [
  plant.planted_on ? `posadzona ${fullDay(plant.planted_on)}` : 'data posadzenia nieznana',
  plant.archived_at && `w archiwum od ${fullDay(dayOf(plant.archived_at))}`,
].filter(Boolean).join(', ')

/** Planting and the work done, latest first, with links to the photos and the health. */
function History({ plant, species }: Subject) {
  const { garden, calls } = useGarden()
  const [tasks, setTasks] = useState<Task[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const speciesId = plant?.species_id ?? species!.id
  useEffect(() => {
    const plants = plant ? [plant] : garden.archived_plants.filter((p) => p.species_id === speciesId)
    // Most work is written down for all plants of a species, so a plant had its share while it grew.
    const shared = (t: Task) =>
      !plant || ((!plant.planted_on || t.done_on! >= plant.planted_on) && (!plant.archived_at || t.done_on! <= dayOf(plant.archived_at)))
    Promise.all([calls.done({ species_id: speciesId }).then((all) => all.filter(shared)), ...plants.map((p) => calls.done({ plant_id: p.id }))]).then(
      (all) => setTasks(all.flat().sort((a, b) => b.done_on!.localeCompare(a.done_on!))),
      (e: Error) => setError(e.message),
    )
  }, [calls, garden.archived_plants, plant, speciesId])
  return (
    <div className="details">
      <p>{plant ? lifeOf(plant) : species!.archived_at ? `W archiwum od ${fullDay(dayOf(species!.archived_at))}` : 'Gatunek jest na liście'}</p>
      {plant?.notes && <p className="care">{plant.notes}</p>}
      <p className="links">
        <Link to={plant ? `../zdjecia?roslina=${plant.id}` : `../zdjecia?gatunek=${speciesId}`} relative="path">Galeria</Link>
        {plant && <Link to={`../zdrowie?roslina=${plant.id}`} relative="path">Choroby, szkodniki i zabiegi</Link>}
      </p>
      <SeasonNotes about={plant ? { plant_id: plant.id } : { species_id: speciesId }} />
      <h3>Wykonane prace</h3>
      {error ? <p>{error}</p> : !tasks ? <Loading /> : tasks.length === 0 ? <p className="hint">Nie zapisano żadnych prac.</p> : (
        <ul className="entries">
          {tasks.map((t) => (
            <li key={t.id} className="entry">
              <span className="entry-icon">{kindOf(t).icon}</span>
              <span>
                {kindOf(t).label}
                <small>{fullDay(t.done_on!)}{plant && t.species_id && ', wszystkie rośliny gatunku'}</small>
                {t.notes && <small className="note">{t.notes}</small>}
              </span>
              <Link to={`../kalendarz?dzien=${t.due_on}`} relative="path">W kalendarzu</Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
