import { http, qs } from './client';
import type * as T from './types';

// One module per microservice, mirroring the backend boundaries.

export const userApi = {
  register: (b: { email: string; password: string; displayName: string; timezone: string; tenantName?: string; tenantJoinCode?: string }) =>
    http.post<T.AuthResponse>('/api/auth/register', b),
  login: (b: { email: string; password: string }) => http.post<T.AuthResponse>('/api/auth/login', b),
  me: () => http.get<T.User>('/api/users/me'),
  updateMe: (b: { displayName: string; timezone: string }) => http.put<T.User>('/api/users/me', b),
  members: () => http.get<T.User[]>('/api/users'),
  tenant: () => http.get<T.Tenant>('/api/tenants/current')
};

export type ActivityInput = {
  name: string; description?: string | null; category?: string | null; frequency: T.Frequency; daysOfWeek: T.Day[];
  preferredTime?: string | null; durationMinutes?: number | null; targetValue?: number | null; targetUnit?: string | null;
  timezone: string; challengeId?: string | null;
};

export const activityApi = {
  list: () => http.get<T.Activity[]>('/api/activities'),
  today: () => http.get<T.TodayItem[]>('/api/activities/today'),
  get: (id: string) => http.get<T.Activity>(`/api/activities/${id}`),
  create: (b: ActivityInput) => http.post<T.Activity>('/api/activities', b),
  update: (id: string, b: ActivityInput) => http.put<T.Activity>(`/api/activities/${id}`, b),
  remove: (id: string) => http.del<void>(`/api/activities/${id}`),
  log: (id: string, b: { date?: string; time?: string; status: T.LogStatus; value?: number | null; note?: string | null }) =>
    http.post<T.ActivityLog>(`/api/activities/${id}/logs`, b),
  logs: (id: string, from?: string, to?: string) => http.get<T.ActivityLog[]>(`/api/activities/${id}/logs${qs({ from, to })}`)
};

export const challengeApi = {
  list: (scope: 'all' | 'joined' = 'all') => http.get<T.Challenge[]>(`/api/challenges${qs({ scope })}`),
  get: (id: string) => http.get<T.Challenge>(`/api/challenges/${id}`),
  create: (b: { name: string; description?: string; category?: string; visibility: 'PUBLIC' | 'PRIVATE'; startDate: string; endDate: string; targetPerWeek?: number | null }) =>
    http.post<T.Challenge>('/api/challenges', b),
  join: (id: string) => http.post<T.Challenge>(`/api/challenges/${id}/join`),
  leave: (id: string) => http.post<void>(`/api/challenges/${id}/leave`),
  invite: (id: string, email: string) => http.post<T.Invite>(`/api/challenges/${id}/invites`, { email }),
  invites: () => http.get<T.Invite[]>('/api/challenges/invites'),
  accept: (inviteId: string) => http.post<T.Challenge>(`/api/challenges/invites/${inviteId}/accept`),
  decline: (inviteId: string) => http.post<void>(`/api/challenges/invites/${inviteId}/decline`),
  participants: (id: string) => http.get<T.Participant[]>(`/api/challenges/${id}/participants`),
  feed: (id: string, limit = 30) => http.get<T.FeedItem[]>(`/api/challenges/${id}/feed${qs({ limit })}`)
};

export const integrationApi = {
  providers: () => http.get<T.Provider[]>('/api/integrations/providers'),
  connections: () => http.get<T.Connection[]>('/api/integrations/connections'),
  connect: (b: { provider: string; timezone: string; mappings: T.Mapping[] }) => http.post<T.Connection>('/api/integrations/connections', b),
  setMappings: (id: string, mappings: T.Mapping[]) => http.put<T.Connection>(`/api/integrations/connections/${id}/mappings`, mappings),
  disconnect: (id: string) => http.del<void>(`/api/integrations/connections/${id}`),
  testEvent: (id: string, b: { metric: string; value: number }) => http.post<T.PartnerEvent>(`/api/integrations/connections/${id}/test-event`, b),
  events: (limit = 20) => http.get<T.PartnerEvent[]>(`/api/integrations/events${qs({ limit })}`)
};

export const analyticsApi = {
  summary: (days = 14) => http.get<T.Summary>(`/api/analytics/summary${qs({ days })}`),
  trends: (days = 30) => http.get<T.TrendPoint[]>(`/api/analytics/trends${qs({ days })}`),
  activity: (id: string, days = 30) => http.get<T.ActivityDetail>(`/api/analytics/activities/${id}${qs({ days })}`),
  challengeProgress: (id: string) => http.get<T.ProgressRow[]>(`/api/analytics/challenges/${id}/progress`),
  cohorts: () => http.get<T.Cohort[]>('/api/analytics/cohorts')
};

export const recommendationApi = {
  list: (status?: T.Recommendation['status']) => http.get<T.Recommendation[]>(`/api/recommendations${qs({ status })}`),
  generate: (activityId?: string) => http.post<T.GenerateResult>(`/api/recommendations/generate${qs({ activityId })}`),
  accept: (id: string) => http.post<T.Recommendation>(`/api/recommendations/${id}/accept`),
  dismiss: (id: string) => http.post<T.Recommendation>(`/api/recommendations/${id}/dismiss`)
};
