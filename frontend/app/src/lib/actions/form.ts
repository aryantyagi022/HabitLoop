import { ApiError } from '$lib/api/client';

export interface FormState {
  pending: boolean;
  error: string | null;
  fieldErrors: Record<string, string>;
}

export const formState = (): FormState => ({ pending: false, error: null, fieldErrors: {} });

/**
 * Client-side equivalent of SvelteKit's `use:enhance` for a static (adapter-static)
 * build: intercepts submit, hands the FormData to `submit`, tracks pending/error state
 * and maps the backend's RFC 7807 `errors` map onto fields. Progressive in spirit —
 * forms are plain <form> elements with named inputs.
 *
 *   <form use:action={{ state, submit: async (fd) => ... }}>
 */
export function action(
  node: HTMLFormElement,
  opts: { state: FormState; submit: (data: FormData, form: HTMLFormElement) => Promise<unknown>; reset?: boolean }
) {
  let current = opts;
  async function onSubmit(event: SubmitEvent) {
    event.preventDefault();
    const { state, submit, reset } = current;
    if (state.pending) return;
    state.pending = true;
    state.error = null;
    state.fieldErrors = {};
    try {
      await submit(new FormData(node), node);
      if (reset) node.reset();
    } catch (e) {
      if (e instanceof ApiError) {
        state.error = e.message;
        state.fieldErrors = e.fieldErrors;
      } else state.error = (e as Error).message ?? 'Something went wrong';
    } finally {
      state.pending = false;
    }
  }
  node.addEventListener('submit', onSubmit);
  return {
    update(next: typeof opts) {
      current = next;
    },
    destroy() {
      node.removeEventListener('submit', onSubmit);
    }
  };
}

export const str = (fd: FormData, key: string) => {
  const v = fd.get(key);
  return typeof v === 'string' && v.trim() !== '' ? v.trim() : null;
};
export const num = (fd: FormData, key: string) => {
  const v = str(fd, key);
  return v === null ? null : Number(v);
};
