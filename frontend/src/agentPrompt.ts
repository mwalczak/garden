export const guideUrl = (apiUrl: string) => `${apiUrl}/skills/garden/SKILL.md`

/** The prompt people paste into their AI agent, with their key in it. */
export function agentPrompt(apiUrl: string, key: string): string {
  return `Jesteś moim pomocnikiem w ogrodzie. Pracuj na moim ogrodzie przez API aplikacji Ogród: ${apiUrl}
Do każdego zapytania dodawaj nagłówek: Authorization: Bearer ${key}

Najpierw przeczytaj instrukcję i trzymaj się jej: ${guideUrl(apiUrl)}
Potem pobierz listę moich ogrodów i opisz w kilku zdaniach, co w nich jest i jakie prace są zaległe lub najbliższe. Na razie niczego nie zmieniaj, tylko zapytaj, co mam do zrobienia.

Większe zmiany rób jednym zapytaniem zbiorczym i najpierw pokaż mi, co zmienisz. Zanim coś usuniesz, zapytaj mnie o zgodę. Nikomu nie podawaj klucza.`
}
