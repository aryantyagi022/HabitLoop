// Mirrors the backend DTOs (see docs/api/*.openapi.json).
export type Role = 'ADMIN' | 'MEMBER';
export type Frequency = 'DAILY' | 'WEEKLY';
export type Day = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';
export type LogStatus = 'DONE' | 'PARTIAL' | 'MISSED';

export const DAYS: Day[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
export const CATEGORIES = ['FITNESS', 'HEALTH', 'MINDFULNESS', 'LEARNING', 'PRODUCTIVITY', 'SOCIAL', 'OTHER'] as const;

export interface User { id: string; tenantId: string; email: string; displayName: string; role: Role; timezone: string; createdAt: string; }
export interface Tenant { id: string; name: string; slug: string; joinCode: string; memberCount: number; }
export interface AuthResponse { token: string; tokenType: string; expiresIn: number; user: User; tenant: Tenant; }

export interface Activity {
  id: string; name: string; description: string | null; category: string | null;
  frequency: Frequency; daysOfWeek: Day[]; preferredTime: string | null; durationMinutes: number | null;
  targetValue: number | null; targetUnit: string | null; timezone: string; challengeId: string | null;
  createdAt: string; updatedAt: string;
}
export interface ActivityLog {
  id: string; activityId: string; date: string; status: LogStatus; value: number | null; note: string | null;
  source: 'MANUAL' | 'PARTNER'; hourOfDay: number | null; loggedAt: string;
}
export interface TodayItem { activity: Activity; scheduledToday: boolean; todayLog: ActivityLog | null; }

export interface ActivitySummary {
  activityId: string; name: string; frequency: Frequency; daysOfWeek: string; preferredTime: string | null;
  timezone: string; challengeId: string | null; active: boolean; currentStreak: number; longestStreak: number;
  completionRate: number; todayStatus: 'DONE' | 'PARTIAL' | 'MISSED' | 'PENDING' | 'NOT_SCHEDULED';
  lastLogDate: string | null; totalLogs: number;
}
export interface TrendPoint { date: string; scheduled: number; done: number; partial: number; missed: number; completionRate: number; }
export interface Summary {
  totals: { activeActivities: number; scheduledToday: number; doneToday: number; bestCurrentStreak: number; avgCompletionRate: number };
  activities: ActivitySummary[];
  trend: TrendPoint[];
}
export interface ActivityDetail {
  activity: ActivitySummary; scheduledDays: number; doneDays: number; partialDays: number; missedDays: number;
  hourHistogram: number[]; bestHour: number | null;
  weekdayStats: Record<Day, { scheduled: number; done: number }>;
  series: { date: string; status: string; inferred: boolean; value: number | null; hour: number | null }[];
}
export interface ProgressRow {
  rank: number; userId: string; activityId: string; activityName: string; doneDays: number;
  currentStreak: number; longestStreak: number; completionRate: number; lastLogDate: string | null;
}
export interface Cohort { cohort: string; activities: number; done: number; partial: number; missed: number; completionRate: number; }

export interface Challenge {
  id: string; name: string; description: string | null; category: string | null; visibility: 'PUBLIC' | 'PRIVATE';
  startDate: string; endDate: string; targetPerWeek: number | null; ownerId: string; participantCount: number;
  joined: boolean; myRole: 'OWNER' | 'MEMBER' | null; pendingInviteId: string | null; createdAt: string;
}
export interface Invite { id: string; challengeId: string; challengeName: string; email: string; invitedBy: string; status: string; createdAt: string; }
export interface Participant { userId: string; displayName: string; role: 'OWNER' | 'MEMBER'; joinedAt: string; }
export interface FeedItem { id: string; userId: string; displayName: string; type: string; message: string; createdAt: string; }

export interface Provider { id: string; name: string; metrics: string[]; }
export interface Mapping { metric: string; activityId: string; activityName?: string | null; targetValue?: number | null; }
export interface Connection {
  id: string; provider: string; providerName: string; status: string; externalUserId: string; timezone: string;
  webhookPath: string; webhookSecret: string; createdAt: string; lastEventAt: string | null;
  mappings: Mapping[]; stats: Record<string, number>;
}
export type EventStatus = 'RECEIVED' | 'NORMALIZED' | 'APPLIED' | 'REJECTED';
export interface PartnerEvent {
  id: string; connectionId: string; provider: string; metric: string; value: number; occurredAt: string;
  status: EventStatus; reason: string | null; activityId: string | null; receivedAt: string; duplicate: boolean;
}

export interface Schedule { frequency: Frequency; daysOfWeek: Day[]; preferredTime: string | null; }
export interface Recommendation {
  id: string; activityId: string; activityName: string; type: 'TIME_SHIFT' | 'FREQUENCY_ADJUST';
  status: 'PENDING' | 'ACCEPTED' | 'DISMISSED'; title: string; rationale: string; confidence: number;
  current: Schedule; suggested: Schedule; evidence: Record<string, unknown> | null;
  createdAt: string; updatedAt: string; decidedAt: string | null;
}
export interface GenerateResult { activitiesAnalysed: number; created: number; refreshed: number; skipped: number; pending: Recommendation[]; }
