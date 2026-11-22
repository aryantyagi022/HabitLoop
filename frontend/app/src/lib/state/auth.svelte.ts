import { goto } from '$app/navigation';
import type { AuthResponse, Tenant, User } from '$lib/api/types';

const KEY = 'habitloop.session';

interface Stored { token: string; user: User; tenant: Tenant; expiresAt: number; }

/**
 * Session state as a class with rune fields — any component reading `auth.user`
 * re-renders when it changes, no store subscriptions needed. Persisted to
 * localStorage so a refresh keeps you signed in until the JWT expires.
 */
class AuthState {
  token = $state<string | null>(null);
  user = $state<User | null>(null);
  tenant = $state<Tenant | null>(null);
  expiresAt = $state(0);
  notice = $state<string | null>(null);

  isAuthenticated = $derived(!!this.token);
  isAdmin = $derived(this.user?.role === 'ADMIN');
  initials = $derived(
    (this.user?.displayName ?? '?')
      .split(/\s+/)
      .map((p) => p[0])
      .join('')
      .slice(0, 2)
      .toUpperCase()
  );

  restore() {
    if (typeof localStorage === 'undefined') return;
    try {
      const raw = localStorage.getItem(KEY);
      if (!raw) return;
      const s = JSON.parse(raw) as Stored;
      if (s.expiresAt > Date.now()) {
        this.token = s.token;
        this.user = s.user;
        this.tenant = s.tenant;
        this.expiresAt = s.expiresAt;
      } else localStorage.removeItem(KEY);
    } catch {
      localStorage.removeItem(KEY);
    }
  }

  signIn(res: AuthResponse) {
    this.token = res.token;
    this.user = res.user;
    this.tenant = res.tenant;
    this.expiresAt = Date.now() + res.expiresIn * 1000;
    this.notice = null;
    this.#persist();
  }

  updateUser(user: User) {
    this.user = user;
    this.#persist();
  }

  logout(notice: string | null = null) {
    this.token = null;
    this.user = null;
    this.tenant = null;
    this.expiresAt = 0;
    this.notice = notice;
    localStorage.removeItem(KEY);
    goto('/login');
  }

  #persist() {
    if (!this.token || !this.user || !this.tenant) return;
    const s: Stored = { token: this.token, user: this.user, tenant: this.tenant, expiresAt: this.expiresAt };
    localStorage.setItem(KEY, JSON.stringify(s));
  }
}

export const auth = new AuthState();
