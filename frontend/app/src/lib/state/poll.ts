/**
 * Poll `fn` until `done(result)` is true or we run out of attempts. Used where the
 * backend is eventually consistent (analytics projections, partner-event pipeline).
 */
export async function pollUntil<T>(
  fn: () => Promise<T>,
  done: (value: T) => boolean,
  { interval = 800, attempts = 10 } = {}
): Promise<T> {
  let last = await fn();
  for (let i = 1; i < attempts && !done(last); i++) {
    await new Promise((r) => setTimeout(r, interval));
    last = await fn();
  }
  return last;
}

export const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
