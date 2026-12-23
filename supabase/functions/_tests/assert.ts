// Assertions minimales, sans dépendance réseau (les tests tournent hors ligne).
export class AssertionError extends Error {}

export function assert(value: unknown, message = "assertion fausse"): asserts value {
  if (!value) throw new AssertionError(message);
}

function canon(v: unknown): string {
  return JSON.stringify(v, (_k, x) => (x && typeof x === "object" && !Array.isArray(x)
    ? Object.fromEntries(Object.entries(x).sort(([a], [b]) => a.localeCompare(b))) : x));
}

export function assertEquals<T>(actual: T, expected: T, message?: string): void {
  if (canon(actual) !== canon(expected)) {
    throw new AssertionError(`${message ? message + " : " : ""}attendu ${canon(expected)}, obtenu ${canon(actual)}`);
  }
}
