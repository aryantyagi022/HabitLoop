export type ToastKind = 'ok' | 'error' | 'info';
export interface Toast { id: number; kind: ToastKind; text: string; }

class ToastState {
  items = $state<Toast[]>([]);
  #seq = 0;

  push(text: string, kind: ToastKind = 'info', ttl = 4000) {
    const id = ++this.#seq;
    this.items.push({ id, kind, text });
    setTimeout(() => this.dismiss(id), ttl);
  }
  ok = (text: string) => this.push(text, 'ok');
  error = (text: string) => this.push(text, 'error', 6000);
  info = (text: string) => this.push(text, 'info');
  dismiss(id: number) {
    this.items = this.items.filter((t) => t.id !== id);
  }
}

export const toasts = new ToastState();
